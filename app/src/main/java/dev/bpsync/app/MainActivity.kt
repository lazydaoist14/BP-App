package dev.bpsync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.AppNav
import dev.bpsync.app.ui.theme.BpTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    settings: SettingsRepository,
    repo: ReadingRepository,
    sync: SyncManager,
) : ViewModel() {
    /** Null until DataStore has loaded, so the splash screen stays up instead of flashing onboarding. */
    val settings: StateFlow<Settings?> = settings.settings.map<Settings, Settings?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _unseen = MutableStateFlow(0)
    val unseen: StateFlow<Int> = _unseen.asStateFlow()

    init {
        viewModelScope.launch { repo.ensureDefaultProfiles() }
        viewModelScope.launch {
            sync.state.collect { if (it is SyncState.Done && it.added > 0) _unseen.value += it.added }
        }
    }

    fun historySeen() { _unseen.value = 0 }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    @javax.inject.Inject lateinit var toaster: dev.bpsync.app.ui.components.Toaster

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { vm.settings.value == null }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val s by vm.settings.collectAsStateWithLifecycle()
            val unseen by vm.unseen.collectAsStateWithLifecycle()
            val settings = s ?: return@setContent
            BpTheme(settings.themeMode, settings.dynamicColor) {
                // The clock, status icons and navigation bar follow the app's theme, not the phone's.
                val dark = dev.bpsync.app.ui.theme.Bp.colors.isDark
                androidx.compose.runtime.LaunchedEffect(dark) {
                    val clear = android.graphics.Color.TRANSPARENT
                    enableEdgeToEdge(
                        statusBarStyle = androidx.activity.SystemBarStyle.auto(clear, clear) { dark },
                        navigationBarStyle = androidx.activity.SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0xCC141414.toInt()) { dark },
                    )
                }
                androidx.compose.runtime.CompositionLocalProvider(dev.bpsync.app.ui.components.LocalToaster provides toaster) {
                    AppNav(onboarded = settings.onboarded, unseen = unseen, onHistorySeen = vm::historySeen, toaster = toaster)
                }
            }
        }
    }
}
