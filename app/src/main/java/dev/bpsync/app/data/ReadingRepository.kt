package dev.bpsync.app.data

import androidx.room.withTransaction
import dev.bpsync.omron.SyncResult
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class SaveOutcome(val added: Int, val addedPerSlot: Map<Int, Int>, val newest: ReadingEntity?)

@Singleton
class ReadingRepository @Inject constructor(private val db: BpDatabase) {
    private val readings = db.readings()
    private val profiles = db.profiles()
    private val meds = db.medications()

    fun medicationFor(profileId: Long): Flow<List<MedicationChange>> = meds.observeFor(profileId)
    suspend fun allMedication() = meds.all()
    suspend fun medicationHistory(profileId: Long) = MedicationHistory(meds.all().filter { it.profileId == profileId })
    suspend fun logMedication(c: MedicationChange) = meds.upsert(c)
    suspend fun deleteMedication(id: Long) = meds.delete(id)

    val profilesFlow: Flow<List<ProfileEntity>> = profiles.observeAll()
    val countFlow: Flow<Int> = readings.observeCount()

    fun readingsFor(profileId: Long): Flow<List<ReadingEntity>> = readings.observeForProfile(profileId)
    suspend fun listFor(profileId: Long) = readings.forProfile(profileId)
    suspend fun allReadings() = readings.all()
    /** For backups: deleted readings too, so they stay deleted after a restore. */
    suspend fun everyReading() = readings.everything()
    val deletedFlow: Flow<List<ReadingEntity>> = readings.observeDeleted()
    suspend fun allProfiles() = profiles.all()

    /** Creates "User 1" and "User 2" mapped to the monitor's two slots on first launch. */
    suspend fun ensureDefaultProfiles(): List<ProfileEntity> {
        val existing = profiles.all()
        if (existing.isNotEmpty()) return existing
        profiles.insert(ProfileEntity(name = "User 1", color = PROFILE_COLORS[0], userSlot = 1))
        profiles.insert(ProfileEntity(name = "User 2", color = PROFILE_COLORS[1], userSlot = 2))
        return profiles.all()
    }

    suspend fun updateProfile(p: ProfileEntity) = profiles.update(p)

    /** Changing which person a monitor slot belongs to moves that slot's synced readings too. */
    suspend fun mapSlot(profile: ProfileEntity, slot: Int?) = db.withTransaction {
        val all = profiles.all()
        if (slot != null) {
            all.filter { it.userSlot == slot && it.id != profile.id }.forEach { profiles.update(it.copy(userSlot = null)) }
            readings.reassignSlot(slot, profile.id)
        }
        profiles.update(profile.copy(userSlot = slot))
    }

    suspend fun addProfile(name: String): Long {
        val n = profiles.all().size
        return profiles.insert(ProfileEntity(name = name, color = PROFILE_COLORS[n % PROFILE_COLORS.size], userSlot = null))
    }

    /** Stores a sync. De-duplicated by (device, slot, time); never deletes anything (CLAUDE.md rule 4). */
    suspend fun saveSync(deviceId: String, result: SyncResult, zone: ZoneId = ZoneId.systemDefault()): SaveOutcome {
        val profs = ensureDefaultProfiles()
        val now = Instant.now()
        val perSlot = mutableMapOf<Int, Int>()
        var newest: ReadingEntity? = null
        db.withTransaction {
            result.users.forEachIndexed { index, records ->
                val slot = index + 1
                val profileId = profs.firstOrNull { it.userSlot == slot }?.id ?: profs.first().id
                val rows = records.map {
                    ReadingEntity(
                        deviceId = deviceId, userSlot = slot, profileId = profileId,
                        measuredAt = it.time, zoneId = zone.id,
                        systolic = it.systolic, diastolic = it.diastolic, pulse = it.pulse,
                        irregularHeartbeat = it.irregularHeartbeat, bodyMovement = it.bodyMovement,
                        raw = it.raw, source = "ble", syncedAt = now,
                    )
                }
                val ids = readings.insertAll(rows)
                val added = rows.filterIndexed { i, _ -> ids[i] != -1L }
                perSlot[slot] = added.size
                added.maxByOrNull { it.measuredAt }?.let { if (newest == null || it.measuredAt > newest!!.measuredAt) newest = it }
            }
        }
        return SaveOutcome(perSlot.values.sum(), perSlot, newest)
    }

    suspend fun addManual(profileId: Long, time: LocalDateTime, sys: Int, dia: Int, pulse: Int, note: String?): Boolean {
        val ids = readings.insertAll(listOf(ReadingEntity(
            deviceId = "manual", userSlot = 0, profileId = profileId, measuredAt = time,
            zoneId = ZoneId.systemDefault().id, systolic = sys, diastolic = dia, pulse = pulse,
            irregularHeartbeat = false, bodyMovement = false, raw = null, source = "manual",
            note = note?.takeIf { it.isNotBlank() }, syncedAt = Instant.now(),
        )))
        return ids.firstOrNull() != -1L
    }

    suspend fun update(r: ReadingEntity) = readings.update(r)
    /** Hides the reading for good: it stays in the table so syncs skip it (see [ReadingEntity.deleted]). */
    suspend fun delete(r: ReadingEntity) = readings.setDeleted(r.id, true)
    suspend fun restore(r: ReadingEntity) = readings.setDeleted(r.id, false)

    suspend fun insertImported(rows: List<ReadingEntity>): Int = readings.insertAll(rows).count { it != -1L }

    /** Replaces everything with a backup's contents. Profile ids are remapped. */
    suspend fun replaceAll(newProfiles: List<ProfileEntity>, newReadings: List<ReadingEntity>, newMeds: List<MedicationChange> = emptyList()): Int = db.withTransaction {
        readings.deleteAll()
        meds.deleteAll()
        profiles.deleteAll()
        val map = newProfiles.associate { it.id to profiles.insert(it.copy(id = 0)) }
        val fallback = map.values.firstOrNull() ?: profiles.insert(ProfileEntity(name = "User 1", color = PROFILE_COLORS[0], userSlot = 1))
        newMeds.forEach { m -> map[m.profileId]?.let { meds.upsert(m.copy(id = 0, profileId = it)) } }
        readings.insertAll(newReadings.map { it.copy(id = 0, profileId = map[it.profileId] ?: fallback) }).count { it != -1L }
    }

    /** Merges a backup: profiles matched by name, readings de-duplicated. */
    suspend fun merge(newProfiles: List<ProfileEntity>, newReadings: List<ReadingEntity>, newMeds: List<MedicationChange> = emptyList()): Int = db.withTransaction {
        val existing = profiles.all().toMutableList()
        val map = newProfiles.associate { p ->
            val match = existing.firstOrNull { it.name.equals(p.name, ignoreCase = true) }
                ?: existing.firstOrNull { p.userSlot != null && it.userSlot == p.userSlot }
            p.id to (match?.id ?: profiles.insert(p.copy(id = 0, userSlot = null)).also {
                existing += p.copy(id = it)
            })
        }
        val fallback = existing.firstOrNull()?.id ?: profiles.insert(ProfileEntity(name = "User 1", color = PROFILE_COLORS[0], userSlot = 1))
        // A day this phone already has a change for keeps this phone's entry.
        val known = meds.all().map { it.profileId to it.startedOn }.toHashSet()
        newMeds.forEach { m -> map[m.profileId]?.let { pid -> if ((pid to m.startedOn) !in known) meds.upsert(m.copy(id = 0, profileId = pid)) } }
        readings.insertAll(newReadings.map { it.copy(id = 0, profileId = map[it.profileId] ?: fallback) }).count { it != -1L }
    }

    suspend fun deleteAllReadings() = readings.deleteAll()

    companion object {
        val PROFILE_COLORS = listOf(
            0xFFEF4E5A.toInt(), 0xFF13B5C6.toInt(), 0xFF8E7CF0.toInt(),
            0xFFF0A20B.toInt(), 0xFF2FBF71.toInt(), 0xFFE36BB5.toInt(),
        )
    }
}
