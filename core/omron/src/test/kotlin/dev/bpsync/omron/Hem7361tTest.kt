package dev.bpsync.omron

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.time.LocalDateTime
import kotlin.random.Random

class Hem7361tTest {

    @Test fun `empty record is skipped`() {
        assertNull(Hem7361t.parse(ByteArray(16) { 0xFF.toByte() }))
    }

    @Test fun `encode then parse round trips`() {
        val t = LocalDateTime.of(2026, 12, 12, 7, 31, 5)
        val r = Hem7361t.parse(FakeOmronDevice.encodeRecord(t, 128, 81, 72, ihb = true, mov = false))!!
        assertEquals(t, r.time)
        assertEquals(128, r.systolic)
        assertEquals(81, r.diastolic)
        assertEquals(72, r.pulse)
        assertTrue(r.irregularHeartbeat)
        assertFalse(r.bodyMovement)
        assertEquals(16, r.raw.size)
    }

    @Test fun `systolic is byte0 plus 25`() {
        val rec = FakeOmronDevice.encodeRecord(LocalDateTime.of(2025, 1, 31, 23, 59, 59), 200, 120, 99, mov = true)
        assertEquals(175, rec[0].toInt() and 0xFF)
        val r = Hem7361t.parse(rec)!!
        assertEquals(200, r.systolic)
        assertTrue(r.bodyMovement)
    }

    @Test fun `seconds above 59 are clamped`() {
        val rec = FakeOmronDevice.encodeRecord(LocalDateTime.of(2026, 3, 4, 5, 6, 7), 120, 80, 60)
        rec[6] = ((rec[6].toInt() and 0xC0) or 63).toByte()
        assertEquals(59, Hem7361t.parse(rec)!!.time.second)
    }

    @Test fun `invalid dates are rejected`() {
        val rec = FakeOmronDevice.encodeRecord(LocalDateTime.of(2026, 3, 4, 5, 6, 7), 120, 80, 60)
        rec[5] = (rec[5].toInt() and 0xC3).toByte() // month 0
        assertNull(Hem7361t.parse(rec))
    }

    /** omblepy's definition: little-endian 128-bit integer, bit 0 = MSB. */
    private fun omblepy(rec: ByteArray): IntArray? {
        if (rec.all { it == 0xFF.toByte() }) return null
        val big = BigInteger(1, rec.reversedArray())
        fun bits(f: Int, l: Int) = big.shiftRight(128 - (l + 1)).and(BigInteger.ONE.shiftLeft(l - f + 1) - BigInteger.ONE).toInt()
        val mi = bits(68, 73); val s = minOf(bits(74, 79), 59); val mo = bits(82, 85)
        val d = bits(86, 90); val h = bits(91, 95); val y = bits(98, 103) + 2000
        if (mo !in 1..12 || d !in 1..31 || h > 23 || mi > 59) return null
        return intArrayOf(y, mo, d, h, mi, s, bits(120, 127) + 25, bits(112, 119), bits(104, 111), bits(80, 80), bits(81, 81))
    }

    @Test fun `byte formulas match omblepy bitfields on random records`() {
        val rnd = Random(7361)
        var compared = 0
        repeat(20_000) {
            val rec = ByteArray(16).also { rnd.nextBytes(it) }
            val ref = omblepy(rec)
            val ours = Hem7361t.parse(rec)
            if (ref == null) {
                assertNull(ours); return@repeat
            }
            // omblepy accepts day 31 in 30-day months etc.; LocalDateTime rejects those. Skip them.
            if (ours == null) return@repeat
            compared++
            val t = ours.time
            assertEquals(ref.toList(), listOf(
                t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second,
                ours.systolic, ours.diastolic, ours.pulse,
                if (ours.bodyMovement) 1 else 0, if (ours.irregularHeartbeat) 1 else 0,
            ))
        }
        assertTrue("compared $compared", compared > 1_000)
    }

    @Test fun `time section layout and checksum`() {
        val cur = ByteArray(16) { (it + 1).toByte() }
        val out = Hem7361t.timeSection(cur, LocalDateTime.of(2026, 12, 12, 7, 31, 5))
        for (i in 0..7) assertEquals(cur[i], out[i])
        assertEquals(listOf(26, 12, 12, 7, 31, 5), (8..13).map { out[it].toInt() })
        val sum = (0..13).sumOf { out[it].toInt() and 0xFF } and 0xFF
        assertEquals(sum, out[14].toInt() and 0xFF)
        assertEquals(0, out[15].toInt())
        assertEquals(LocalDateTime.of(2026, 12, 12, 7, 31, 5), Hem7361t.monitorClock(out))
    }

    @Test fun `unread reset keeps everything except bytes 4 to 7`() {
        val cur = ByteArray(16) { (0x10 + it).toByte() }
        val out = Hem7361t.unreadReset(cur)
        assertEquals("00800080", out.copyOfRange(4, 8).toHex())
        for (i in (0..3) + (8..15)) assertEquals(cur[i], out[i])
    }

    @Test fun `unread ranges, not wrapped`() {
        val r = Hem7361t.unreadRanges(0, Hem7361t.UnreadInfo(lastWrittenSlot = 10, unread = 3))
        assertEquals(listOf(0x0098 + 16 * 7 to 48), r)
    }

    @Test fun `unread ranges, wrapped`() {
        val r = Hem7361t.unreadRanges(1, Hem7361t.UnreadInfo(lastWrittenSlot = 2, unread = 5))
        assertEquals(listOf(0x06D8 to 32, 0x06D8 + 16 * 97 to 48), r)
    }

    @Test fun `unread ranges, nothing new`() {
        assertTrue(Hem7361t.unreadRanges(0, Hem7361t.UnreadInfo(5, 0)).isEmpty())
    }

    @Test fun `writable sections are exactly the two allowed blocks`() {
        assertEquals(
            listOf(WritableSection(0x0054, 16), WritableSection(0x0080, 16)),
            Hem7361t.writableSections,
        )
        assertNotNull(Hem7361t)
    }
}
