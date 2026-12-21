package dev.bpsync.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class Converters {
    /** ISO-8601 strings sort chronologically, so ORDER BY works on them. */
    @TypeConverter fun fromLocal(v: LocalDateTime?): String? = v?.toString()
    @TypeConverter fun toLocal(v: String?): LocalDateTime? = v?.let(LocalDateTime::parse)
    @TypeConverter fun fromInstant(v: Instant?): Long? = v?.toEpochMilli()
    @TypeConverter fun toInstant(v: Long?): Instant? = v?.let(Instant::ofEpochMilli)
    @TypeConverter fun fromDate(v: LocalDate?): String? = v?.toString()
    @TypeConverter fun toDate(v: String?): LocalDate? = v?.let(LocalDate::parse)
}

@Dao
interface MedicationDao {
    @Query("SELECT * FROM medication_changes WHERE profileId = :profileId ORDER BY startedOn")
    fun observeFor(profileId: Long): Flow<List<MedicationChange>>

    @Query("SELECT * FROM medication_changes ORDER BY profileId, startedOn")
    suspend fun all(): List<MedicationChange>

    /** A second change on the same day replaces the first (a correction). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(change: MedicationChange): Long

    @Query("DELETE FROM medication_changes WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM medication_changes") suspend fun deleteAll()
}

@Dao
interface ReadingDao {
    @Query("SELECT * FROM readings WHERE profileId = :profileId AND deleted = 0 ORDER BY measuredAt DESC")
    fun observeForProfile(profileId: Long): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM readings WHERE profileId = :profileId AND deleted = 0 ORDER BY measuredAt DESC")
    suspend fun forProfile(profileId: Long): List<ReadingEntity>

    @Query("SELECT * FROM readings WHERE deleted = 0 ORDER BY measuredAt DESC")
    suspend fun all(): List<ReadingEntity>

    /** Every row, deleted ones included: for backups, so a restore keeps them deleted. */
    @Query("SELECT * FROM readings ORDER BY measuredAt DESC")
    suspend fun everything(): List<ReadingEntity>

    @Query("SELECT * FROM readings WHERE deleted = 1 ORDER BY measuredAt DESC")
    fun observeDeleted(): Flow<List<ReadingEntity>>

    @Query("UPDATE readings SET deleted = :deleted WHERE id = :id")
    suspend fun setDeleted(id: Long, deleted: Boolean)

    /** measuredAt is stored as ISO-8601 text, which sorts chronologically. */
    @Query("SELECT * FROM readings WHERE measuredAt >= :from AND deleted = 0 ORDER BY measuredAt DESC")
    suspend fun since(from: LocalDateTime): List<ReadingEntity>

    @Query("SELECT COUNT(*) FROM readings WHERE deleted = 0")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM readings WHERE id = :id")
    suspend fun byId(id: Long): ReadingEntity?

    /** Returns the new row ids, -1 for duplicates (same device, slot and time). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(readings: List<ReadingEntity>): List<Long>

    @Update suspend fun update(reading: ReadingEntity)

    @Query("DELETE FROM readings") suspend fun deleteAll()

    @Query("UPDATE readings SET profileId = :profileId WHERE userSlot = :slot AND source != 'manual'")
    suspend fun reassignSlot(slot: Int, profileId: Long)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY id")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY id")
    suspend fun all(): List<ProfileEntity>

    @Insert suspend fun insert(profile: ProfileEntity): Long
    @Update suspend fun update(profile: ProfileEntity)

    @Query("DELETE FROM profiles") suspend fun deleteAll()
}

@Database(
    entities = [ReadingEntity::class, ProfileEntity::class, MedicationChange::class],
    version = 4,
    exportSchema = true,
    // 2: profiles.usualArm. 3: readings.deleted. 4: medication_changes
    autoMigrations = [androidx.room.AutoMigration(from = 1, to = 2), androidx.room.AutoMigration(from = 2, to = 3), androidx.room.AutoMigration(from = 3, to = 4)],
)
@TypeConverters(Converters::class)
abstract class BpDatabase : RoomDatabase() {
    abstract fun readings(): ReadingDao
    abstract fun profiles(): ProfileDao
    abstract fun medications(): MedicationDao
}
