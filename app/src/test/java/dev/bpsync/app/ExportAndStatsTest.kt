package dev.bpsync.app

import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.export.BackupCodec
import dev.bpsync.app.export.BackupPairing
import dev.bpsync.app.export.CsvCodec
import dev.bpsync.app.export.WrongPasswordException
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.stats.Guideline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class ExportAndStatsTest {
    private val profiles = listOf(
        ProfileEntity(1, "Dad", 0xFFEF4E5A.toInt(), 1, targetSys = 130, targetDia = 80),
        ProfileEntity(2, "Mom", 0xFF13B5C6.toInt(), 2),
    )

    private fun r(t: LocalDateTime, sys: Int, dia: Int, pulse: Int = 70, profile: Long = 1, slot: Int = 1, excluded: Boolean = false, note: String? = null) =
        ReadingEntity(
            deviceId = "AA:BB", userSlot = slot, profileId = profile, measuredAt = t, zoneId = "Asia/Kolkata",
            systolic = sys, diastolic = dia, pulse = pulse, irregularHeartbeat = false, bodyMovement = sys > 150,
            raw = byteArrayOf(1, 2, 3), source = "ble", note = note, excluded = excluded, syncedAt = Instant.ofEpochMilli(1_700_000_000_000),
        )

    private val t0 = LocalDateTime.of(2026, 12, 1, 7, 30)

    @Test fun `csv carries arm and raw bytes and brings the raw bytes back`() {
        val raw = "677046e90b42c00000000000000000ff".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val withArm = profiles.map { if (it.id == 1L) it.copy(usualArm = "left") else it }
        val rows = listOf(
            r(t0, 128, 82).copy(raw = raw),
            r(t0.plusHours(1), 131, 84).copy(raw = raw, tags = "right arm,after coffee"),
            r(t0.plusHours(2), 120, 80, profile = 2, slot = 2).copy(raw = null),
        )
        val csv = CsvCodec.export(rows, withArm)
        val lines = csv.trim().lines()
        assertEquals(CsvCodec.HEADER, lines[0])
        assertTrue(lines[1], lines[1].endsWith(",left,677046e90b42c00000000000000000ff,"))
        assertTrue("tag overrides usual arm: ${lines[2]}", lines[2].endsWith(",right,677046e90b42c00000000000000000ff,"))
        assertTrue("no arm, no raw, no medication: ${lines[3]}", lines[3].endsWith(",,,"))
        val back = CsvCodec.import(csv, withArm, 1).rows
        assertArrayEquals(raw, back[0].raw)
        assertNull(back[2].raw)
    }

    private fun med(day: Int, vararg m: dev.bpsync.app.data.Medicine, id: Long = day.toLong()) =
        dev.bpsync.app.data.MedicationChange(id = id, profileId = 1, startedOn = t0.toLocalDate().withDayOfMonth(day), medicines = dev.bpsync.app.data.MedicationChange.encode(m.toList()))
    private val a = dev.bpsync.app.data.Medicine("Amlodipine", "5 mg", "morning")
    private val b = dev.bpsync.app.data.Medicine("Telmisartan", "40 mg")
    private val c = dev.bpsync.app.data.Medicine("Chlorthalidone", "12.5 mg", "night")

    @Test fun `medication keeps its history and says what was taken on a day`() {
        val h = dev.bpsync.app.data.MedicationHistory(listOf(med(10, b, c), med(1, a)))
        assertEquals(listOf(a), h.on(t0.toLocalDate().withDayOfMonth(9))!!.list)
        assertEquals("Telmisartan 40 mg, Chlorthalidone 12.5 mg (night)", h.on(t0.toLocalDate().withDayOfMonth(10))!!.summary)
        assertNull("nothing logged before the 1st", h.on(t0.toLocalDate().minusDays(1)))
        assertEquals("No medication", med(20).summary)
    }

    /** Owner's rule: "was …" only when the dates shown include days the previous medication was taken. */
    @Test fun `previous medication shows only when the range covers its days`() {
        val h = dev.bpsync.app.data.MedicationHistory(listOf(med(1, a), med(10, b, c)))
        val d = { n: Int -> t0.toLocalDate().withDayOfMonth(n) }
        assertEquals(listOf(a), h.changesIn(d(5), d(20)).single().second!!.list)
        assertNull("range starts on the change day", h.changesIn(d(10), d(20)).single().second)
        assertTrue("no change inside the range", h.changesIn(d(11), d(20)).isEmpty())
    }

    @Test fun `csv says what medication was taken for each reading`() {
        val meds = listOf(med(1, a), med(10, b, c))
        val csv = CsvCodec.export(listOf(r(t0.plusDays(2), 140, 90), r(t0.plusDays(12), 128, 82)), profiles, meds)
        val lines = csv.trim().lines()
        assertTrue(lines[0].endsWith(",raw,medication"))
        assertTrue(lines[1], lines[1].endsWith(",Amlodipine 5 mg (morning)"))
        assertTrue(lines[2], lines[2].endsWith(",\"Telmisartan 40 mg, Chlorthalidone 12.5 mg (night)\""))
    }

    @Test fun `dosing reads and writes 1-0-1`() {
        val d = dev.bpsync.app.data.Dosing
        assertEquals(listOf("1", "0", "1"), d.parse("1-0-1"))
        assertEquals(listOf("½", "0", "1"), d.parse(" ½ - 0 - 1 "))
        assertEquals("old free text is read as best it can be", listOf("1", "0", "1"), d.parse("morning and night"))
        assertEquals("½", d.next("1")); assertEquals("0", d.next("2"))
        assertEquals("Amlodipine 5 mg 1-0-1", dev.bpsync.app.data.Medicine("Amlodipine", "5 mg", "1-0-1").label)
        assertEquals("Amlodipine 5 mg (after food)", dev.bpsync.app.data.Medicine("Amlodipine", "5 mg", "after food").label)
    }

    @Test fun `arm comes from the reading's tag, else the person's usual arm`() {
        assertEquals("left", r(t0, 120, 80).arm("left"))
        assertEquals("right", r(t0, 120, 80).copy(tags = "right arm").arm("left"))
        assertEquals("left", r(t0, 120, 80).copy(tags = "after coffee,left arm").arm(null))
        assertNull(r(t0, 120, 80).arm(null))
    }

    @Test fun `ACC AHA bands`() {
        val g = Guideline.ACC_AHA_2017
        assertEquals("Normal", g.bands[g.classify(118, 76)].name)
        assertEquals("Elevated", g.bands[g.classify(124, 78)].name)
        assertEquals("Stage 1", g.bands[g.classify(124, 82)].name)
        assertEquals("Stage 1", g.bands[g.classify(134, 70)].name)
        assertEquals("Stage 2", g.bands[g.classify(141, 70)].name)
        assertEquals("Stage 2", g.bands[g.classify(120, 92)].name)
    }

    @Test fun `ESC ESH bands`() {
        val g = Guideline.ESC_ESH_2018
        assertEquals("Optimal", g.bands[g.classify(115, 75)].name)
        assertEquals("Normal", g.bands[g.classify(118, 82)].name)
        assertEquals("High normal", g.bands[g.classify(132, 80)].name)
        assertEquals("Grade 1", g.bands[g.classify(145, 80)].name)
        assertEquals("Grade 2", g.bands[g.classify(150, 104)].name)
        assertEquals("Grade 3", g.bands[g.classify(182, 90)].name)
        assertEquals(-1, Guideline.NONE.classify(200, 120))
    }

    @Test fun `summary skips excluded readings and splits morning and evening`() {
        val rs = listOf(
            r(t0, 130, 85), r(t0.plusHours(14), 120, 78),            // morning 07:30, evening 21:30
            r(t0.plusDays(1), 134, 86), r(t0.plusDays(1).plusHours(14), 122, 80),
            r(t0.plusDays(2), 200, 120, excluded = true),
        )
        val s = BpStats.summary(rs, Guideline.ACC_AHA_2017)
        assertEquals(4, s.count)
        assertEquals(2, s.days)
        assertEquals(127, s.avg!!.sys)
        assertEquals(132, s.morning!!.sys)
        assertEquals(121, s.evening!!.sys)
        assertEquals(listOf(0, 1, 3, 0), s.bandCounts) // 120/78 is Elevated, the rest Stage 1
    }

    @Test fun `band counts`() {
        val rs = listOf(r(t0, 118, 76), r(t0.plusHours(1), 124, 78), r(t0.plusHours(2), 134, 70), r(t0.plusHours(3), 150, 95))
        assertEquals(listOf(1, 1, 1, 1), BpStats.summary(rs, Guideline.ACC_AHA_2017).bandCounts)
    }

    @Test fun `weekly slope detects a falling trend`() {
        val rs = (0 until 28).map { d -> r(t0.plusDays(d.toLong()), 140 - d / 2, 90) }
        val slope = BpStats.slopePerWeek(rs) { it.systolic }!!
        assertTrue("slope $slope", slope < -3 && slope > -4)
        assertNull(BpStats.slopePerWeek(rs.take(3)) { it.systolic })
    }

    @Test fun `daily points carry min and max`() {
        val rs = listOf(r(t0, 120, 80), r(t0.plusHours(2), 140, 70), r(t0.plusDays(1), 130, 85))
        val d = BpStats.daily(rs)
        assertEquals(2, d.size)
        assertEquals(130.0, d[0].sys, 0.01)
        assertEquals(120, d[0].minSys)
        assertEquals(140, d[0].maxSys)
    }

    @Test fun `csv round trip keeps notes with commas and quotes`() {
        val rs = listOf(r(t0, 128, 81, note = "after coffee, \"strong\""), r(t0.plusHours(1), 122, 79, profile = 2, slot = 2))
        val csv = CsvCodec.export(rs, profiles)
        assertTrue(csv.startsWith("user,datetime,dia,sys,bpm,mov,ihb"))
        val back = CsvCodec.import(csv, profiles, fallbackProfileId = 1)
        assertEquals(0, back.skipped)
        assertEquals(2, back.rows.size)
        assertEquals("after coffee, \"strong\"", back.rows[0].note)
        assertEquals(2L, back.rows[1].profileId)
        assertEquals(t0, back.rows[0].measuredAt)
    }

    @Test fun `imports the web app csv`() {
        val web = """
            user,datetime,dia,sys,bpm,mov,ihb
            1,2026-12-12 07:31:05,81,128,72,0,0
            2,2026-12-12 07:40:00,75,118,66,1,1
            1,not-a-date,80,120,70,0,0
        """.trimIndent()
        val res = CsvCodec.import(web, profiles, 1)
        assertEquals(2, res.rows.size)
        assertEquals(1, res.skipped)
        assertEquals(2L, res.rows[1].profileId)
        assertTrue(res.rows[1].irregularHeartbeat)
        assertTrue(res.rows[1].bodyMovement)
        assertEquals(128, res.rows[0].systolic)
    }

    @Test fun `plain backup round trip`() {
        val rs = listOf(r(t0, 128, 81, note = "x"), r(t0.plusDays(1), 122, 79, excluded = true))
        val bytes = BackupCodec.encode(BackupCodec.toBackup(profiles, rs, Settings(guideline = Guideline.ESC_ESH_2018), null), null)
        assertFalse(BackupCodec.isEncrypted(bytes))
        val b = BackupCodec.decode(bytes, null)
        val back = BackupCodec.readingsOf(b)
        assertEquals(2, back.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), back[0].raw)
        assertTrue(back[1].excluded)
        assertEquals(Guideline.ESC_ESH_2018, b.settings!!.guideline)
        assertEquals(130, BackupCodec.profilesOf(b)[0].targetSys)
    }

    @Test fun `encrypted backup needs the right password`() {
        val pairing = BackupPairing("AA:BB:CC:DD:EE:FF", "BLESmart_1", "00112233445566778899aabbccddeeff")
        val bytes = BackupCodec.encode(BackupCodec.toBackup(profiles, listOf(r(t0, 128, 81)), null, pairing), "correct horse")
        assertTrue(BackupCodec.isEncrypted(bytes))
        assertFalse(String(bytes).contains("00112233445566778899aabbccddeeff"))
        val b = BackupCodec.decode(bytes, "correct horse")
        assertNotNull(b.pairing)
        assertEquals("00112233445566778899aabbccddeeff", b.pairing!!.keyHex)
        try {
            BackupCodec.decode(bytes, "wrong")
            throw AssertionError("expected WrongPasswordException")
        } catch (e: WrongPasswordException) { }
    }
}
