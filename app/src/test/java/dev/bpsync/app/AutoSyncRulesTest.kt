package dev.bpsync.app

import dev.bpsync.app.data.Settings
import dev.bpsync.app.sync.AutoSyncRules
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.screens.autoSyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSyncRulesTest {
    private val now = 1_800_000_000_000L
    private val on = Settings(deviceAddress = "AA:BB:CC:DD:EE:FF", autoSync = true, lastSyncAt = now - 60 * 60_000)

    @Test fun syncsOnlyWhenOnPairedRealIdleAndNotJustSynced() {
        assertTrue(AutoSyncRules.shouldSync(on, now, busy = false))
        assertFalse("switched off", AutoSyncRules.shouldSync(on.copy(autoSync = false), now, false))
        assertFalse("not paired", AutoSyncRules.shouldSync(on.copy(deviceAddress = null), now, false))
        assertFalse("demo", AutoSyncRules.shouldSync(on.copy(demoMode = true), now, false))
        assertFalse("already syncing", AutoSyncRules.shouldSync(on, now, busy = true))
        assertFalse("same advertising burst", AutoSyncRules.shouldSync(on.copy(lastSyncAt = now - 30_000), now, false))
        assertTrue(AutoSyncRules.shouldSync(on.copy(lastSyncAt = now - AutoSyncRules.COOLDOWN_MS), now, false))
    }

    @Test fun summaryTexts() {
        assertEquals("Monitor synced" to "3 new readings · latest 128/82", AutoSyncRules.summary(SyncState.Done(3, 128, 82, true)))
        assertEquals("Monitor synced" to "1 new reading · latest 118/76", AutoSyncRules.summary(SyncState.Done(1, 118, 76, false)))
        assertEquals("Monitor synced" to "Up to date. No new readings.", AutoSyncRules.summary(SyncState.Done(0, null, null, true)))
        assertNull("monitor left before we found it", AutoSyncRules.summary(SyncState.Failed("Monitor not found", "…")))
        assertEquals("Background sync failed", AutoSyncRules.summary(SyncState.Failed("Key mismatch", "Pair again."))!!.first)
        assertEquals("Background sync stopped", AutoSyncRules.summary(null)!!.first)
    }

    @Test fun statusLineTellsWhetherTheMonitorWasSeen() {
        assertEquals("On · waiting to see the monitor", autoSyncStatus(0, 0, now))
        assertEquals("On · monitor last seen 5 min ago", autoSyncStatus(now - 5 * 60_000, now - 60 * 60_000, now))
        assertEquals("On · monitor seen and synced 2 h ago", autoSyncStatus(now - 2 * 3_600_000, now - 2 * 3_600_000 + 40_000, now))
    }
}
