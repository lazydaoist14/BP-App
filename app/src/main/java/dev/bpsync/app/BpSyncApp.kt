package dev.bpsync.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.bpsync.app.reminders.Reminders
import javax.inject.Inject

@HiltAndroidApp
class BpSyncApp : Application() {
    @Inject lateinit var reminders: Reminders

    override fun onCreate() {
        super.onCreate()
        reminders.start()
    }
}
