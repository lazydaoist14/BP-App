package dev.bpsync.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDateTime

class Converters {
    /** ISO-8601 strings sort chronologically, so ORDER BY works on them. */
    @TypeConverter fun fromLocal(v: LocalDateTime?): String? = v?.toString()
    @TypeConverter fun toLocal(v: String?): LocalDateTime? = v?.let(LocalDateTime::parse)
    @TypeConverter fun fromInstant(v: Instant?): Long? = v?.toEpochMilli()
    @TypeConverter fun toInstant(v: Long?): Instant? = v?.let(Instant::ofEpochMilli)
}

@Dao
interface ReadingDao {
    @Query("SELECT * FROM readings WHERE profileId = :profileId ORDER BY measuredAt DESC")
    fun observeForProfile(profileId: Long): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM readings WHERE profileId = :profileId ORDER BY measuredAt DESC")
    suspend fun forProfile(profileId: Long): List<ReadingEntity>

    @Query("SELECT * FROM readings ORDER BY measuredAt DESC")
    suspend fun all(): List<ReadingEntity>

    /** measuredAt is stored as ISO-8601 text, which sorts chronologically. */
    @Query("SELECT * FROM readings WHERE measuredAt >= :from ORDER BY measuredAt DESC")
    suspend fun since(from: LocalDateTime): List<ReadingEntity>

    @Query("SELECT COUNT(*) FROM readings")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM readings WHERE id = :id")
    suspend fun byId(id: Long): ReadingEntity?

    /** Returns the new row ids, -1 for duplicates (same device, slot and time). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(readings: List<ReadingEntity>): List<Long>

    @Update suspend fun update(reading: ReadingEntity)
    @Delete suspend fun delete(reading: ReadingEntity)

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
    entities = [ReadingEntity::class, ProfileEntity::class],
    version = 2,
    exportSchema = true,
    // 2: profiles.usualArm
    autoMigrations = [androidx.room.AutoMigration(from = 1, to = 2)],
)
@TypeConverters(Converters::class)
abstract class BpDatabase : RoomDatabase() {
    abstract fun readings(): ReadingDao
    abstract fun profiles(): ProfileDao
}
