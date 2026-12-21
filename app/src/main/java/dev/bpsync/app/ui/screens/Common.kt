package dev.bpsync.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import javax.inject.Singleton

/** The profile the user is looking at, and its readings, shared by every screen. */
@Singleton
class ActiveProfile @Inject constructor(private val repo: ReadingRepository, private val settings: SettingsRepository) {
    val profiles: Flow<List<ProfileEntity>> = repo.profilesFlow

    val active: Flow<ProfileEntity?> = combine(repo.profilesFlow, settings.settings.map { it.activeProfileId }.distinctUntilChanged()) { ps, id ->
        ps.firstOrNull { it.id == id } ?: ps.firstOrNull()
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val readings: Flow<List<ReadingEntity>> = active.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repo.readingsFor(id)
    }

    /** The active person's medication history, oldest first. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val medication: Flow<List<dev.bpsync.app.data.MedicationChange>> = active.map { it?.id }.distinctUntilChanged().flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repo.medicationFor(id)
    }

    suspend fun select(id: Long) = settings.update { it.copy(activeProfileId = id) }
}

object Fmt {
    val time: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dayHeader: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM")
    val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
    val medium: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val dateTime: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

    fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> d.format(if (d.year == today.year) dayHeader else DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
    }

    fun ago(t: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): String {
        val m = Duration.between(t, now).toMinutes()
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 60 * 24 -> "${m / 60} h ago"
            m < 60 * 24 * 2 -> "yesterday, ${t.format(time)}"
            m < 60 * 24 * 7 -> t.format(DateTimeFormatter.ofPattern("EEEE, HH:mm"))
            else -> t.format(dateTime)
        }
    }

    fun syncedAgo(epochMs: Long): String {
        if (epochMs == 0L) return "Tap to sync"
        val m = Duration.between(Instant.ofEpochMilli(epochMs), Instant.now()).toMinutes()
        return when {
            m < 1 -> "Synced just now"
            m < 60 -> "Synced $m min ago"
            m < 60 * 24 -> "Synced ${m / 60} h ago"
            else -> "Synced ${m / (60 * 24)} d ago"
        }
    }
}

object Files {
    fun shareFile(context: Context, name: String, bytes: ByteArray, mime: String, chooserTitle: String) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, name).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openFile(context: Context, name: String, bytes: ByteArray, mime: String) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val f = File(dir, name).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(view) }
            .onFailure { shareFile(context, name, bytes, mime, "Open with") }
    }

    fun write(context: Context, uri: Uri, bytes: ByteArray) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Couldn't open the file for writing")
    }

    fun read(context: Context, uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open the file")
}
