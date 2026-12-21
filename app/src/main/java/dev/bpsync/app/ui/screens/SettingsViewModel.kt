package dev.bpsync.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.KeyVault
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.export.Backup
import dev.bpsync.app.export.BackupCodec
import dev.bpsync.app.export.BackupPairing
import dev.bpsync.app.export.CsvCodec
import dev.bpsync.app.sync.CompanionLink
import dev.bpsync.app.sync.SyncLog
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.ui.components.Toaster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class SettingsUi(
    val settings: Settings = Settings(),
    val profiles: List<ProfileEntity> = emptyList(),
    val total: Int = 0,
    /** Readings the user deleted; syncs skip them, and they can be restored from here. */
    val deleted: List<dev.bpsync.app.data.ReadingEntity> = emptyList(),
)

/** A backup that was opened and is waiting for the user to choose merge or replace. */
data class PendingRestore(val backup: Backup) {
    val readings get() = backup.readings.count { !it.deleted }
    val profiles get() = backup.profiles.size
    val hasPairing get() = backup.pairing != null
}

/** What the Settings screen can ask for; lets the screen render without Hilt in previews. */
interface SettingsActions {
    fun update(t: (Settings) -> Settings): Job
    fun error(m: String)
    fun saveProfile(p: ProfileEntity): Job
    fun mapSlot(p: ProfileEntity, slot: Int?): Job
    fun addProfile(name: String): Job
    fun keyHex(): String?
    fun importKey(address: String, hex: String)
    fun forget(): Job
    fun backupName(): String
    suspend fun backupBytes(password: String?, includeKey: Boolean): ByteArray
    fun onBackupWritten(n: Int)
    fun isEncrypted(bytes: ByteArray): Boolean
    suspend fun open(bytes: ByteArray, password: String?): PendingRestore?
    fun restore(p: PendingRestore, replace: Boolean, restorePairing: Boolean): Job
    suspend fun csvAll(): ByteArray
    fun importCsv(bytes: ByteArray): Job
    fun debugLog(): ByteArray
    fun deleteAll(): Job

    // Background auto-sync. Defaults keep previews and fakes simple.
    fun autoSyncSupported(): Boolean = false
    /** Asks Android to link the monitor; [onDialog] launches the system consent dialog. */
    fun linkMonitor(onDialog: (android.content.IntentSender) -> Unit) {}
    fun onLinkResult(allowed: Boolean) {}
    fun disableAutoSync() {}

    fun restoreReading(r: dev.bpsync.app.data.ReadingEntity) {}
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val repo: ReadingRepository,
    private val vault: KeyVault,
    private val sync: SyncManager,
    private val log: SyncLog,
    private val active: ActiveProfile,
    private val toaster: Toaster,
    private val link: CompanionLink,
) : ViewModel(), SettingsActions {
    val ui: StateFlow<SettingsUi> = combine(settingsRepo.settings, repo.profilesFlow, repo.countFlow, repo.deletedFlow) { s, p, n, d -> SettingsUi(s, p, n, d) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUi())

    private fun say(m: String) = toaster.show(m)
    private fun ok(m: String) = toaster.success(m)
    private fun fail(m: String) = toaster.error(m)
    override fun error(m: String) = fail(m)

    override fun update(t: (Settings) -> Settings) = viewModelScope.launch { settingsRepo.update(t) }

    override fun saveProfile(p: ProfileEntity) = viewModelScope.launch { repo.updateProfile(p) }
    override fun mapSlot(p: ProfileEntity, slot: Int?) = viewModelScope.launch { repo.mapSlot(p, slot); say(if (slot == null) "${p.name} is no longer linked to the monitor" else "Monitor User $slot → ${p.name}") }
    override fun addProfile(name: String) = viewModelScope.launch { val id = repo.addProfile(name); active.select(id) }

    override fun keyHex(): String? = sync.exportKeyHex()

    override fun importKey(address: String, hex: String) {
        val clean = hex.trim().lowercase()
        if (!Regex("^[0-9a-f]{32}$").matches(clean)) { fail("The key must be 32 hex characters"); return }
        if (!Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$").matches(address.trim())) { fail("The address looks like AA:BB:CC:DD:EE:FF"); return }
        sync.importPairing(address.trim().uppercase(), "Monitor", clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        ok("Pairing restored")
    }

    override fun forget() = viewModelScope.launch {
        settingsRepo.current().deviceAddress?.let(link::unlink)
        settingsRepo.update { it.copy(autoSync = false) }
        sync.forget(); say("Monitor forgotten")
    }

    // ---- background auto-sync ----

    override fun autoSyncSupported() = link.supported

    override fun linkMonitor(onDialog: (android.content.IntentSender) -> Unit) {
        viewModelScope.launch {
            val address = settingsRepo.current().deviceAddress ?: return@launch fail("Pair your monitor first")
            if (link.isLinked(address)) return@launch onLinkResult(true)
            link.request(address, onDialog) { why ->
                fail("Android couldn't find the monitor. Take a measurement or short-press its Bluetooth button, then try again. ($why)")
            }
        }
    }

    override fun onLinkResult(allowed: Boolean) {
        viewModelScope.launch {
            val address = settingsRepo.current().deviceAddress ?: return@launch
            if (!allowed || !link.isLinked(address)) return@launch fail("Auto-sync needs your OK in Android's dialog")
            if (!link.observe(address)) return@launch fail("Android refused to watch for the monitor")
            settingsRepo.update { it.copy(autoSync = true) }
            ok("Auto-sync is on")
        }
    }

    override fun disableAutoSync() {
        viewModelScope.launch {
            settingsRepo.current().deviceAddress?.let(link::unlink)
            settingsRepo.update { it.copy(autoSync = false) }
            say("Auto-sync is off")
        }
    }

    // ---- backup / restore ----

    override fun backupName() = "bp-sync-backup-${LocalDate.now()}.json"

    override suspend fun backupBytes(password: String?, includeKey: Boolean): ByteArray = withContext(Dispatchers.Default) {
        val s = settingsRepo.current()
        val pairing = if (!password.isNullOrEmpty() && includeKey && s.deviceAddress != null) {
            vault.pairingKey()?.let { k -> BackupPairing(s.deviceAddress, s.deviceName, k.joinToString("") { "%02x".format(it) }) }
        } else null
        val b = BackupCodec.toBackup(repo.allProfiles(), repo.everyReading(), s, pairing, repo.allMedication())
        BackupCodec.encode(b, password)
    }

    override fun onBackupWritten(n: Int) = ok("Backup saved · $n readings")

    override fun isEncrypted(bytes: ByteArray) = BackupCodec.isEncrypted(bytes)

    /** Returns null and reports an error if the file can't be opened. */
    override suspend fun open(bytes: ByteArray, password: String?): PendingRestore? = withContext(Dispatchers.Default) {
        runCatching { PendingRestore(BackupCodec.decode(bytes, password)) }
            .onFailure { fail(it.message ?: "Couldn't read the backup") }
            .getOrNull()
    }

    override fun restore(p: PendingRestore, replace: Boolean, restorePairing: Boolean) = viewModelScope.launch {
        val profiles = BackupCodec.profilesOf(p.backup)
        val readings = BackupCodec.readingsOf(p.backup)
        val meds = BackupCodec.medicationsOf(p.backup)
        val added = if (replace) repo.replaceAll(profiles, readings, meds) else repo.merge(profiles, readings, meds)
        if (replace) p.backup.settings?.let { bs ->
            settingsRepo.update { cur ->
                bs.copy(onboarded = true, deviceAddress = cur.deviceAddress, deviceName = cur.deviceName, lastSyncAt = cur.lastSyncAt, activeProfileId = 0)
            }
        }
        if (restorePairing) p.backup.pairing?.let { pr ->
            sync.importPairing(pr.deviceAddress, pr.deviceName, pr.keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        }
        ok(if (replace) "Restored · $added readings" else "Merged · $added new readings")
    }

    // ---- CSV ----

    override suspend fun csvAll(): ByteArray = CsvCodec.export(repo.allReadings(), repo.allProfiles(), repo.allMedication()).toByteArray()

    override fun importCsv(bytes: ByteArray) = viewModelScope.launch {
        runCatching {
            val profiles = repo.ensureDefaultProfiles()
            val fallback = profiles.firstOrNull { it.id == ui.value.settings.activeProfileId }?.id ?: profiles.first().id
            val res = CsvCodec.import(bytes.decodeToString(), profiles, fallback)
            // Skip rows that already exist for the same person at the same minute (e.g. synced over BLE).
            val existing = repo.everyReading().map { it.profileId to it.measuredAt }.toHashSet()
            val fresh = res.rows.filter { (it.profileId to it.measuredAt) !in existing }
            val added = repo.insertImported(fresh)
            ok("Imported $added readings" + if (res.skipped > 0) " · ${res.skipped} rows skipped" else "")
        }.onFailure { fail(it.message ?: "Couldn't import that file") }
    }

    override fun debugLog(): ByteArray = log.export().ifEmpty { "No syncs logged yet." }.toByteArray()

    override fun restoreReading(r: dev.bpsync.app.data.ReadingEntity) {
        viewModelScope.launch { repo.restore(r); ok("Restored ${r.systolic}/${r.diastolic}") }
    }

    override fun deleteAll() = viewModelScope.launch { repo.deleteAllReadings(); say("All readings deleted from this phone") }
}
