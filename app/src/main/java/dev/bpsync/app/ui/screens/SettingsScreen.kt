package dev.bpsync.app.ui.screens

import androidx.compose.ui.draw.shadow
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SliderDefaults
import dev.bpsync.app.ui.components.TagChip
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.ThemeMode
import dev.bpsync.app.stats.Guideline
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.SettingRow
import dev.bpsync.app.ui.components.SlidingPills
import dev.bpsync.app.ui.components.SwitchRow
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.motion.shake
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onPair: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    SettingsContent(ui, vm, onBack, onPair)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsContent(ui: SettingsUi, vm: SettingsActions, onBack: () -> Unit, onPair: () -> Unit) {
    val s = ui.settings
    val c = Bp.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var backupDialog by remember { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf<ByteArray?>(null) }
    var askPasswordFor by remember { mutableStateOf<ByteArray?>(null) }
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    var showKey by remember { mutableStateOf(false) }
    var importKey by remember { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf<ProfileEntity?>(null) }
    var addProfile by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDeleted by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    val linkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onLinkResult(r.resultCode == android.app.Activity.RESULT_OK)
    }
    var pickReminder by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterPermission?.invoke() else vm.error("Allow notifications to get reminders")
        afterPermission = null
    }
    fun withNotifications(turningOn: Boolean, then: () -> Unit) {
        val needs = turningOn && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needs) { afterPermission = then; notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else then()
    }

    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = pendingBackup
        if (uri != null && bytes != null) {
            runCatching { Files.write(context, uri, bytes) }
                .onSuccess { vm.onBackupWritten(ui.total) }
                .onFailure { vm.error(it.message ?: "Couldn't save") }
        }
        pendingBackup = null
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = runCatching { Files.read(context, uri) }.getOrNull() ?: return@rememberLauncherForActivityResult
        if (vm.isEncrypted(bytes)) askPasswordFor = bytes
        else scope.launch { pendingRestore = vm.open(bytes, null) }
    }
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { Files.read(context, uri) }.getOrNull()?.let(vm::importCsv)
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(bottom = pad.calculateBottomPadding())
                .statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Settings", style = MaterialTheme.typography.headlineMedium)
            }

            // ---- Device ----
            Eyebrow("Device", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(0), padding = PaddingValues(6.dp)) {
                when {
                    s.demoMode -> SettingRow(Icons.Rounded.Science, "Demo monitor", "Simulated readings. Pair a real monitor to switch.", onClick = onPair)
                    s.paired -> SettingRow(Icons.Rounded.Sensors, s.deviceName ?: "Monitor", s.deviceAddress)
                    else -> SettingRow(Icons.Rounded.Sensors, "No monitor paired", "Tap to pair your HEM-7361T", onClick = onPair)
                }
                if (s.paired || s.demoMode) SettingRow(Icons.Rounded.Restore, "Pair again", "If another app re-paired the monitor", onClick = onPair)
                SwitchRow(Icons.Rounded.AccessTime, "Set the monitor's clock", "Every sync sets it to the phone's time", s.clockSync) { v -> vm.update { it.copy(clockSync = v) } }
                SwitchRow(Icons.Rounded.Visibility, "Mark readings as read", "Clears the monitor's 'new' marker after each sync", s.resetCounter) { v -> vm.update { it.copy(resetCounter = v) } }
                if (s.paired && !s.demoMode && vm.autoSyncSupported()) {
                    SwitchRow(
                        Icons.Rounded.Sync, "Sync automatically",
                        if (s.autoSync) autoSyncStatus(s.monitorSeenAt, s.lastSyncAt) else "In the background, whenever the monitor's Bluetooth is on",
                        s.autoSync,
                    ) { on -> if (on) withNotifications(true) { linkDialog = true } else vm.disableAutoSync() }
                }
                if (s.paired) {
                    SettingRow(Icons.Rounded.Key, "Pairing key", "Lets a reinstall or second phone sync without pairing again", onClick = { showKey = true })
                    SettingRow(Icons.Rounded.LinkOff, "Forget monitor", null, onClick = { confirmForget = true })
                } else {
                    SettingRow(Icons.Rounded.Key, "Enter a saved pairing key", "From another phone or an old install", onClick = { importKey = true })
                }
                SwitchRow(Icons.Rounded.Science, "Demo mode", "Try the app with a simulated monitor", s.demoMode) { v -> vm.update { it.copy(demoMode = v) } }
            }

            // ---- People ----
            Eyebrow("People · tap to rename", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(1), padding = PaddingValues(6.dp)) {
                ui.profiles.forEach { p ->
                    SettingRow(
                        Icons.Rounded.Person, p.name,
                        listOfNotNull(
                            p.userSlot?.let { "Monitor User $it" } ?: "Not linked to the monitor",
                            if (p.targetSys != null && p.targetDia != null) "target ${p.targetSys}/${p.targetDia}" else null,
                            p.usualArm?.let { "$it arm" },
                        ).joinToString(" · "),
                        onClick = { editProfile = p },
                    ) { Box(Modifier.size(14.dp).clip(CircleShape).background(Color(p.color))) }
                }
                SettingRow(Icons.Rounded.PersonAdd, "Add a person", "For manual or imported readings", onClick = { addProfile = true })
            }

            // ---- Reference & schedule ----
            Eyebrow("Reference and schedule", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(2)) {
                Text("Reference bands", style = MaterialTheme.typography.titleSmall)
                Text("Readings are coloured by the published categories you pick. This is a comparison, not a diagnosis.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    SlidingPills(Guideline.entries, s.guideline, { g -> vm.update { it.copy(guideline = g) } }, { if (it == Guideline.NONE) "None" else it.label })
                }
                if (s.guideline != Guideline.NONE) {
                    Spacer(Modifier.height(8.dp))
                    Text(s.guideline.citation, style = MaterialTheme.typography.labelSmall, color = c.muted)
                }
                Spacer(Modifier.height(18.dp))
                HourRange("Morning", s.morningStart, s.morningEnd, 0, 14, c.warning) { a, b -> vm.update { it.copy(morningStart = a, morningEnd = b) } }
                HourRange("Evening", s.eveningStart, s.eveningEnd, 12, 24, c.pulse) { a, b -> vm.update { it.copy(eveningStart = a, eveningEnd = b) } }
            }

            // ---- Reminders ----
            Eyebrow("Reminders", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(3), padding = PaddingValues(6.dp)) {
                ReminderRow(Icons.Rounded.WbSunny, "Morning reading", s.remindMorning, s.remindMorningAt,
                    onToggle = { on -> withNotifications(on) { vm.update { it.copy(remindMorning = on) } } },
                    onTime = { m -> pickReminder = "morning" to m })
                ReminderRow(Icons.Rounded.Bedtime, "Evening reading", s.remindEvening, s.remindEveningAt,
                    onToggle = { on -> withNotifications(on) { vm.update { it.copy(remindEvening = on) } } },
                    onTime = { m -> pickReminder = "evening" to m })
                Text(
                    "Skipped when everyone who measured this week already has a reading in that part of the day.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }

            // ---- Appearance ----
            Eyebrow("Appearance", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(3), padding = PaddingValues(6.dp)) {
                SettingRow(Icons.Rounded.DarkMode, "Theme", null) {
                    SlidingPills(ThemeMode.entries, s.themeMode, { m -> vm.update { it.copy(themeMode = m) } }, { it.name.lowercase().replaceFirstChar(Char::uppercase) })
                }
                SwitchRow(Icons.Rounded.Palette, "Wallpaper colours", "Use Material You colours (Android 12+)", s.dynamicColor) { v -> vm.update { it.copy(dynamicColor = v) } }
                SwitchRow(Icons.Rounded.Vibration, "Haptics", "Ticks while scrubbing charts", s.haptics) { v -> vm.update { it.copy(haptics = v) } }
            }

            // ---- Data ----
            Eyebrow("Your data · ${ui.total} readings", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(4), padding = PaddingValues(6.dp)) {
                SettingRow(Icons.Rounded.Backup, "Back up", "Everything in one file, optionally password-protected", onClick = { backupDialog = true })
                SettingRow(Icons.Rounded.Restore, "Restore from backup", "Merge into this phone or replace it", onClick = { openBackup.launch(arrayOf("application/json", "application/octet-stream", "*/*")) })
                SettingRow(Icons.Rounded.FileDownload, "Export CSV", "Works with the web app and spreadsheets", onClick = {
                    scope.launch { Files.shareFile(context, "bp-readings-all.csv", vm.csvAll(), "text/csv", "Export CSV") }
                })
                SettingRow(Icons.Rounded.FileUpload, "Import CSV", "From the BP Sync web app or another export", onClick = { openCsv.launch(arrayOf("text/*", "application/csv", "*/*")) })
                SettingRow(Icons.Rounded.BugReport, "Share debug log", "Packet log of the last 10 syncs (keys masked)", onClick = {
                    Files.shareFile(context, "bp-sync-log.txt", vm.debugLog(), "text/plain", "Share debug log")
                })
                if (ui.deleted.isNotEmpty()) SettingRow(
                    Icons.Rounded.RestoreFromTrash, "Deleted readings",
                    "${ui.deleted.size} hidden. Syncs won't add them back. Tap to restore.",
                    onClick = { showDeleted = true },
                )
                SettingRow(Icons.Rounded.DeleteForever, "Delete all readings", "From this phone only", onClick = { confirmDelete = true })
            }

            // ---- About ----
            Eyebrow("About", Modifier.padding(start = 4.dp, top = 6.dp))
            BpCard(Modifier.fillMaxWidth().revealIn(5)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Info, null, tint = c.muted)
                    Spacer(Modifier.width(10.dp))
                    Text("BP Sync 0.1", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Works with the HEM-7361T upper-arm monitor. Not affiliated with or endorsed by its maker. " +
                        "The Bluetooth protocol comes from the open-source omblepy project (userx14 and contributors) and UBPM. " +
                        "Motion design follows timings published by transitions.dev, beUI and affectUI.\n\n" +
                        "BP Sync shows the values your monitor recorded. It does not diagnose, and it is not medical advice.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- dialogs ----------

    if (backupDialog) BackupDialog(onDismiss = { backupDialog = false }) { pw, includeKey ->
        backupDialog = false
        scope.launch {
            pendingBackup = vm.backupBytes(pw, includeKey)
            createBackup.launch(vm.backupName())
        }
    }

    askPasswordFor?.let { bytes ->
        PasswordDialog(
            title = "Backup password",
            onDismiss = { askPasswordFor = null },
        ) { pw ->
            scope.launch {
                val r = vm.open(bytes, pw)
                if (r != null) { pendingRestore = r; askPasswordFor = null }
            }
        }
    }

    pendingRestore?.let { p ->
        var restorePairing by remember(p) { mutableStateOf(p.hasPairing) }
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup") },
            text = {
                Column {
                    Text("${p.readings} readings and ${p.profiles} people, made ${p.backup.createdAt.take(16).replace('T', ' ')}.")
                    Spacer(Modifier.height(8.dp))
                    Text("Merge adds what's missing and keeps everything on this phone. Replace deletes this phone's readings first.", color = c.muted, style = MaterialTheme.typography.bodySmall)
                    if (p.hasPairing) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { restorePairing = !restorePairing }) {
                            Checkbox(restorePairing, { restorePairing = it })
                            Text("Also restore the monitor pairing")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.restore(p, replace = false, restorePairing); pendingRestore = null }) { Text("Merge") } },
            dismissButton = { TextButton(onClick = { vm.restore(p, replace = true, restorePairing); pendingRestore = null }) { Text("Replace", color = c.danger) } },
        )
    }

    if (showKey) {
        val key = remember { vm.keyHex() }
        AlertDialog(
            onDismissRequest = { showKey = false },
            title = { Text("Pairing key") },
            text = {
                Column {
                    Text("Anyone with this key and the address can read the monitor. Keep it private.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    Spacer(Modifier.height(12.dp))
                    Text(s.deviceAddress ?: "", fontFamily = FontFamily.Monospace)
                    Text(key?.chunked(8)?.joinToString(" ") ?: "No key stored", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("BP Sync key", "${s.deviceAddress} $key"))
                    showKey = false
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { showKey = false }) { Text("Close") } },
        )
    }

    if (importKey) {
        var addr by remember { mutableStateOf("") }
        var key by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importKey = false },
            title = { Text("Enter pairing key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(addr, { addr = it }, label = { Text("Monitor address") }, placeholder = { Text("AA:BB:CC:DD:EE:FF") }, singleLine = true)
                    OutlinedTextField(key, { key = it }, label = { Text("Key (32 hex characters)") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { vm.importKey(addr, key); importKey = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { importKey = false }) { Text("Cancel") } },
        )
    }

    editProfile?.let { p -> ProfileDialog(p, onDismiss = { editProfile = null }, onSave = { np, slot ->
        if (slot != p.userSlot) vm.mapSlot(np, slot) else vm.saveProfile(np)
        editProfile = null
    }) }

    if (addProfile) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addProfile = false },
            title = { Text("Add a person") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.addProfile(name.trim()); addProfile = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { addProfile = false }) { Text("Cancel") } },
        )
    }

    // Closes by itself once the last one is restored.
    if (showDeleted && ui.deleted.isNotEmpty()) {
        DeletedReadingsDialog(ui, onRestore = vm::restoreReading, onClose = { showDeleted = false })
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete all readings?") },
        text = { Text("This wipes every reading from this phone, deleted ones included. Back up first if you might want them. Readings still on the monitor (its last 100 per user) come back on the next sync.") },
        confirmButton = { TextButton(onClick = { vm.deleteAll(); confirmDelete = false }) { Text("Delete", color = c.danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )

    pickReminder?.let { (which, m) ->
        val st = rememberTimePickerState(m / 60, m % 60, is24Hour = android.text.format.DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { pickReminder = null },
            confirmButton = {
                TextButton(onClick = {
                    val v = st.hour * 60 + st.minute
                    withNotifications(true) {
                        vm.update { if (which == "morning") it.copy(remindMorning = true, remindMorningAt = v) else it.copy(remindEvening = true, remindEveningAt = v) }
                    }
                    pickReminder = null
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { pickReminder = null }) { Text("Cancel") } },
            text = { TimePicker(st) },
        )
    }
    if (linkDialog) AlertDialog(
        onDismissRequest = { linkDialog = false },
        icon = { Icon(Icons.Rounded.Sync, null) },
        title = { Text("Sync automatically") },
        text = {
            Text(
                "Take a measurement (or short-press the monitor's Bluetooth button), then tap Continue while the monitor is still on. " +
                    "Android will ask to let BP Sync connect to it.\n\n" +
                    "After that, your phone syncs on its own after each measurement and shows a notification. " +
                    "You don't need to open the app."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                linkDialog = false
                vm.linkMonitor { sender -> linkLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) }
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { linkDialog = false }) { Text("Cancel") } },
    )

    if (confirmForget) AlertDialog(
        onDismissRequest = { confirmForget = false },
        title = { Text("Forget this monitor?") },
        text = { Text("The pairing key is deleted from this phone. Your readings stay. You'll need to pair again to sync.") },
        confirmButton = { TextButton(onClick = { vm.forget(); confirmForget = false }) { Text("Forget", color = c.danger) } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
    )
}

/** Status under the auto-sync switch: when Android last saw the monitor, so the user can tell it works. */
internal fun autoSyncStatus(seenAt: Long, lastSyncAt: Long, now: Long = System.currentTimeMillis()): String {
    if (seenAt == 0L) return "On · waiting to see the monitor"
    val seen = Fmt.ago(
        java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(seenAt), java.time.ZoneId.systemDefault()),
        java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), java.time.ZoneId.systemDefault()),
    )
    return if (lastSyncAt >= seenAt) "On · monitor seen and synced $seen" else "On · monitor last seen $seen"
}

@Composable
private fun HourRange(label: String, start: Int, end: Int, min: Int, max: Int, tint: Color, onChange: (Int, Int) -> Unit) {
    var range by remember(start, end) { mutableStateOf(start.toFloat()..end.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text("%02d:00 – %02d:00".format(range.start.roundToInt(), range.endInclusive.roundToInt()), style = MaterialTheme.typography.labelLarge, color = tint)
    }
    val colors = SliderDefaults.colors(
        thumbColor = tint, activeTrackColor = tint, inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
    )
    val thumb: @Composable (RangeSliderState) -> Unit = {
        Box(Modifier.size(22.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White).padding(5.dp).clip(CircleShape).background(tint))
    }
    RangeSlider(
        value = range, onValueChange = { range = it }, valueRange = min.toFloat()..max.toFloat(), steps = max - min - 1,
        onValueChangeFinished = { onChange(range.start.roundToInt(), range.endInclusive.roundToInt().coerceAtLeast(range.start.roundToInt() + 1)) },
        colors = colors,
        startThumb = thumb, endThumb = thumb,
        track = { st ->
            SliderDefaults.Track(
                rangeSliderState = st, colors = colors, modifier = Modifier.height(6.dp),
                drawStopIndicator = null, drawTick = { _, _ -> }, thumbTrackGapSize = 0.dp,
            )
        },
    )
}

@Composable
private fun BackupDialog(onDismiss: () -> Unit, onConfirm: (String?, Boolean) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var includeKey by remember { mutableStateOf(false) }
    var mismatch by remember { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Back up") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("A password encrypts the file (AES-256). Without one it's plain JSON anyone can read.", style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
                OutlinedTextField(pw, { pw = it }, label = { Text("Password (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                AnimatedVisibility(pw.isNotEmpty(), enter = fadeIn() + expandVertically(Motion.smooth()), exit = fadeOut() + shrinkVertically(Motion.smooth())) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            pw2, { pw2 = it }, label = { Text("Repeat password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.shake(if (mismatch > 0) mismatch else null),
                            isError = mismatch > 0 && pw != pw2,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeKey = !includeKey }) {
                            Checkbox(includeKey, { includeKey = it })
                            Text("Include the monitor pairing key", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (pw.isNotEmpty() && pw != pw2) mismatch++ else onConfirm(pw.ifEmpty { null }, includeKey && pw.isNotEmpty())
            }) { Text("Choose where to save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PasswordDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(pw, { pw = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation()) },
        confirmButton = { TextButton(onClick = { onConfirm(pw) }) { Text("Open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileDialog(p: ProfileEntity, onDismiss: () -> Unit, onSave: (ProfileEntity, Int?) -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var color by remember { mutableStateOf(p.color) }
    var slot by remember { mutableStateOf(p.userSlot) }
    var tSys by remember { mutableStateOf(p.targetSys?.toString() ?: "") }
    var tDia by remember { mutableStateOf(p.targetDia?.toString() ?: "") }
    var born by remember { mutableStateOf(p.birthYear?.toString() ?: "") }
    var arm by remember { mutableStateOf(p.usualArm ?: "") }
    val bornYear = born.toIntOrNull()?.takeIf { it in 1900..java.time.LocalDate.now().year }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit person") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name (shown on reports)") }, singleLine = true)
                OutlinedTextField(
                    born, { born = it.filter(Char::isDigit).take(4) }, label = { Text("Year of birth (optional)") }, singleLine = true,
                    isError = born.isNotEmpty() && bornYear == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReadingRepository.PROFILE_COLORS.forEach { col ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(Color(col))
                                .then(if (col == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { color = col },
                        )
                    }
                }
                Text("Monitor user", style = MaterialTheme.typography.labelLarge)
                SlidingPills(listOf(0, 1, 2), slot ?: 0, { slot = if (it == 0) null else it }, { if (it == 0) "None" else "User $it" })
                Text("Usual arm", style = MaterialTheme.typography.labelLarge)
                Text("Shown on reports. A 'left arm' or 'right arm' tag on a reading overrides it.", style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
                SlidingPills(listOf("", "left", "right"), arm, { arm = it }, { when (it) { "left" -> "Left"; "right" -> "Right"; else -> "Not set" } })
                Text("Personal target (optional)", style = MaterialTheme.typography.labelLarge)
                Text("A goal you agreed with your doctor, drawn as a line on charts.", style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(tSys, { tSys = it.filter(Char::isDigit).take(3) }, label = { Text("SYS") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(tDia, { tDia = it.filter(Char::isDigit).take(3) }, label = { Text("DIA") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && (born.isEmpty() || bornYear != null), onClick = {
                onSave(p.copy(name = name.trim(), color = color, targetSys = tSys.toIntOrNull(), targetDia = tDia.toIntOrNull(), birthYear = bornYear, usualArm = arm.ifEmpty { null }), slot)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@Composable
private fun ReminderRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, on: Boolean, minutes: Int, onToggle: (Boolean) -> Unit, onTime: (Int) -> Unit) {
    val time = java.time.LocalTime.of(minutes / 60, minutes % 60).format(Fmt.time)
    SettingRow(icon, title, if (on) "Every day at $time" else "Off", onClick = { onTime(minutes) }) {
        TagChip(time, selected = on, onClick = { onTime(minutes) })
        Spacer(Modifier.width(10.dp))
        Switch(checked = on, onCheckedChange = onToggle)
    }
}

/** Readings the user deleted. They stay hidden and syncs skip them; each can be put back. */
@Composable
fun DeletedReadingsDialog(ui: SettingsUi, onRestore: (dev.bpsync.app.data.ReadingEntity) -> Unit, onClose: () -> Unit) {
    val c = Bp.colors
    val names = ui.profiles.associate { it.id to it.name }
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Deleted readings") },
        text = {
            Column {
                Text(
                    "These stay deleted. Syncing won't add them back, even while the monitor still has them.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    ui.deleted.forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${r.systolic}/${r.diastolic} · ${r.pulse} bpm", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    listOfNotNull(r.measuredAt.format(fmt), names[r.profileId]).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                                )
                            }
                            TextButton(onClick = { onRestore(r) }) { Text("Restore") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}
