package dev.bpsync.app.snapshots

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.ThemeMode
import dev.bpsync.app.export.PdfReport
import dev.bpsync.app.export.ReportOptions
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.sync.DemoMonitor
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.components.SyncIsland
import dev.bpsync.app.ui.theme.Bp
import dev.bpsync.app.ui.components.Toaster
import dev.bpsync.app.ui.components.ToastCard
import dev.bpsync.app.ui.components.WheelPicker
import dev.bpsync.app.ui.screens.HistoryContent
import dev.bpsync.app.ui.screens.HistoryFilter
import dev.bpsync.app.ui.screens.HistoryMode
import dev.bpsync.app.ui.screens.HistoryUi
import dev.bpsync.app.ui.screens.HomeContent
import dev.bpsync.app.ui.screens.HomeUi
import dev.bpsync.app.ui.screens.PairStep
import dev.bpsync.app.ui.screens.PairingActions
import dev.bpsync.app.ui.screens.PairingContent
import dev.bpsync.app.ui.screens.PendingRestore
import dev.bpsync.app.ui.screens.SettingsActions
import dev.bpsync.app.ui.screens.SettingsContent
import dev.bpsync.app.ui.screens.SettingsUi
import dev.bpsync.app.ui.screens.OnboardingContent
import dev.bpsync.app.ui.screens.ReportForm
import dev.bpsync.app.ui.screens.ReportState
import dev.bpsync.app.ui.screens.ReportsContent
import dev.bpsync.app.ui.screens.ReportsUi
import dev.bpsync.app.ui.screens.InsightRange
import dev.bpsync.app.ui.screens.InsightsContent
import dev.bpsync.app.ui.screens.InsightsUi
import dev.bpsync.app.ui.theme.BpTheme
import dev.bpsync.omron.Hem7361t
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** File pickers and permission prompts do nothing in snapshots. */
private object NoResults : ActivityResultRegistryOwner {
    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {}
    }
}

private object NoSettings : SettingsActions {
    private val done = kotlinx.coroutines.Job().apply { complete() }
    override fun update(t: (Settings) -> Settings) = done
    override fun error(m: String) {}
    override fun autoSyncSupported() = true
    override fun saveProfile(p: ProfileEntity) = done
    override fun mapSlot(p: ProfileEntity, slot: Int?) = done
    override fun addProfile(name: String) = done
    override fun keyHex(): String? = null
    override fun importKey(address: String, hex: String) {}
    override fun forget() = done
    override fun backupName() = "backup.json"
    override suspend fun backupBytes(password: String?, includeKey: Boolean) = ByteArray(0)
    override fun onBackupWritten(n: Int) {}
    override fun isEncrypted(bytes: ByteArray) = false
    override suspend fun open(bytes: ByteArray, password: String?): PendingRestore? = null
    override fun restore(p: PendingRestore, replace: Boolean, restorePairing: Boolean) = done
    override suspend fun csvAll() = ByteArray(0)
    override fun importCsv(bytes: ByteArray) = done
    override fun debugLog() = ByteArray(0)
    override fun deleteAll() = done
}

private object NoPairing : PairingActions {
    override fun hasPermissions() = true
    override fun bluetoothOn() = true
    override fun startScan(showAll: Boolean) {}
    override fun stopScan() {}
    override fun pair(hit: dev.bpsync.app.ble.ScanHit) {}
    override fun pairDemo() {}
    override fun reset() {}
    override fun nameUsers(user1: String, user2: String) {}
}

/** Renders key screens with demo data so the design can be reviewed without a device. */
class ScreenSnapshots {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false), maxPercentDifference = 1.0)

    private val now = LocalDateTime.now()
    private val profiles = listOf(
        ProfileEntity(1, "Dad", 0xFFEF4E5A.toInt(), 1, birthYear = 1958, targetSys = 130, targetDia = 80),
        ProfileEntity(2, "Mom", 0xFF13B5C6.toInt(), 2),
    )

    private val readings: List<ReadingEntity> by lazy {
        val dev = DemoMonitor.create(now)
        (0 until 100).mapNotNull { i ->
            val start = Hem7361t.userStarts[0] + i * 16
            Hem7361t.parse(dev.eeprom.copyOfRange(start, start + 16))
        }.map {
            ReadingEntity(
                id = it.time.hashCode().toLong(), deviceId = "demo", userSlot = 1, profileId = 1, measuredAt = it.time, zoneId = "Asia/Kolkata",
                systolic = it.systolic, diastolic = it.diastolic, pulse = it.pulse, irregularHeartbeat = it.irregularHeartbeat,
                bodyMovement = it.bodyMovement, raw = it.raw, source = "ble", syncedAt = Instant.now(),
                note = if (it.time.dayOfMonth % 5 == 0) "after coffee" else null,
            )
        }.sortedByDescending { it.measuredAt }
    }

    /** Mom's example: one medicine, changed to two six days ago. */
    private val medication = listOf(
        dev.bpsync.app.data.MedicationChange(1, 1, now.toLocalDate().minusDays(60), dev.bpsync.app.data.MedicationChange.encode(listOf(dev.bpsync.app.data.Medicine("Amlodipine", "5 mg", "1-0-0")))),
        dev.bpsync.app.data.MedicationChange(2, 1, now.toLocalDate().minusDays(6), dev.bpsync.app.data.MedicationChange.encode(listOf(
            dev.bpsync.app.data.Medicine("Telmisartan", "40 mg", "1-0-1"), dev.bpsync.app.data.Medicine("Chlorthalidone", "12.5 mg", "0-0-½"),
        ))),
    )

    private val settings = Settings(onboarded = true, deviceAddress = "AA:BB:CC:DD:EE:FF", deviceName = "BLESmart_0001", lastSyncAt = System.currentTimeMillis() - 2 * 3600_000)

    private fun homeUi() = HomeUi(
        loaded = true, profiles = profiles, active = profiles[0], latest = readings.first(),
        avg7 = BpStats.average(BpStats.since(readings, 7, now)), avg30 = BpStats.average(BpStats.since(readings, 30, now)),
        spark7 = BpStats.since(readings, 7, now).reversed().map { it.systolic }.takeLast(20),
        spark30 = BpStats.daily(BpStats.since(readings, 30, now)).map { it.sys.toInt() },
        days14 = BpStats.daily(BpStats.since(readings, 14, now)), total = readings.size, settings = settings,
        today = readings.filter { it.measuredAt.toLocalDate() == now.toLocalDate() },
    )

    @Composable
    private fun Themed(dark: Boolean = false, content: @Composable () -> Unit) {
        // Paparazzi never advances the frame clock, so entrance animations must start finished.
        CompositionLocalProvider(LocalInspectionMode provides true, LocalActivityResultRegistryOwner provides NoResults) {
            BpTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
    }

    /** The welcome page in landscape: the words and buttons fit without the picture. */
    @Test fun onboarding_landscape() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false, screenWidth = 1560, screenHeight = 720, density = com.android.resources.Density.XHIGH, orientation = com.android.resources.ScreenOrientation.LANDSCAPE))
        paparazzi.snapshot { Themed { OnboardingContent({}, {}, initialPage = 2) } }
    }

    /** Smallest supported width with large text: names wrap, the dose keeps its own row. */
    @Test fun small_phone_large_text() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false, screenWidth = 640, screenHeight = 1400, density = com.android.resources.Density.XHIGH, fontScale = 1.3f))
        paparazzi.snapshot("settings") { Themed { SettingsContent(SettingsUi(settings.copy(autoSync = true), profiles, readings.size), NoSettings, {}, {}) } }
        paparazzi.snapshot("medication") { Themed { dev.bpsync.app.ui.screens.MedicationEditor("Dad", dev.bpsync.app.data.MedicationHistory(medication), { _, _ -> }, {}) } }
    }

    @Test fun home_light() = paparazzi.snapshot {
        Themed { HomeContent(homeUi(), SyncState.Idle, PaddingValues(), {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test fun home_dark_syncing() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false, nightMode = NightMode.NIGHT))
        paparazzi.snapshot {
            Themed(dark = true) { HomeContent(homeUi(), SyncState.Working("Reading User 1", 0.42f), PaddingValues(), {}, {}, {}, {}, {}, {}, {}) }
        }
    }

    @Test fun home_empty() = paparazzi.snapshot {
        Themed { HomeContent(HomeUi(loaded = true, profiles = profiles, active = profiles[0], settings = Settings(onboarded = true)), SyncState.Idle, PaddingValues(), {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test fun island_states() = paparazzi.snapshot {
        Themed {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SyncIsland(SyncState.Idle, "Synced 2 h ago · Sync", {}, {})
                SyncIsland(SyncState.Searching(false), "", {}, {})
                SyncIsland(SyncState.Connecting, "", {}, {})
                SyncIsland(SyncState.Working("Reading User 2", 0.73f), "", {}, {})
                SyncIsland(SyncState.Done(3, 128, 82, true), "", {}, {})
                SyncIsland(SyncState.Failed("Monitor not found", "Sync right after a measurement while the monitor is on, or short-press its Bluetooth button."), "", {}, {})
            }
        }
    }

    @Test fun components() = paparazzi.snapshot {
        Themed {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WheelPicker(60..260, 128, {}, Modifier.weight(1f), color = Bp.colors.sys)
                    WheelPicker(30..200, 82, {}, Modifier.weight(1f), color = Bp.colors.dia)
                    WheelPicker(30..220, 68, {}, Modifier.weight(1f), color = Bp.colors.pulse)
                }
                ToastCard(Toaster.Toast(1, "Reading 128/82 deleted", Toaster.Kind.INFO, "Undo", null, 0))
                ToastCard(Toaster.Toast(2, "Backup saved · 214 readings", Toaster.Kind.SUCCESS, null, null, 0))
                ToastCard(Toaster.Toast(3, "Couldn't read the backup: wrong password", Toaster.Kind.ERROR, null, null, 0))
            }
        }
    }

    @Test fun reports() = paparazzi.snapshot {
        Themed {
            val sel = BpStats.between(readings, LocalDate.now().minusDays(29), LocalDate.now())
            ReportsContent(
                ReportsUi(profiles, profiles[0], ReportForm(), LocalDate.now().minusDays(29) to LocalDate.now(), sel, settings, ReportState.Idle),
                PaddingValues(), {}, {}, {}, { "" to ByteArray(0) },
            )
        }
    }

    @Test fun onboarding() = paparazzi.snapshot {
        Themed { OnboardingContent({}, {}, initialPage = 2) }
    }

    /** The reading sheet's whole content, to judge its height against a phone screen. */
    @Test fun reading_sheet() = paparazzi.snapshot {
        Themed {
            Box(Modifier.fillMaxSize().clipToBounds()) {
                Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight(1100.dp)) {
                    dev.bpsync.app.ui.screens.ReadingDetails(
                        readings.first().copy(tags = "left arm,after coffee"), settings, "Felt rushed", {},
                        setOf("left arm", "after coffee"), {}, false, {}, {}, {},
                    )
                }
            }
        }
    }

    /** The Log scrolled to where the medication changed. */
    @Test fun history_medication_change() = paparazzi.snapshot {
        Themed {
            Box(Modifier.fillMaxSize().clipToBounds()) {
                Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight(3000.dp).offset(y = (-900).dp)) {
                    HistoryContent(
                        HistoryUi(readings.groupBy { it.measuredAt.toLocalDate() }.toList(), HistoryFilter.ALL, settings, 1, readings.size,
                            usualArm = "left", profileName = "Dad", medication = medication),
                        PaddingValues(), {}, {}, {}, {}, { _, _, _, _, _ -> },
                    )
                }
            }
        }
    }

    /** At a large font size (as on the owner's phone), "morning" stays on one line. */
    @Test fun history_large_text() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false, fontScale = 1.3f))
        paparazzi.snapshot {
            Themed {
                HistoryContent(
                    HistoryUi(readings.take(6).groupBy { it.measuredAt.toLocalDate() }.toList(), HistoryFilter.ALL, settings, 1, 6,
                        usualArm = "left", profileName = "Dad", medication = medication),
                    PaddingValues(), {}, {}, {}, {}, { _, _, _, _, _ -> },
                )
            }
        }
    }

    @Test fun medication_editor() = paparazzi.snapshot {
        Themed { dev.bpsync.app.ui.screens.MedicationEditor("Dad", dev.bpsync.app.data.MedicationHistory(medication), { _, _ -> }, {}) }
    }

    @Test fun deleted_readings() = paparazzi.snapshot {
        Themed { dev.bpsync.app.ui.screens.DeletedReadingsDialog(SettingsUi(settings, profiles, readings.size, readings.take(3)), {}, {}) }
    }

    @Test fun settings_1() = settingsSlice(0)
    @Test fun settings_2() = settingsSlice(1)
    @Test fun settings_3() = settingsSlice(2)
    @Test fun settings_4() = settingsSlice(3)

    /** Settings is long; render it once at full height and show one screen-sized slice. */
    private fun settingsSlice(i: Int) = paparazzi.snapshot {
        Themed {
            Box(Modifier.fillMaxSize().clipToBounds()) {
                Box(
                    Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight(3000.dp)
                        .offset(y = (-680 * i).dp),
                ) {
                    SettingsContent(SettingsUi(settings.copy(remindMorning = true, autoSync = true, monitorSeenAt = System.currentTimeMillis() - 12 * 60_000), profiles, readings.size, readings.takeLast(2)), NoSettings, {}, {})
                }
            }
        }
    }

    @Test fun pairing_intro() = paparazzi.snapshot { Themed { PairingContent(emptyList(), null, SyncState.Idle, NoPairing, {}, {}) } }
    @Test fun pairing_scan() = paparazzi.snapshot { Themed { PairingContent(emptyList(), null, SyncState.Idle, NoPairing, {}, {}, PairStep.SCAN) } }
    @Test fun pairing_progress() = paparazzi.snapshot {
        Themed { PairingContent(emptyList(), null, SyncState.Pairing("Writing the key"), NoPairing, {}, {}, PairStep.PAIRING) }
    }
    @Test fun pairing_done() = paparazzi.snapshot {
        Themed { PairingContent(emptyList(), null, SyncState.Paired("BLESmart_0001"), NoPairing, {}, {}, PairStep.PAIRING, names = listOf("User 1", "User 2")) }
    }

    @Test fun history() = paparazzi.snapshot {
        Themed {
            HistoryContent(
                HistoryUi(
                    readings.mapIndexed { i, r -> if (i == 1) r.copy(tags = "right arm,after coffee") else r }.groupBy { it.measuredAt.toLocalDate() }.toList(),
                    HistoryFilter.ALL, settings, 1, readings.size, usualArm = "left", profileName = "Dad", medication = medication,
                ),
                PaddingValues(), {}, {}, {}, {}, { _, _, _, _, _ -> },
            )
        }
    }

    @Test fun history_month() = paparazzi.snapshot {
        Themed {
            HistoryContent(
                HistoryUi(readings.groupBy { it.measuredAt.toLocalDate() }.toList(), HistoryFilter.ALL, settings, 1, readings.size, readings.first()),
                PaddingValues(), {}, {}, {}, {}, { _, _, _, _, _ -> }, initialMode = HistoryMode.MONTH,
            )
        }
    }

    @Test fun insights() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_6.copy(softButtons = false, screenHeight = 5200))
        val sel = BpStats.since(readings, 30, now)
        paparazzi.snapshot {
            Themed {
                InsightsContent(
                    InsightsUi(InsightRange.M, BpStats.summary(sel, settings.guideline), BpStats.daily(sel), settings, profiles[0]),
                    PaddingValues(), {}, {},
                )
            }
        }
    }

    @Test fun pdf_page_1() = pdfPage(0)
    @Test fun pdf_page_2() = pdfPage(1)
    @Test fun pdf_page_3() = pdfPage(2)

    /** One A4 page at 2x, shown at 1:1 so the snapshot is readable. */
    /** Readings only: the first page carries the patient header; arm from the usual arm and tags. */
    @Test fun pdf_readings_only() = pdfPage(
        0, ReportOptions(from = LocalDate.now().minusDays(29), to = LocalDate.now(), layout = dev.bpsync.app.export.ReportLayout.READINGS_ONLY),
        profiles[0].copy(usualArm = "left"),
        readings.mapIndexed { i, r -> if (i % 9 == 0) r.copy(tags = "right arm") else if (i % 7 == 3) r.copy(tags = "monitor showed cuff OK", note = "after walk") else r },
    )

    /** Summary page with Flags off: no IHB or movement tiles; the last row stretches. */
    @Test fun pdf_summary_no_flags() = pdfPage(0, ReportOptions(from = LocalDate.now().minusDays(29), to = LocalDate.now(), includeFlags = false))

    /** The same with the Flags toggle off: no Flags column, monitor symbols left out of notes. */
    @Test fun pdf_readings_no_flags() = pdfPage(
        0, ReportOptions(from = LocalDate.now().minusDays(29), to = LocalDate.now(), layout = dev.bpsync.app.export.ReportLayout.READINGS_ONLY, includeFlags = false),
        profiles[0].copy(usualArm = "left"),
        readings.mapIndexed { i, r -> if (i % 9 == 0) r.copy(tags = "right arm") else if (i % 7 == 3) r.copy(tags = "monitor showed cuff OK", note = "after walk") else r },
    )

    private fun pdfPage(
        index: Int,
        options: ReportOptions = ReportOptions(from = LocalDate.now().minusDays(29), to = LocalDate.now()),
        profile: ProfileEntity = profiles[0],
        rows: List<ReadingEntity> = readings,
    ) {
        val report = PdfReport(profile, rows, options, dev.bpsync.app.data.MedicationHistory(medication))
        if (index >= report.pageCount) return
        val scale = 2
        val bmp = Bitmap.createBitmap(report.pageWidth * scale, report.pageHeight * scale, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(android.graphics.Color.WHITE); scale(scale.toFloat(), scale.toFloat()); report.drawPage(this, index) }
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_6.copy(
                softButtons = false, screenWidth = bmp.width, screenHeight = bmp.height,
                density = com.android.resources.Density.MEDIUM,
            ),
        )
        paparazzi.snapshot {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        }
    }
}
