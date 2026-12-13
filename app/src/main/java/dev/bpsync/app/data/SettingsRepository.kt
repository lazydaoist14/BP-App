package dev.bpsync.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.bpsync.app.stats.Guideline
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class Settings(
    val onboarded: Boolean = false,
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val activeProfileId: Long = 0,
    val clockSync: Boolean = true,
    val resetCounter: Boolean = true,
    val guideline: Guideline = Guideline.ACC_AHA_2017,
    /** Hours of day, start inclusive, end exclusive. */
    val morningStart: Int = 4,
    val morningEnd: Int = 12,
    val eveningStart: Int = 17,
    val eveningEnd: Int = 24,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val demoMode: Boolean = false,
    val lastSyncAt: Long = 0,
    val haptics: Boolean = true,
    /** Measurement reminders, as minutes after midnight. */
    val remindMorning: Boolean = false,
    val remindMorningAt: Int = 7 * 60 + 30,
    val remindEvening: Boolean = false,
    val remindEveningAt: Int = 21 * 60,
    /** Sync in the background whenever Android sees the monitor advertising (Android 12+). */
    val autoSync: Boolean = false,
    /** Last time Android reported the monitor nearby (epoch ms), for the "last seen" line. */
    val monitorSeenAt: Long = 0,
) {
    val paired: Boolean get() = deviceAddress != null
}

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private object K {
        val onboarded = booleanPreferencesKey("onboarded")
        val deviceAddress = stringPreferencesKey("device_address")
        val deviceName = stringPreferencesKey("device_name")
        val activeProfile = longPreferencesKey("active_profile")
        val clockSync = booleanPreferencesKey("clock_sync")
        val resetCounter = booleanPreferencesKey("reset_counter")
        val guideline = stringPreferencesKey("guideline")
        val morningStart = intPreferencesKey("morning_start")
        val morningEnd = intPreferencesKey("morning_end")
        val eveningStart = intPreferencesKey("evening_start")
        val eveningEnd = intPreferencesKey("evening_end")
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val demo = booleanPreferencesKey("demo")
        val lastSync = longPreferencesKey("last_sync")
        val haptics = booleanPreferencesKey("haptics")
        val remindMorning = booleanPreferencesKey("remind_morning")
        val remindMorningAt = intPreferencesKey("remind_morning_at")
        val remindEvening = booleanPreferencesKey("remind_evening")
        val remindEveningAt = intPreferencesKey("remind_evening_at")
        val autoSync = booleanPreferencesKey("auto_sync")
        val monitorSeenAt = longPreferencesKey("monitor_seen_at")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { settingsFrom(it) }

    suspend fun current(): Settings = settings.first()

    suspend fun update(transform: (Settings) -> Settings) {
        context.dataStore.edit { p ->
            val old = settingsFrom(p)
            val s = transform(old)
            p[K.onboarded] = s.onboarded
            if (s.deviceAddress != null) p[K.deviceAddress] = s.deviceAddress else p.remove(K.deviceAddress)
            if (s.deviceName != null) p[K.deviceName] = s.deviceName else p.remove(K.deviceName)
            p[K.activeProfile] = s.activeProfileId
            p[K.clockSync] = s.clockSync
            p[K.resetCounter] = s.resetCounter
            p[K.guideline] = s.guideline.name
            p[K.morningStart] = s.morningStart
            p[K.morningEnd] = s.morningEnd
            p[K.eveningStart] = s.eveningStart
            p[K.eveningEnd] = s.eveningEnd
            p[K.theme] = s.themeMode.name
            p[K.dynamic] = s.dynamicColor
            p[K.demo] = s.demoMode
            p[K.lastSync] = s.lastSyncAt
            p[K.haptics] = s.haptics
            p[K.remindMorning] = s.remindMorning
            p[K.remindMorningAt] = s.remindMorningAt
            p[K.remindEvening] = s.remindEvening
            p[K.remindEveningAt] = s.remindEveningAt
            p[K.autoSync] = s.autoSync
            p[K.monitorSeenAt] = s.monitorSeenAt
        }
    }

    private fun settingsFrom(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            onboarded = p[K.onboarded] ?: d.onboarded,
            deviceAddress = p[K.deviceAddress],
            deviceName = p[K.deviceName],
            activeProfileId = p[K.activeProfile] ?: d.activeProfileId,
            clockSync = p[K.clockSync] ?: d.clockSync,
            resetCounter = p[K.resetCounter] ?: d.resetCounter,
            guideline = p[K.guideline]?.let { runCatching { Guideline.valueOf(it) }.getOrNull() } ?: d.guideline,
            morningStart = p[K.morningStart] ?: d.morningStart,
            morningEnd = p[K.morningEnd] ?: d.morningEnd,
            eveningStart = p[K.eveningStart] ?: d.eveningStart,
            eveningEnd = p[K.eveningEnd] ?: d.eveningEnd,
            themeMode = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = p[K.dynamic] ?: d.dynamicColor,
            demoMode = p[K.demo] ?: d.demoMode,
            lastSyncAt = p[K.lastSync] ?: d.lastSyncAt,
            haptics = p[K.haptics] ?: d.haptics,
            remindMorning = p[K.remindMorning] ?: d.remindMorning,
            remindMorningAt = p[K.remindMorningAt] ?: d.remindMorningAt,
            remindEvening = p[K.remindEvening] ?: d.remindEvening,
            remindEveningAt = p[K.remindEveningAt] ?: d.remindEveningAt,
            autoSync = p[K.autoSync] ?: d.autoSync,
            monitorSeenAt = p[K.monitorSeenAt] ?: d.monitorSeenAt,
        )
    }
}
