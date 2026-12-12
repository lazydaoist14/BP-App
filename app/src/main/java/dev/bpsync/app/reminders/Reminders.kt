package dev.bpsync.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bpsync.app.MainActivity
import dev.bpsync.app.R
import dev.bpsync.app.data.BpDatabase
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class Slot(val id: Int, val label: String) { MORNING(1, "morning"), EVENING(2, "evening") }

/** Pure scheduling and wording rules, kept apart from Android so they can be unit tested. */
object ReminderRules {
    /** The next time at [minutes] past midnight strictly after [now]. */
    fun nextAt(now: LocalDateTime, minutes: Int): LocalDateTime {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /**
     * People who still need a reading in [slot] on [day]. Only people who measured in the last
     * week count, so a profile nobody uses never triggers a reminder; with no recent readings at
     * all, the reminder always fires.
     */
    fun pending(
        slot: Slot, day: LocalDate, s: Settings, profiles: List<ProfileEntity>, recent: List<ReadingEntity>,
    ): List<ProfileEntity>? {
        val window = if (slot == Slot.MORNING) s.morningStart until s.morningEnd else s.eveningStart until s.eveningEnd
        val active = profiles.filter { p -> recent.any { it.profileId == p.id } }
        if (active.isEmpty()) return null // nothing to go on: remind anyway
        return active.filter { p ->
            recent.none { it.profileId == p.id && it.measuredAt.toLocalDate() == day && it.measuredAt.hour in window }
        }
    }

    fun text(slot: Slot, pending: List<ProfileEntity>?, total: Int): String = when {
        pending == null || total <= 1 || pending.size == total -> "Time for your ${slot.label} reading. Sync afterwards to keep your log complete."
        else -> "${pending.joinToString(" and ") { it.name }} hasn't measured this ${slot.label} yet."
    }
}

@Singleton
class Reminders @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val db: BpDatabase,
    @AppScope private val scope: CoroutineScope,
) {
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    /** Keeps alarms in step with the settings for the life of the process. */
    fun start() {
        scope.launch {
            settings.settings
                .map { listOf(it.remindMorning, it.remindMorningAt, it.remindEvening, it.remindEveningAt) }
                .distinctUntilChanged()
                .collect { reschedule() }
        }
    }

    suspend fun reschedule() {
        val s = settings.current()
        schedule(Slot.MORNING, s.remindMorning, s.remindMorningAt)
        schedule(Slot.EVENING, s.remindEvening, s.remindEveningAt)
    }

    private fun schedule(slot: Slot, on: Boolean, minutes: Int) {
        val pi = PendingIntent.getBroadcast(
            context, slot.id, Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_SLOT, slot.name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(pi)
        if (!on) return
        val at = ReminderRules.nextAt(LocalDateTime.now(), minutes).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // A 10-minute window needs no exact-alarm permission and is gentle on the battery.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pi)
    }

    suspend fun fire(slot: Slot) {
        val s = settings.current()
        val today = LocalDate.now()
        val profiles = db.profiles().all()
        val recent = db.readings().since(today.minusDays(7).atStartOfDay())
        val pending = ReminderRules.pending(slot, today, s, profiles, recent)
        if (pending == null || pending.isNotEmpty()) notify(slot, ReminderRules.text(slot, pending, profiles.count { p -> recent.any { it.profileId == p.id } }))
        reschedule()
    }

    private fun notify(slot: Slot, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Measurement reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(if (slot == Slot.MORNING) "Morning reading" else "Evening reading")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(slot.id, n) }
    }

    companion object {
        const val EXTRA_SLOT = "slot"
        const val CHANNEL = "reminders"
    }
}

@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var reminders: Reminders
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> reminders.reschedule()
                    else -> intent.getStringExtra(Reminders.EXTRA_SLOT)?.let { runCatching { Slot.valueOf(it) }.getOrNull() }?.let { reminders.fire(it) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
