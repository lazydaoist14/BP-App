package dev.bpsync.app.sync

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.bluetooth.le.ScanFilter
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bpsync.app.MainActivity
import dev.bpsync.app.R
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Background auto-sync.
 *
 * The phone is linked to the monitor with [CompanionDeviceManager]. Android then watches for the
 * monitor's advertisement on its own (no app process needed) and binds [MonitorPresenceService]
 * when it appears. That starts [AutoSyncService], a short foreground service that runs the normal
 * sync and posts the result.
 *
 * The monitor advertises only in transfer mode (PROTOCOL.md §1: short press of its Bluetooth
 * button). Whether it also advertises by itself after a measurement is not known for this model;
 * the "last seen" time recorded here is how the user finds out.
 */
object AutoSyncRules {
    /** A wake-up this soon after a sync is the same advertising burst: ignore it. */
    const val COOLDOWN_MS = 3 * 60_000L

    /** Hard limit for one background sync (a 200-slot read takes well under a minute). */
    const val TIMEOUT_MS = 150_000L

    fun shouldSync(s: Settings, nowMs: Long, busy: Boolean): Boolean =
        s.autoSync && s.paired && !s.demoMode && !busy && nowMs - s.lastSyncAt >= COOLDOWN_MS

    /** Title and text for the notification after a background sync, or null to stay quiet. */
    fun summary(state: SyncState?): Pair<String, String>? = when (state) {
        is SyncState.Done -> when {
            state.added == 0 -> "Monitor synced" to "Up to date. No new readings."
            else -> {
                val n = if (state.added == 1) "1 new reading" else "${state.added} new readings"
                val latest = if (state.newestSys != null && state.newestDia != null) " · latest ${state.newestSys}/${state.newestDia}" else ""
                "Monitor synced" to "$n$latest"
            }
        }
        // The monitor came and went before we found it: nothing the user needs to act on.
        is SyncState.Failed -> if (state.title == "Monitor not found") null else "Background sync failed" to "${state.title}. ${state.hint}"
        null -> "Background sync stopped" to "The monitor took too long. Open the app and sync again."
        else -> null
    }
}

/** Links the paired monitor with Android's companion-device service (Android 12+). */
@Singleton
class CompanionLink @Inject constructor(@ApplicationContext private val context: Context) {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private val cdm: CompanionDeviceManager? get() = context.getSystemService(CompanionDeviceManager::class.java)

    @Suppress("DEPRECATION")
    fun isLinked(address: String): Boolean = runCatching {
        val all = if (Build.VERSION.SDK_INT >= 33) cdm?.myAssociations?.mapNotNull { it.deviceMacAddress?.toString() }
        else cdm?.associations
        all.orEmpty().any { it.equals(address, ignoreCase = true) }
    }.getOrDefault(false)

    /**
     * Asks Android to find the monitor and show its consent dialog. [onDialog] gets the dialog to
     * launch; the activity result says whether the user allowed it. The monitor must be
     * advertising (Bluetooth button pressed) for Android to find it.
     */
    fun request(address: String, onDialog: (IntentSender) -> Unit, onError: (String) -> Unit) {
        val m = cdm ?: return onError("Companion devices aren't available on this phone")
        val filter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setDeviceAddress(address.uppercase()).build())
            .build()
        val req = AssociationRequest.Builder().addDeviceFilter(filter).setSingleDevice(true).build()
        try {
            m.associate(req, object : CompanionDeviceManager.Callback() {
                @Deprecated("Replaced by onAssociationPending on Android 13; that one calls this by default.")
                override fun onDeviceFound(chooserLauncher: IntentSender) = onDialog(chooserLauncher)
                override fun onFailure(error: CharSequence?) = onError(error?.toString() ?: "Android couldn't find the monitor")
            }, null)
        } catch (e: Exception) {
            onError(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Starts presence watching. Returns false if Android refused (not linked). */
    @SuppressLint("MissingPermission")
    fun observe(address: String): Boolean {
        if (!supported) return false
        return runCatching { cdm?.startObservingDevicePresence(address.uppercase()); true }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun unlink(address: String) {
        if (!supported) return
        runCatching { cdm?.stopObservingDevicePresence(address.uppercase()) }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                cdm?.myAssociations?.filter { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
                    ?.forEach { cdm?.disassociate(it.id) }
            } else {
                cdm?.disassociate(address.uppercase())
            }
        }
    }
}

/**
 * Bound by Android while the linked monitor is advertising. Kept free of Hilt: all it does is hand
 * over to [AutoSyncService], which may outlive this binding (the monitor stops advertising as soon
 * as we connect).
 */
@RequiresApi(Build.VERSION_CODES.S)
class MonitorPresenceService : CompanionDeviceService() {
    @Deprecated("Android 12 entry point; Android 13+ calls the AssociationInfo overload.")
    override fun onDeviceAppeared(address: String) = AutoSyncService.start(this)

    @RequiresApi(33)
    override fun onDeviceAppeared(associationInfo: android.companion.AssociationInfo) = AutoSyncService.start(this)
}

@AndroidEntryPoint
class AutoSyncService : Service() {
    @Inject lateinit var sync: SyncManager
    @Inject lateinit var settings: SettingsRepository
    @Inject @AppScope lateinit var scope: CoroutineScope

    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        val working = NotificationCompat.Builder(this, CHANNEL_WORKING)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle("Syncing with your monitor")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        try {
            ServiceCompat.startForeground(this, ID_WORKING, working, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            // Android refused a foreground service (permissions missing): nothing we can do now.
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY
        job = scope.launch {
            try {
                val now = System.currentTimeMillis()
                settings.update { it.copy(monitorSeenAt = now) }
                if (AutoSyncRules.shouldSync(settings.current(), now, sync.state.value.busy)) {
                    val end = withTimeoutOrNull(AutoSyncRules.TIMEOUT_MS) { sync.syncAndWait() }
                    if (end == null) sync.cancel() // cancellation closes the transport (End + close)
                    AutoSyncRules.summary(end)?.let { (title, text) -> notifyResult(this@AutoSyncService, title, text) }
                }
            } finally {
                ServiceCompat.stopForeground(this@AutoSyncService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_WORKING = "sync_working"
        const val CHANNEL_RESULT = "sync_result"
        private const val ID_WORKING = 41
        private const val ID_RESULT = 42

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, AutoSyncService::class.java)) }
        }

        fun channels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_WORKING, "Background sync in progress", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_RESULT, "Background sync results", NotificationManager.IMPORTANCE_DEFAULT))
        }

        fun notifyResult(context: Context, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            channels(context)
            val open = PendingIntent.getActivity(
                context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_stat_sync)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(ID_RESULT, n) }
        }
    }
}
