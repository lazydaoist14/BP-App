package dev.bpsync.app.ui.screens

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.imePadding
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.ble.BleScanner
import dev.bpsync.app.ble.ScanHit
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.MonitorIllustration
import dev.bpsync.app.ui.components.MonitorMode
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.RadarRings
import dev.bpsync.app.ui.motion.ShimmerText
import dev.bpsync.app.ui.motion.SuccessCheck
import dev.bpsync.app.ui.motion.TextReveal
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.motion.shake
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class PairStep { INTRO, SCAN, PAIRING }

/** What the pairing screen can ask for; lets it render without Hilt in previews. */
interface PairingActions {
    fun hasPermissions(): Boolean
    fun bluetoothOn(): Boolean
    fun startScan(showAll: Boolean)
    fun stopScan()
    fun pair(hit: ScanHit)
    fun pairDemo()
    fun reset()
    /** Names the people behind the monitor's User 1 and User 2 buttons. */
    fun nameUsers(user1: String, user2: String)
}

@HiltViewModel
class PairingViewModel @Inject constructor(
    private val scanner: BleScanner,
    private val sync: SyncManager,
    private val repo: dev.bpsync.app.data.ReadingRepository,
) : ViewModel(), PairingActions {
    /** Current names for monitor User 1 and User 2. */
    val names: StateFlow<List<String>> = repo.profilesFlow
        .map { ps -> listOf(1, 2).map { slot -> ps.firstOrNull { it.userSlot == slot }?.name ?: "User $slot" } }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), listOf("User 1", "User 2"))

    init { viewModelScope.launch { repo.ensureDefaultProfiles() } }

    override fun nameUsers(user1: String, user2: String) {
        viewModelScope.launch {
            val ps = repo.ensureDefaultProfiles()
            listOf(1 to user1, 2 to user2).forEach { (slot, n) ->
                val name = n.trim()
                ps.firstOrNull { it.userSlot == slot }?.takeIf { name.isNotEmpty() && it.name != name }?.let { repo.updateProfile(it.copy(name = name)) }
            }
        }
    }

    val syncState: StateFlow<SyncState> = sync.state
    private val _hits = MutableStateFlow<List<ScanHit>>(emptyList())
    val hits: StateFlow<List<ScanHit>> = _hits.asStateFlow()
    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()
    private var scanJob: Job? = null

    override fun hasPermissions() = scanner.hasPermissions()
    override fun bluetoothOn() = scanner.isBluetoothOn

    override fun startScan(showAll: Boolean) {
        scanJob?.cancel()
        _hits.value = emptyList()
        _scanError.value = null
        scanJob = viewModelScope.launch {
            scanner.scan(showAll)
                .catch { _scanError.value = it.message }
                .collect { hit ->
                    val list = _hits.value.filterNot { it.address == hit.address } + hit
                    _hits.value = list.sortedWith(compareByDescending<ScanHit> { it.looksLikeMonitor }.thenByDescending { it.rssi })
                }
        }
    }

    override fun stopScan() { scanJob?.cancel() }

    override fun pair(hit: ScanHit) { stopScan(); sync.pair(hit) }
    override fun pairDemo() { sync.pairDemo() }
    override fun reset() { sync.dismiss() }

    override fun onCleared() { stopScan() }
}

@Composable
fun PairingScreen(onBack: () -> Unit, onDone: () -> Unit, vm: PairingViewModel = hiltViewModel()) {
    val hits by vm.hits.collectAsStateWithLifecycle()
    val scanError by vm.scanError.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    PairingContent(hits, scanError, sync, vm, onBack, onDone, names = names)
}

@Composable
fun PairingContent(
    hits: List<ScanHit>,
    scanError: String?,
    sync: SyncState,
    vm: PairingActions,
    onBack: () -> Unit,
    onDone: () -> Unit,
    initialStep: PairStep = PairStep.INTRO,
    names: List<String> = listOf("User 1", "User 2"),
) {
    var step by remember { mutableStateOf(initialStep) }
    var showAll by remember { mutableStateOf(false) }
    var permDenied by remember { mutableStateOf(false) }
    val c = Bp.colors

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (vm.bluetoothOn()) { step = PairStep.SCAN; vm.startScan(showAll) }
    }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) {
            permDenied = false
            if (vm.bluetoothOn()) { step = PairStep.SCAN; vm.startScan(showAll) }
            else enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else permDenied = true
    }
    fun begin() {
        if (!vm.hasPermissions()) perms.launch(BleScanner.requiredPermissions())
        else if (!vm.bluetoothOn()) enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        else { step = PairStep.SCAN; vm.startScan(showAll) }
    }
    DisposableEffect(Unit) { onDispose { vm.stopScan(); vm.reset() } }
    // Landscape phones: smaller pictures, so the steps and buttons stay in view.
    val short = LocalConfiguration.current.screenHeightDp < 480

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                when (step) {
                    PairStep.INTRO -> onBack()
                    PairStep.SCAN -> { vm.stopScan(); step = PairStep.INTRO }
                    PairStep.PAIRING -> if (!sync.busy) { vm.reset(); step = PairStep.SCAN; vm.startScan(showAll) }
                }
            }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Pair monitor", style = MaterialTheme.typography.titleLarge)
        }

        AnimatedContent(
            step,
            transitionSpec = {
                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)) { (it * 0.08f * dir).toInt() } + fadeIn(tween(Motion.FAST, easing = Motion.SmoothOut))) togetherWith
                    (slideOutHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)) { (-it * 0.08f * dir).toInt() } + fadeOut(tween(Motion.QUICK)))
            },
            label = "pairStep",
            modifier = Modifier.weight(1f),
        ) { s ->
            when (s) {
                PairStep.INTRO -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = if (short) 170.dp else 380.dp).fillMaxWidth().aspectRatio(1.3f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        MonitorIllustration(MonitorMode.HOLD_FOR_PAIRING, Modifier.fillMaxSize(0.85f))
                    }
                    TextReveal("Hold the Bluetooth button until -P- blinks", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(16.dp))
                    listOf(
                        "Force-stop the official monitor app so it doesn't hold the connection.",
                        "Keep the phone within a metre of the monitor.",
                        "Android will ask to pair. Accept it.",
                        "Pairing replaces the official app's key; it will need to pair again if you go back to it.",
                    ).forEachIndexed { i, t ->
                        Row(Modifier.padding(vertical = 6.dp).revealIn(i + 2), verticalAlignment = Alignment.Top) {
                            Box(Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", style = MaterialTheme.typography.labelMedium)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(t, style = MaterialTheme.typography.bodyMedium, color = c.muted)
                        }
                    }
                    if (permDenied) {
                        Text("BP Sync needs the Nearby devices permission to find your monitor. You can allow it in system settings.", color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp).shake(permDenied))
                    }
                    Spacer(Modifier.height(20.dp))
                    PillButton("It's blinking -P-", ::begin, Modifier.fillMaxWidth(), icon = Icons.Rounded.Bluetooth)
                    TextButton(onClick = { step = PairStep.PAIRING; vm.pairDemo() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("No monitor nearby? Use a demo monitor")
                    }
                }

                PairStep.SCAN -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                    Box(Modifier.fillMaxWidth().height(if (short) 90.dp else 200.dp), contentAlignment = Alignment.Center) {
                        RadarRings(Modifier.size(if (short) 90.dp else 200.dp), MaterialTheme.colorScheme.secondary)
                        Icon(Icons.Rounded.Bluetooth, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
                    }
                    ShimmerText(
                        if (hits.isEmpty()) "Looking for monitors…" else "Tap your monitor",
                        style = MaterialTheme.typography.titleLarge, base = c.muted, highlight = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    if (hits.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "The monitor should show a blinking -P-. If it has stopped, hold its Bluetooth button again. " +
                                "Still nothing after 20 seconds? Turn on \"Show all nearby Bluetooth devices\" below.",
                            style = MaterialTheme.typography.bodyMedium, color = c.muted,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().revealIn(0, baseDelay = 600),
                        )
                    }
                    scanError?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) }
                    Spacer(Modifier.height(16.dp))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(hits, key = { it.address }) { h ->
                            BpCard(Modifier.fillMaxWidth().animateItem().revealIn(0, duration = 450), onClick = { step = PairStep.PAIRING; vm.pair(h) }, padding = PaddingValues(16.dp), radius = 20.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Bluetooth, null, tint = if (h.looksLikeMonitor) MaterialTheme.colorScheme.secondary else c.muted)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(h.name ?: "Unnamed device", style = MaterialTheme.typography.titleMedium)
                                        Text(h.address + if (h.looksLikeMonitor) " · looks like a BP monitor" else "", style = MaterialTheme.typography.bodySmall, color = c.muted)
                                    }
                                    Icon(Icons.Rounded.SignalCellularAlt, null, tint = c.muted.copy(alpha = ((h.rssi + 100) / 60f).coerceIn(0.25f, 1f)))
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text("Show all nearby Bluetooth devices", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(showAll, { showAll = it; vm.startScan(it) })
                    }
                }

                PairStep.PAIRING -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    when (val st = sync) {
                        is SyncState.Paired -> {
                            SuccessCheck(color = c.success, size = 96.dp)
                            Spacer(Modifier.height(24.dp))
                            TextReveal("Paired with ${st.name}", style = MaterialTheme.typography.headlineSmall)
                            Spacer(Modifier.height(8.dp))
                            Text("That was the only time you need to pair. From now on, measure and tap Sync. Turn on Sync automatically in Settings and even that happens by itself.", style = MaterialTheme.typography.bodyMedium, color = c.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            BpCard(Modifier.widthIn(max = if (short) 260.dp else 480.dp).fillMaxWidth().aspectRatio(2.0f)) {
                                MonitorIllustration(MonitorMode.SHORT_PRESS, Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.height(16.dp))
                            // Default names start empty so typing a real name needs no deleting first.
                            fun initial(i: Int) = names.getOrNull(i)?.takeUnless { it == "User ${i + 1}" }.orEmpty()
                            var n1 by remember(names) { mutableStateOf(initial(0)) }
                            var n2 by remember(names) { mutableStateOf(initial(1)) }
                            BpCard(Modifier.fillMaxWidth().revealIn(1, baseDelay = 300)) {
                                Text("Who uses the monitor?", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Names for the monitor's two user buttons. They appear in the app and on reports, and you can change them later in Settings.",
                                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                                )
                                Spacer(Modifier.height(12.dp))
                                androidx.compose.material3.OutlinedTextField(
                                    n1, { n1 = it.take(40) }, label = { Text("User 1") }, placeholder = { Text("e.g. Dad") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                androidx.compose.material3.OutlinedTextField(
                                    n2, { n2 = it.take(40) }, label = { Text("User 2") }, placeholder = { Text("e.g. Mom, or leave empty") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                )
                            }
                            Spacer(Modifier.height(20.dp))
                            PillButton("Done", { vm.nameUsers(n1, n2); onDone() }, Modifier.fillMaxWidth())
                        }
                        is SyncState.Failed -> {
                            BpCard(Modifier.fillMaxWidth().shake(st.title)) {
                                Eyebrow("Couldn't pair", color = c.danger)
                                Spacer(Modifier.height(6.dp))
                                Text(st.title, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(4.dp))
                                Text(st.hint, style = MaterialTheme.typography.bodyMedium, color = c.muted)
                            }
                            Spacer(Modifier.height(20.dp))
                            PillButton("Try again", { vm.reset(); step = PairStep.INTRO }, Modifier.fillMaxWidth())
                        }
                        else -> {
                            Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
                                RadarRings(Modifier.size(180.dp), c.warning, period = 1800)
                                Icon(Icons.Rounded.Bluetooth, null, tint = c.warning, modifier = Modifier.size(36.dp))
                            }
                            Spacer(Modifier.height(20.dp))
                            ShimmerText(
                                when (st) { SyncState.Connecting -> "Connecting…"; is SyncState.Pairing -> "Pairing…"; else -> "Working…" },
                                style = MaterialTheme.typography.headlineSmall, base = c.muted, highlight = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                (st as? SyncState.Pairing)?.stage ?: "Keep the monitor showing -P-",
                                style = MaterialTheme.typography.bodyMedium, color = c.muted,
                            )
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(step) { if (step != PairStep.SCAN) vm.stopScan() }
}
