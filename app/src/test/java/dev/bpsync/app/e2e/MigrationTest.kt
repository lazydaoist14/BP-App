package dev.bpsync.app.e2e

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.bpsync.app.data.BpDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Installed copies hold real readings in a version-1 database. This builds such a file from the
 * exported v1 schema, opens it with the current app code and checks nothing is lost.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun schema(version: Int): JSONObject {
        // Unit tests run with the module directory as working directory.
        val f = File("schemas/dev.bpsync.app.data.BpDatabase/$version.json")
        return JSONObject(f.readText()).getJSONObject("database")
    }

    @Test fun version1DatabaseUpgradesWithEverythingKept() = runBlocking {
        val name = "migrate-test.db"
        context.deleteDatabase(name)
        val v1 = schema(1)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            val entities = v1.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                val table = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                val idx = e.optJSONArray("indices")
                if (idx != null) for (k in 0 until idx.length()) db.execSQL(idx.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = v1.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO profiles (id, name, color, userSlot, birthYear, targetSys, targetDia) VALUES (1, 'Dad', -1, 1, 1958, 130, 80)")
            db.execSQL(
                "INSERT INTO readings (deviceId, userSlot, profileId, measuredAt, zoneId, systolic, diastolic, pulse, irregularHeartbeat, " +
                    "bodyMovement, raw, source, note, tags, excluded, syncedAt) VALUES " +
                    "('AA:BB:CC:DD:EE:FF', 1, 1, '2026-12-10T07:45:00', 'Asia/Kolkata', 128, 82, 70, 1, 0, " +
                    "X'677046e90b42c00000000000000000ff', 'ble', 'after walk', 'left arm', 0, 1765350000000)",
            )
            db.version = 1
        }

        val room = Room.databaseBuilder(context, BpDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val dad = room.profiles().all().single()
            assertEquals("Dad", dad.name)
            assertEquals(1958, dad.birthYear)
            assertNull("new column starts empty", dad.usualArm)
            val r = room.readings().since(java.time.LocalDateTime.of(2026, 1, 1, 0, 0)).single()
            assertEquals(128, r.systolic)
            assertEquals(true, r.irregularHeartbeat)
            assertEquals("left", r.arm(null))
            assertArrayEquals(
                "raw bytes survive",
                "677046e90b42c00000000000000000ff".chunked(2).map { it.toInt(16).toByte() }.toByteArray(), r.raw,
            )
            // The new column is writable.
            room.profiles().update(dad.copy(usualArm = "right"))
            assertEquals("right", room.profiles().all().single().usualArm)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
