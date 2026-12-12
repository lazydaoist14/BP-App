package dev.bpsync.app.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bpsync.omron.OmronLog
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** Packet log for the last 10 syncs, one file each, for the "Share debug log" button. */
@Singleton
class SyncLog @Inject constructor(@ApplicationContext context: Context) {
    private val dir = File(context.filesDir, "logs").apply { mkdirs() }
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    fun begin(kind: String): OmronLog {
        val f = File(dir, "${LocalDateTime.now().format(stamp)}-$kind.txt")
        dir.listFiles()?.sortedByDescending { it.name }?.drop(9)?.forEach { it.delete() }
        return OmronLog { line -> runCatching { f.appendText("${LocalDateTime.now().format(time)} $line\n") } }
    }

    /** All logs concatenated, newest first. */
    fun export(): String = dir.listFiles()?.sortedByDescending { it.name }?.joinToString("\n") {
        "===== ${it.name}\n" + it.readText()
    } ?: ""
}
