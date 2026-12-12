package dev.bpsync.app

import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.reminders.ReminderRules
import dev.bpsync.app.reminders.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class ReminderRulesTest {
    private val dad = ProfileEntity(1, "Dad", 0, 1)
    private val mom = ProfileEntity(2, "Mom", 0, 2)
    private val day = LocalDate.of(2026, 12, 12)
    private val s = Settings()

    private fun r(p: ProfileEntity, at: LocalDateTime) = ReadingEntity(
        deviceId = "d", userSlot = p.userSlot ?: 0, profileId = p.id, measuredAt = at, zoneId = "Asia/Kolkata",
        systolic = 120, diastolic = 80, pulse = 70, irregularHeartbeat = false, bodyMovement = false, raw = null, source = "ble", syncedAt = Instant.EPOCH,
    )

    @Test fun nextAtLaterTodayOrTomorrow() {
        assertEquals(LocalDateTime.of(2026, 12, 12, 21, 0), ReminderRules.nextAt(LocalDateTime.of(2026, 12, 12, 9, 0), 21 * 60))
        assertEquals(LocalDateTime.of(2026, 12, 13, 7, 30), ReminderRules.nextAt(LocalDateTime.of(2026, 12, 12, 7, 30), 7 * 60 + 30))
    }

    @Test fun noRecentReadingsAlwaysReminds() {
        assertNull(ReminderRules.pending(Slot.MORNING, day, s, listOf(dad, mom), emptyList()))
    }

    @Test fun skipsWhenEveryActivePersonMeasured() {
        val recent = listOf(r(dad, day.atTime(7, 10)), r(mom, day.atTime(8, 0)))
        assertTrue(ReminderRules.pending(Slot.MORNING, day, s, listOf(dad, mom), recent)!!.isEmpty())
    }

    @Test fun namesWhoIsLeft() {
        val recent = listOf(r(dad, day.atTime(21, 10)), r(mom, day.minusDays(1).atTime(21, 0)))
        val left = ReminderRules.pending(Slot.EVENING, day, s, listOf(dad, mom), recent)!!
        assertEquals(listOf(mom), left)
        assertEquals("Mom hasn't measured this evening yet.", ReminderRules.text(Slot.EVENING, left, 2))
    }

    @Test fun unusedProfileIsIgnored() {
        val recent = listOf(r(dad, day.atTime(7, 0)))
        assertTrue(ReminderRules.pending(Slot.MORNING, day, s, listOf(dad, mom), recent)!!.isEmpty())
    }
}
