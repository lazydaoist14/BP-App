package dev.bpsync.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.di.AppScope
import dev.bpsync.app.reminders.Reminders
import dev.bpsync.app.sync.CompanionLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class BpSyncApp : Application() {
    @Inject lateinit var reminders: Reminders
    @Inject lateinit var link: CompanionLink
    @Inject lateinit var settings: SettingsRepository
    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        reminders.start()
        // Re-register presence watching (idempotent). Moves earlier installs onto the
        // Android 16 API after an update.
        scope.launch {
            val s = settings.current()
            val address = s.deviceAddress
            if (s.autoSync && !s.demoMode && address != null) link.observe(address)
        }
    }
}
