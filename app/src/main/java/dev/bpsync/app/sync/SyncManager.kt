package dev.bpsync.app.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bpsync.app.ble.BleScanner
import dev.bpsync.app.ble.GattTransport
import dev.bpsync.app.ble.ScanHit
import dev.bpsync.app.data.KeyVault
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.di.AppScope
import dev.bpsync.omron.OmronException
import dev.bpsync.omron.OmronFlows
import dev.bpsync.omron.SyncOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncState {
    data object Idle : SyncState
    /** Waiting for the monitor to advertise. */
    data class Searching(val pairing: Boolean) : SyncState
    data object Connecting : SyncState
    data class Pairing(val stage: String) : SyncState
    data class Working(val stage: String, val progress: Float) : SyncState
    data class Done(val added: Int, val newestSys: Int?, val newestDia: Int?, val clockSet: Boolean) : SyncState
    data class Paired(val name: String) : SyncState
    data class Failed(val title: String, val hint: String) : SyncState

    val busy: Boolean get() = this is Searching || this is Connecting || this is Pairing || this is Working
}

@Singleton
class SyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
    private val scanner: BleScanner,
    private val vault: KeyVault,
    private val repo: ReadingRepository,
    private val settings: SettingsRepository,
    private val syncLog: SyncLog,
) {
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()
    private var job: Job? = null

    fun dismiss() { if (!_state.value.busy) _state.value = SyncState.Idle }

    fun cancel() {
        job?.cancel()
        _state.value = SyncState.Idle
    }

    fun sync() {
        if (_state.value.busy) return
        job = scope.launch {
            val s = settings.current()
            try {
                if (s.demoMode) syncDemo(s.clockSync) else syncReal()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = failure(e)
            }
        }
    }

    /**
     * Starts a sync (or joins the one already running) and suspends until it ends.
     * Used by the background auto-sync, which has no screen to watch [state].
     */
    suspend fun syncAndWait(): SyncState {
        sync()
        job?.join()
        return _state.value
    }

    private suspend fun syncDemo(clockSync: Boolean) {
        _state.value = SyncState.Searching(pairing = false)
        delay(900)
        _state.value = SyncState.Connecting
        delay(500)
        val device = DemoMonitor.create()
        val log = syncLog.begin("demo-sync")
        val result = OmronFlows.sync(
            device, DemoMonitor.KEY,
            SyncOptions(setClockTo = if (clockSync) LocalDateTime.now() else null),
            log = log,
            progress = { f, stage -> _state.value = SyncState.Working(stage, f) },
        )
        finish("demo", result)
    }

    private suspend fun syncReal() {
        val s = settings.current()
        val address = s.deviceAddress ?: throw IllegalStateException("not paired")
        val key = vault.pairingKey() ?: throw OmronException.WrongKey()
        if (!scanner.hasPermissions()) throw SecurityException("permission")
        if (!scanner.isBluetoothOn) throw IllegalStateException("bt off")

        _state.value = SyncState.Searching(pairing = false)
        // Wait until the monitor advertises: after a measurement, or after a short press of its Bluetooth button.
        val hit = withTimeoutOrNull(60_000) { scanner.scan(address = address).first { it.address.equals(address, ignoreCase = true) } }
            ?: throw OmronException.Timeout("search")
        val log = syncLog.begin("sync")
        val transport = GattTransport(context, hit.device, log)
        try {
            _state.value = SyncState.Connecting
            withContext(Dispatchers.IO) { transport.connect() }
            val result = OmronFlows.sync(
                transport, key,
                SyncOptions(setClockTo = if (s.clockSync) LocalDateTime.now() else null, resetUnreadCounter = s.resetCounter),
                log = log,
                progress = { f, stage -> _state.value = SyncState.Working(stage, f) },
            )
            finish(address, result)
        } finally {
            transport.close()
        }
    }

    private suspend fun finish(deviceId: String, result: dev.bpsync.omron.SyncResult) {
        _state.value = SyncState.Working("Saving", 1f)
        val outcome = repo.saveSync(deviceId, result)
        settings.update { it.copy(lastSyncAt = System.currentTimeMillis()) }
        _state.value = SyncState.Done(outcome.added, outcome.newest?.systolic, outcome.newest?.diastolic, result.clockSet)
    }

    /** First-time pairing with a device the user picked from the scan. */
    fun pair(hit: ScanHit) {
        if (_state.value.busy) return
        job = scope.launch {
            val log = syncLog.begin("pair")
            val transport = GattTransport(context, hit.device, log)
            try {
                _state.value = SyncState.Connecting
                withContext(Dispatchers.IO) { transport.connect() }
                _state.value = SyncState.Pairing("Accept the Bluetooth pairing request if Android asks")
                val key = vault.newKey()
                OmronFlows.pair(transport, key, log = log)
                vault.store(key)
                settings.update { it.copy(deviceAddress = hit.address, deviceName = hit.name ?: "Monitor", demoMode = false) }
                _state.value = SyncState.Paired(hit.name ?: "your monitor")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = failure(e, pairing = true)
            } finally {
                transport.close()
            }
        }
    }

    /** Demo pairing: exercises the real pairing flow against the simulated monitor. */
    fun pairDemo() {
        if (_state.value.busy) return
        job = scope.launch {
            _state.value = SyncState.Connecting
            delay(700)
            _state.value = SyncState.Pairing("Programming a new key")
            val dev = DemoMonitor.create().apply { pairingMode = true; replyDelayMs = 60 }
            OmronFlows.pair(dev, DemoMonitor.KEY, log = syncLog.begin("demo-pair"))
            settings.update { it.copy(demoMode = true, deviceName = "Demo monitor") }
            _state.value = SyncState.Paired("Demo monitor")
        }
    }

    /** Restores a pairing from a backup or a typed key. */
    fun importPairing(address: String, name: String?, key: ByteArray) {
        vault.store(key)
        scope.launch { settings.update { it.copy(deviceAddress = address, deviceName = name ?: "Monitor", demoMode = false) } }
    }

    fun exportKeyHex(): String? = vault.pairingKey()?.joinToString("") { "%02x".format(it) }

    suspend fun forget() {
        vault.clear()
        settings.update { it.copy(deviceAddress = null, deviceName = null, demoMode = false) }
        _state.value = SyncState.Idle
    }

    private fun failure(e: Throwable, pairing: Boolean = false): SyncState.Failed = when {
        e is SecurityException -> SyncState.Failed("Bluetooth permission needed", "Allow Nearby devices for BP Sync, then try again.")
        e is IllegalStateException && e.message == "bt off" -> SyncState.Failed("Bluetooth is off", "Turn on Bluetooth and try again.")
        e is IllegalStateException && e.message == "not paired" -> SyncState.Failed("No monitor paired", "Pair your monitor first (Settings → Device).")
        e is OmronException.Timeout && e.message == "search" -> SyncState.Failed(
            "Monitor not found",
            "Sync right after a measurement while the monitor is on, or short-press its Bluetooth button. Force-stop other BP apps.",
        )
        e is OmronException.WrongKey -> SyncState.Failed("Key mismatch", "Another app re-paired the monitor. Pair again: hold the Bluetooth button until -P- blinks.")
        e is OmronException.NotInPairingMode -> SyncState.Failed("Not in pairing mode", "Hold the monitor's Bluetooth button until -P- blinks, then try again.")
        e is OmronException.Timeout -> SyncState.Failed("The monitor stopped answering", "It may have switched off. Press the Bluetooth button and try again.")
        e is OmronException -> SyncState.Failed(if (pairing) "Pairing failed" else "Sync failed", e.message ?: "Try again.")
        else -> SyncState.Failed(if (pairing) "Pairing failed" else "Sync failed", e.message ?: e.javaClass.simpleName)
    }
}
