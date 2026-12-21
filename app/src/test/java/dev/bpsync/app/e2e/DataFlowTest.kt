package dev.bpsync.app.e2e

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.bpsync.app.ble.BleScanner
import dev.bpsync.app.data.BpDatabase
import dev.bpsync.app.data.KeyVault
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.export.BackupCodec
import dev.bpsync.app.export.CsvCodec
import dev.bpsync.app.reminders.Reminders
import dev.bpsync.app.reminders.Slot
import dev.bpsync.app.sync.SyncLog
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.components.Toaster
import dev.bpsync.app.ui.screens.ActiveProfile
import dev.bpsync.app.ui.screens.HistoryViewModel
import dev.bpsync.app.ui.screens.toggleTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Runs the app's real data path on the JVM: SyncManager's demo sync drives the actual protocol
 * code against the simulated monitor and writes through ReadingRepository into a real (in-memory)
 * Room database. Only the Bluetooth radio is missing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DataFlowTest {
    private lateinit var context: Context
    private lateinit var db: BpDatabase
    private lateinit var repo: ReadingRepository
    private lateinit var settings: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, BpDatabase::class.java).allowMainThreadQueries().build()
        repo = ReadingRepository(db)
        settings = SettingsRepository(context)
        runBlocking { settings.update { it.copy(demoMode = true, clockSync = true, activeProfileId = 0) } }
    }

    @After fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun syncManager() = SyncManager(context, scope, BleScanner(context), KeyVault(context), repo, settings, SyncLog(context))

    private suspend fun syncAndWait(m: SyncManager): SyncState = withTimeout(60_000) {
        m.sync()
        m.state.first { it is SyncState.Done || it is SyncState.Failed }
    }

    @Test fun backgroundSyncWaitsForTheResultAndSummarisesIt() = runBlocking {
        val m = syncManager()
        val first = withTimeout(60_000) { m.syncAndWait() }
        assertTrue("first: $first", first is SyncState.Done && first.added > 0)
        val (_, text) = dev.bpsync.app.sync.AutoSyncRules.summary(first)!!
        assertTrue(text, Regex("^\\d+ new readings · latest \\d+/\\d+$").matches(text))
        val again = withTimeout(60_000) { m.syncAndWait() }
        assertEquals("Up to date. No new readings.", dev.bpsync.app.sync.AutoSyncRules.summary(again)!!.second)
    }

    @Test fun androidCanBindThePresenceServiceAndStartTheSyncService() {
        val pm = context.packageManager
        val presence = pm.getServiceInfo(android.content.ComponentName(context, dev.bpsync.presence.MonitorPresenceService::class.java), 0)
        assertEquals("android.permission.BIND_COMPANION_DEVICE_SERVICE", presence.permission)
        assertTrue(presence.exported)
        val worker = pm.getServiceInfo(android.content.ComponentName(context, dev.bpsync.app.sync.AutoSyncService::class.java), 0)
        assertEquals(android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE, worker.foregroundServiceType)
        assertTrue(!worker.exported)
        // The presence service finds the sync service through its intent filter.
        val found = pm.queryIntentServices(android.content.Intent(dev.bpsync.presence.MonitorPresenceService.ACTION_APPEARED).setPackage(context.packageName), 0)
        assertEquals(dev.bpsync.app.sync.AutoSyncService::class.java.name, found.single().serviceInfo.name)
    }

    @Test fun everyReportLayoutHasTheRightPagesAndDraws() {
        val today = java.time.LocalDate.now()
        val dad = dev.bpsync.app.data.ProfileEntity(1, "Dad", -1, 1, usualArm = "left")
        val rows = (0 until 120).map { i ->
            dev.bpsync.app.data.ReadingEntity(
                deviceId = "AA", userSlot = 1, profileId = 1, measuredAt = today.minusDays(i / 4L).atTime(7 + (i % 4) * 4, 15),
                zoneId = "Asia/Kolkata", systolic = 120 + i % 15, diastolic = 78 + i % 7, pulse = 68, irregularHeartbeat = false,
                bodyMovement = false, raw = null, source = "ble", syncedAt = java.time.Instant.now(),
            )
        }
        fun report(l: dev.bpsync.app.export.ReportLayout) =
            dev.bpsync.app.export.PdfReport(dad, rows, dev.bpsync.app.export.ReportOptions(from = today.minusDays(29), to = today, layout = l))
        val pages = dev.bpsync.app.export.ReportLayout.entries.associateWith { report(it).pageCount }
        val summaryOnly = pages.getValue(dev.bpsync.app.export.ReportLayout.SUMMARY_ONLY)
        val readingsOnly = pages.getValue(dev.bpsync.app.export.ReportLayout.READINGS_ONLY)
        val both = pages.getValue(dev.bpsync.app.export.ReportLayout.SUMMARY_THEN_READINGS)
        assertTrue("$pages", readingsOnly >= 2 && summaryOnly >= 1)
        // Readings first carry the header, which can push one more page.
        assertTrue("$pages", pages.getValue(dev.bpsync.app.export.ReportLayout.READINGS_THEN_SUMMARY) in both..both + 1)
        assertTrue("$pages", summaryOnly + readingsOnly in both..both + 1)
        // One line per reading, arm included: 120 readings fit on 3 pages.
        assertEquals(3, readingsOnly)
        assertEquals(listOf("Date", "Time", "SYS/DIA", "Pulse", "Arm", "Flags", "Notes"), report(dev.bpsync.app.export.ReportLayout.READINGS_ONLY).columnNames)
        val noFlags = dev.bpsync.app.export.PdfReport(dad.copy(usualArm = null), rows,
            dev.bpsync.app.export.ReportOptions(from = today.minusDays(29), to = today, layout = dev.bpsync.app.export.ReportLayout.READINGS_ONLY, includeFlags = false))
        assertEquals("no arm known and flags off", listOf("Date", "Time", "SYS/DIA", "Pulse", "Notes"), noFlags.columnNames)
        // Flags off also hides the irregular-heartbeat and movement counts on the summary page.
        fun tiles(flags: Boolean) = dev.bpsync.app.export.PdfReport(dad, rows,
            dev.bpsync.app.export.ReportOptions(from = today.minusDays(29), to = today, layout = dev.bpsync.app.export.ReportLayout.SUMMARY_ONLY, includeFlags = flags),
        ).let { rep ->
            val bmp = android.graphics.Bitmap.createBitmap(rep.pageWidth, rep.pageHeight, android.graphics.Bitmap.Config.ARGB_8888)
            rep.drawPage(android.graphics.Canvas(bmp), 0)
            rep.summaryTiles
        }
        assertTrue(tiles(true).containsAll(listOf("Irregular heartbeat", "Body movement")))
        assertEquals(tiles(true) - setOf("Irregular heartbeat", "Body movement"), tiles(false))
        // Robolectric's PdfDocument is a stub, so draw every page of every layout onto a plain canvas.
        dev.bpsync.app.export.ReportLayout.entries.forEach { l ->
            val rep = report(l)
            val bmp = android.graphics.Bitmap.createBitmap(rep.pageWidth, rep.pageHeight, android.graphics.Bitmap.Config.ARGB_8888)
            repeat(rep.pageCount) { i -> rep.drawPage(android.graphics.Canvas(bmp), i) }
        }
    }

    @Test fun syncStoresEverythingAndResyncAddsNothing() = runBlocking {
        val m = syncManager()
        val first = syncAndWait(m)
        assertTrue("first sync: $first", first is SyncState.Done)
        val added = (first as SyncState.Done).added
        val all = repo.allReadings()
        assertEquals(added, all.size)
        assertTrue("demo monitor holds readings for both users", all.map { it.userSlot }.toSet() == setOf(1, 2))
        assertTrue("raw 16 bytes kept", all.all { it.raw?.size == 16 })
        assertTrue("last sync time recorded", settings.current().lastSyncAt > 0)
        assertTrue("a sync log was written", SyncLog(context).export().isNotEmpty())

        m.dismiss()
        val second = syncAndWait(m)
        assertEquals(0, (second as SyncState.Done).added)
        assertEquals(all.size, repo.allReadings().size)
    }

    /** Owner's request: log medication once, change it, and see the change in the Log, PDF, CSV and backup. */
    @Test fun medicationChangeShowsInReportCsvAndBackup() = runBlocking {
        syncAndWait(syncManager())
        val p = repo.allProfiles().first { it.userSlot == 1 }
        val today = java.time.LocalDate.now()
        val changed = today.minusDays(5)
        val a = dev.bpsync.app.data.Medicine("Amlodipine", "5 mg", "morning")
        val b = dev.bpsync.app.data.Medicine("Telmisartan", "40 mg")
        val c = dev.bpsync.app.data.Medicine("Chlorthalidone", "12.5 mg", "night")
        fun change(d: java.time.LocalDate, vararg m: dev.bpsync.app.data.Medicine) =
            dev.bpsync.app.data.MedicationChange(profileId = p.id, startedOn = d, medicines = dev.bpsync.app.data.MedicationChange.encode(m.toList()))
        repo.logMedication(change(today.minusDays(40), a))
        repo.logMedication(change(changed, b, c))
        // Logging again on the same day corrects that entry instead of adding one.
        repo.logMedication(change(changed, b, c.copy(dose = "25 mg")))
        val history = repo.medicationHistory(p.id)
        assertEquals(2, history.changes.size)
        assertEquals("25 mg", history.on(today)!!.list[1].dose)

        val rows = repo.listFor(p.id)
        fun pdf(from: java.time.LocalDate) = dev.bpsync.app.export.PdfReport(p, rows,
            dev.bpsync.app.export.ReportOptions(from = from, to = today, layout = dev.bpsync.app.export.ReportLayout.READINGS_ONLY), history)
        val month = pdf(today.minusDays(29))
        assertEquals(2, month.medicationHeader.size)
        assertTrue(month.medicationHeader[0], month.medicationHeader[0].startsWith("Telmisartan 40 mg, Chlorthalidone 25 mg (night)"))
        assertTrue(month.medicationHeader[1], month.medicationHeader[1].startsWith("Amlodipine 5 mg (morning)"))
        assertEquals(listOf(changed), month.medicationLines)
        // A period that starts on the change day never mentions the old medication.
        assertEquals(1, pdf(changed).medicationHeader.size)
        val bmp = android.graphics.Bitmap.createBitmap(month.pageWidth, month.pageHeight, android.graphics.Bitmap.Config.ARGB_8888)
        repeat(month.pageCount) { month.drawPage(android.graphics.Canvas(bmp), it) }

        val csv = CsvCodec.export(rows, repo.allProfiles(), repo.allMedication()).trim().lines()
        val newest = csv.last()
        assertTrue(newest, newest.endsWith(",\"Telmisartan 40 mg, Chlorthalidone 25 mg (night)\""))

        val restored = BackupCodec.decode(BackupCodec.encode(BackupCodec.toBackup(repo.allProfiles(), repo.everyReading(), null, null, repo.allMedication()), null), null)
        val db2 = Room.inMemoryDatabaseBuilder(context, BpDatabase::class.java).allowMainThreadQueries().build()
        val repo2 = ReadingRepository(db2)
        repo2.replaceAll(BackupCodec.profilesOf(restored), BackupCodec.readingsOf(restored), BackupCodec.medicationsOf(restored))
        val p2 = repo2.allProfiles().first { it.name == p.name }
        assertEquals(history.changes.map { it.startedOn to it.medicines }, repo2.medicationHistory(p2.id).changes.map { it.startedOn to it.medicines })
        // Merging the same backup again adds no duplicates.
        repo2.merge(BackupCodec.profilesOf(restored), BackupCodec.readingsOf(restored), BackupCodec.medicationsOf(restored))
        assertEquals(2, repo2.allMedication().size)
        db2.close()
    }

    /** Asked by the owner: a deleted reading must not come back while the monitor still has it. */
    @Test fun deletedReadingStaysDeletedAfterResyncAndBackupAndCanBeRestored() = runBlocking {
        val m = syncManager()
        syncAndWait(m)
        val all = repo.allReadings()
        val gone = all.first { it.source == "ble" }
        repo.delete(gone)
        assertEquals(all.size - 1, repo.allReadings().size)
        assertTrue(repo.listFor(gone.profileId).none { it.id == gone.id })

        m.dismiss()
        val again = syncAndWait(m)
        assertEquals("the monitor still has it, but the sync must skip it", 0, (again as SyncState.Done).added)
        assertEquals(all.size - 1, repo.allReadings().size)
        assertEquals(listOf(gone.id), repo.deletedFlow.first().map { it.id })
        assertTrue("raw bytes are kept for deleted rows too", repo.deletedFlow.first().single().raw!!.contentEquals(gone.raw))

        // A backup carries the deleted state, so a restore doesn't bring it back either.
        val restored = BackupCodec.decode(BackupCodec.encode(BackupCodec.toBackup(repo.allProfiles(), repo.everyReading(), null, null), null), null)
        val db2 = Room.inMemoryDatabaseBuilder(context, BpDatabase::class.java).allowMainThreadQueries().build()
        val repo2 = ReadingRepository(db2)
        repo2.replaceAll(BackupCodec.profilesOf(restored), BackupCodec.readingsOf(restored))
        assertEquals(all.size - 1, repo2.allReadings().size)
        assertEquals(1, repo2.deletedFlow.first().size)
        db2.close()

        repo.restore(gone)
        assertEquals(all.size, repo.allReadings().size)
        assertTrue(repo.deletedFlow.first().isEmpty())
    }

    /** Reported on a phone: ticking "left arm" and going back didn't keep the tag. */
    @Test fun armTagIsKeptWhenTheSheetIsClosed() = runBlocking {
        syncAndWait(syncManager())
        val vm = HistoryViewModel(ActiveProfile(repo, settings), repo, settings, Toaster())
        val profileId = repo.allProfiles().first().id
        settings.update { it.copy(activeProfileId = profileId) }
        withTimeout(5_000) { vm.ui.first { it.count > 0 } }
        val r = repo.listFor(profileId).first { it.source == "ble" }

        // What closing the sheet does: nothing changed → nothing to save.
        assertNull(dev.bpsync.app.ui.screens.editedReading(r, r.note ?: "", r.tagList.toSet(), r.excluded))
        // Ticking "left arm", then closing → saved.
        val tags = r.tagList.toSet().toggleTag("left arm")
        val edited = dev.bpsync.app.ui.screens.editedReading(r, r.note ?: "", tags, r.excluded)
        assertNotNull(edited)
        vm.save(edited!!).join()

        val shown = withTimeout(5_000) {
            vm.ui.first { u -> u.days.flatMap { it.second }.any { it.id == r.id && "left arm" in it.tagList } }
        }
        val row = shown.days.flatMap { it.second }.first { it.id == r.id }
        assertEquals("left", row.arm(shown.usualArm))
        // Right replaces left.
        assertEquals(setOf("right arm"), setOf("left arm").toggleTag("right arm"))
    }

    @Test fun deleteUndoAndExcludeUndoThroughTheViewModel() = runBlocking {
        syncAndWait(syncManager())
        val toaster = Toaster()
        val vm = HistoryViewModel(ActiveProfile(repo, settings), repo, settings, toaster)
        val profileId = repo.allProfiles().first().id
        settings.update { it.copy(activeProfileId = profileId) }
        withTimeout(5_000) { vm.ui.first { it.count > 0 } }

        // Hand entry, then a duplicate at the same minute is refused.
        val t = LocalDateTime.now().withSecond(0).withNano(0).minusMinutes(3)
        vm.addManual(t, 131, 84, 70, "clinic").join()
        assertEquals("Added 131/84", toaster.current.value?.text)
        vm.addManual(t, 131, 84, 70, null).join()
        assertEquals(Toaster.Kind.ERROR, toaster.current.value?.kind)

        val manual = repo.listFor(profileId).first { it.source == "manual" }
        val before = repo.allReadings().size
        vm.delete(manual).join()
        assertEquals(before - 1, repo.allReadings().size)
        val undo = toaster.current.value!!
        assertEquals("Undo", undo.action)
        undo.onAction!!.invoke()
        waitUntil { repo.allReadings().size == before }
        assertEquals("clinic", repo.listFor(profileId).first { it.source == "manual" }.note)

        val ble = repo.listFor(profileId).first { it.source == "ble" }
        vm.toggleExcluded(ble).join()
        assertTrue(repo.listFor(profileId).first { it.id == ble.id }.excluded)
        toaster.current.value!!.onAction!!.invoke()
        waitUntil { !repo.listFor(profileId).first { it.id == ble.id }.excluded }
    }

    @Test fun encryptedBackupAndCsvRoundTrip() = runBlocking {
        syncAndWait(syncManager())
        val profiles = repo.allProfiles()
        val readings = repo.allReadings()

        val bytes = BackupCodec.encode(BackupCodec.toBackup(profiles, readings, settings.current(), null), "correct horse")
        assertTrue(BackupCodec.isEncrypted(bytes))
        assertTrue(runCatching { BackupCodec.decode(bytes, "wrong") }.isFailure)
        val restored = BackupCodec.decode(bytes, "correct horse")

        val db2 = Room.inMemoryDatabaseBuilder(context, BpDatabase::class.java).allowMainThreadQueries().build()
        val repo2 = ReadingRepository(db2)
        repo2.replaceAll(BackupCodec.profilesOf(restored), BackupCodec.readingsOf(restored))
        val back = repo2.allReadings().associateBy { Triple(it.deviceId, it.userSlot, it.measuredAt) }
        assertEquals(readings.size, back.size)
        readings.forEach { r ->
            val b = back.getValue(Triple(r.deviceId, r.userSlot, r.measuredAt))
            assertEquals(r.systolic, b.systolic)
            assertTrue(r.raw!!.contentEquals(b.raw))
        }
        // Merging the same backup again adds nothing.
        assertEquals(0, repo2.merge(BackupCodec.profilesOf(restored), BackupCodec.readingsOf(restored)))
        db2.close()

        val csv = CsvCodec.export(readings, profiles)
        val imported = CsvCodec.import(csv, profiles, profiles.first().id)
        assertEquals(readings.size, imported.rows.size)
        assertEquals(0, imported.skipped)
    }

    @Test fun reminderFiresWhenNobodyMeasuredAndIsScheduledAgain() = runBlocking {
        val app = context as Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.update { it.copy(remindEvening = true, remindEveningAt = 21 * 60) }
        val reminders = Reminders(context, settings, db, scope)

        reminders.fire(Slot.EVENING)
        val nm = context.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications
        assertEquals(1, posted.size)
        assertEquals("Evening reading", shadowOf(posted[0]).contentTitle)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertNotNull("next reminder scheduled", alarms.peekNextScheduledAlarm())

        // Turning it off cancels the alarm.
        settings.update { it.copy(remindEvening = false) }
        reminders.reschedule()
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test fun namingUsersAfterPairingRenamesMonitorSlots() = runBlocking {
        val vm = dev.bpsync.app.ui.screens.PairingViewModel(BleScanner(context), syncManager(), repo)
        waitUntil { repo.allProfiles().size == 2 }
        vm.nameUsers("  Dad ", "")
        waitUntil { repo.allProfiles().any { it.name == "Dad" } }
        val bySlot = repo.allProfiles().associateBy { it.userSlot }
        assertEquals("Dad", bySlot[1]!!.name)
        assertEquals("an empty field keeps the default", "User 2", bySlot[2]!!.name)
        // Synced readings land on the named person.
        syncAndWait(syncManager())
        assertTrue(repo.listFor(bySlot[1]!!.id).isNotEmpty())
    }

    private suspend fun waitUntil(check: suspend () -> Boolean) = withTimeout(5_000) {
        while (!check()) kotlinx.coroutines.delay(20)
    }
}
