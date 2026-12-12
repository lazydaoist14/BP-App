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
import dev.bpsync.app.sync.SyncLog
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.ui.components.Toaster
import kotlinx.coroutines.Dispatchers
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
)

/** A backup that was opened and is waiting for the user to choose merge or replace. */
data class PendingRestore(val backup: Backup) {
    val readings get() = backup.readings.size
    val profiles get() = backup.profiles.size
    val hasPairing get() = backup.pairing != null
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
) : ViewModel() {
    val ui: StateFlow<SettingsUi> = combine(settingsRepo.settings, repo.profilesFlow, repo.countFlow) { s, p, n -> SettingsUi(s, p, n) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUi())

    private fun say(m: String) = toaster.show(m)
    private fun ok(m: String) = toaster.success(m)
    private fun fail(m: String) = toaster.error(m)
    fun error(m: String) = fail(m)

    fun update(t: (Settings) -> Settings) = viewModelScope.launch { settingsRepo.update(t) }

    fun saveProfile(p: ProfileEntity) = viewModelScope.launch { repo.updateProfile(p) }
    fun mapSlot(p: ProfileEntity, slot: Int?) = viewModelScope.launch { repo.mapSlot(p, slot); say(if (slot == null) "${p.name} is no longer linked to the monitor" else "Monitor User $slot → ${p.name}") }
    fun addProfile(name: String) = viewModelScope.launch { val id = repo.addProfile(name); active.select(id) }

    fun keyHex(): String? = sync.exportKeyHex()

    fun importKey(address: String, hex: String) {
        val clean = hex.trim().lowercase()
        if (!Regex("^[0-9a-f]{32}$").matches(clean)) { fail("The key must be 32 hex characters"); return }
        if (!Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$").matches(address.trim())) { fail("The address looks like AA:BB:CC:DD:EE:FF"); return }
        sync.importPairing(address.trim().uppercase(), "Monitor", clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        ok("Pairing restored")
    }

    fun forget() = viewModelScope.launch { sync.forget(); say("Monitor forgotten") }

    // ---- backup / restore ----

    fun backupName() = "bp-sync-backup-${LocalDate.now()}.json"

    suspend fun backupBytes(password: String?, includeKey: Boolean): ByteArray = withContext(Dispatchers.Default) {
        val s = settingsRepo.current()
        val pairing = if (!password.isNullOrEmpty() && includeKey && s.deviceAddress != null) {
            vault.pairingKey()?.let { k -> BackupPairing(s.deviceAddress, s.deviceName, k.joinToString("") { "%02x".format(it) }) }
        } else null
        val b = BackupCodec.toBackup(repo.allProfiles(), repo.allReadings(), s, pairing)
        BackupCodec.encode(b, password)
    }

    fun onBackupWritten(n: Int) = ok("Backup saved · $n readings")

    fun isEncrypted(bytes: ByteArray) = BackupCodec.isEncrypted(bytes)

    /** Returns null and reports an error if the file can't be opened. */
    suspend fun open(bytes: ByteArray, password: String?): PendingRestore? = withContext(Dispatchers.Default) {
        runCatching { PendingRestore(BackupCodec.decode(bytes, password)) }
            .onFailure { fail(it.message ?: "Couldn't read the backup") }
            .getOrNull()
    }

    fun restore(p: PendingRestore, replace: Boolean, restorePairing: Boolean) = viewModelScope.launch {
        val profiles = BackupCodec.profilesOf(p.backup)
        val readings = BackupCodec.readingsOf(p.backup)
        val added = if (replace) repo.replaceAll(profiles, readings) else repo.merge(profiles, readings)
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

    suspend fun csvAll(): ByteArray = CsvCodec.export(repo.allReadings(), repo.allProfiles()).toByteArray()

    fun importCsv(bytes: ByteArray) = viewModelScope.launch {
        runCatching {
            val profiles = repo.ensureDefaultProfiles()
            val fallback = profiles.firstOrNull { it.id == ui.value.settings.activeProfileId }?.id ?: profiles.first().id
            val res = CsvCodec.import(bytes.decodeToString(), profiles, fallback)
            // Skip rows that already exist for the same person at the same minute (e.g. synced over BLE).
            val existing = repo.allReadings().map { it.profileId to it.measuredAt }.toHashSet()
            val fresh = res.rows.filter { (it.profileId to it.measuredAt) !in existing }
            val added = repo.insertImported(fresh)
            ok("Imported $added readings" + if (res.skipped > 0) " · ${res.skipped} rows skipped" else "")
        }.onFailure { fail(it.message ?: "Couldn't import that file") }
    }

    fun debugLog(): ByteArray = log.export().ifEmpty { "No syncs logged yet." }.toByteArray()

    fun deleteAll() = viewModelScope.launch { repo.deleteAllReadings(); say("All readings deleted from this phone") }
}
