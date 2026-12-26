package dev.bpsync.app.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.bpsync.app.ui.components.ToastHost
import dev.bpsync.app.ui.components.Toaster
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.pressScale
import dev.bpsync.app.ui.screens.HistoryScreen
import dev.bpsync.app.ui.screens.HomeScreen
import dev.bpsync.app.ui.screens.InsightsScreen
import dev.bpsync.app.ui.screens.OnboardingScreen
import dev.bpsync.app.ui.screens.PairingScreen
import dev.bpsync.app.ui.screens.ReportsScreen
import dev.bpsync.app.ui.screens.SettingsScreen
import dev.bpsync.app.ui.theme.Bp
import kotlin.math.roundToInt

internal enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    HISTORY("history", "History", Icons.Rounded.FormatListBulleted),
    INSIGHTS("insights", "Insights", Icons.Rounded.Insights),
    REPORTS("reports", "Reports", Icons.Rounded.Description),
}

private val tabRoutes = Tab.entries.map { it.route }.toSet()

/**
 * Tabs never stack: every tab sits directly on Home, so Back from any tab goes to Home and Back
 * on Home leaves the app. (Popping to the graph's start destination doesn't work here: after
 * first-run onboarding that destination is no longer on the back stack.)
 */
fun androidx.navigation.NavController.navigateToTab(route: String, home: String = "home") {
    navigate(route) {
        popUpTo(home) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

// transitions.dev page transitions: tabs cross-fade with a 0.98 scale (250 ms, smooth-out);
// pushed screens slide side by side.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.enter(): EnterTransition {
    val from = initialState.destination.route; val to = targetState.destination.route
    return if (from in tabRoutes && to in tabRoutes) {
        fadeIn(tween(Motion.FAST, 40, Motion.SmoothOut)) + scaleIn(tween(Motion.FAST, easing = Motion.SmoothOut), initialScale = Motion.ScaleSmall)
    } else {
        slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { it / 6 } + fadeIn(tween(Motion.FAST, easing = Motion.SmoothOut))
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exit(): ExitTransition {
    val from = initialState.destination.route; val to = targetState.destination.route
    return if (from in tabRoutes && to in tabRoutes) {
        fadeOut(tween(Motion.QUICK, easing = Motion.SmoothOut)) + scaleOut(tween(Motion.FAST, easing = Motion.SmoothOut), targetScale = Motion.ScaleTiny)
    } else {
        slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { -it / 10 } + fadeOut(tween(Motion.FAST))
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popEnter(): EnterTransition =
    slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { -it / 10 } + fadeIn(tween(Motion.FAST, easing = Motion.SmoothOut))

private fun AnimatedContentTransitionScope<NavBackStackEntry>.popExit(): ExitTransition =
    slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { it / 6 } + fadeOut(tween(Motion.FAST))

@Composable
fun AppNav(onboarded: Boolean, unseen: Int, onHistorySeen: () -> Unit, toaster: Toaster) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route in tabRoutes
    // Fixed for the lifetime of this NavHost; changing it later would rebuild the graph.
    val start = remember { if (onboarded) Tab.HOME.route else "onboarding" }

    fun goTab(t: Tab) {
        if (t == Tab.HISTORY) onHistorySeen()
        nav.navigateToTab(t.route)
    }

    // Sideways, the phone's navigation bar or camera cutout sits at the edge: keep clear of both.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        val barSpace = tabBarSpace()
        NavHost(
            nav,
            startDestination = start,
            // On tablets and in landscape, a readable column instead of cards stretched edge to edge.
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize(),
            enterTransition = { enter() }, exitTransition = { exit() },
            popEnterTransition = { if (initialState.destination.route in tabRoutes && targetState.destination.route in tabRoutes) enter() else popEnter() },
            popExitTransition = { if (initialState.destination.route in tabRoutes && targetState.destination.route in tabRoutes) exit() else popExit() },
        ) {
            composable("onboarding") {
                OnboardingScreen(
                    onPair = { nav.navigate("pairing") { popUpTo("onboarding") { inclusive = true } } },
                    onDemo = { nav.navigate(Tab.HOME.route) { popUpTo("onboarding") { inclusive = true } } },
                )
            }
            composable(Tab.HOME.route) {
                HomeScreen(barSpace, onOpenSettings = { nav.navigate("settings") }, onOpenInsights = { goTab(Tab.INSIGHTS) }, onPair = { nav.navigate("pairing") })
            }
            composable(Tab.HISTORY.route) { HistoryScreen(barSpace) }
            composable(Tab.INSIGHTS.route) { InsightsScreen(barSpace, onReport = { goTab(Tab.REPORTS) }) }
            composable(Tab.REPORTS.route) { ReportsScreen(barSpace) }
            composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, onPair = { nav.navigate("pairing") }) }
            composable("pairing") {
                PairingScreen(
                    onBack = { if (!nav.popBackStack()) nav.navigate(Tab.HOME.route) },
                    onDone = {
                        nav.navigate(Tab.HOME.route) { popUpTo(nav.graph.id) { inclusive = true } }
                    },
                )
            }
        }

        // Opaque strip behind the status bar, so scrolled content doesn't run under the clock and icons.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f)))

        AnimatedVisibility(
            showBar,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { it } + fadeIn(),
            exit = slideOutVertically(tween(Motion.FAST, easing = Motion.SmoothOut)) { it } + fadeOut(),
        ) {
            TabBar(Tab.entries.firstOrNull { it.route == route } ?: Tab.HOME, unseen, ::goTab)
        }

        val toastLift by androidx.compose.animation.core.animateDpAsState(when { route == Tab.HISTORY.route -> 164.dp; showBar -> 88.dp; else -> 16.dp }, Motion.smooth(Motion.MEDIUM), label = "toastLift")
        ToastHost(toaster, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = toastLift))
    }
}

/**
 * Space the floating tab bar takes at the bottom of a tab, the phone's own navigation bar included:
 * three-button navigation is much taller than gestures, and the tab bar sits above it.
 */
@Composable
internal fun tabBarSpace(): PaddingValues =
    PaddingValues(bottom = 88.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

/**
 * Floating glass tab bar. The active pill slides between tabs (transitions.dev tabs sliding,
 * 250 ms smooth-out) and the label expands inside it; icons pop on press (beUI 0.92).
 * The History badge springs in when a sync brings new readings.
 */
@Composable
internal fun TabBar(current: Tab, unseen: Int, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val c = Bp.colors
    val bounds = remember { mutableStateMapOf<Tab, Pair<Float, Float>>() }
    val target = bounds[current]
    val x by animateFloatAsState(target?.first ?: 0f, Motion.smooth(Motion.FAST), label = "tabX")
    val w by animateFloatAsState(target?.second ?: 0f, Motion.smooth(Motion.FAST), label = "tabW")
    val density = LocalDensity.current
    val shape = RoundedCornerShape(32.dp)
    // All four tabs must fit: tighten the padding when space is short, then drop the label.
    val width = LocalConfiguration.current.screenWidthDp
    val label = 64 * density.fontScale
    val tight = width < 286 + label
    val showLabel = width >= 238 + label

    Box(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .shadow(24.dp, shape, ambientColor = c.island.copy(alpha = 0.3f), spotColor = c.island.copy(alpha = 0.3f))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.96f))
            .border(1.dp, c.border, shape)
            .padding(6.dp),
    ) {
        if (target != null) {
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .width(with(density) { w.toDp() })
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Tab.entries.forEach { t ->
                val active = t == current
                val interaction = remember { MutableInteractionSource() }
                val tint by animateColorAsState(if (active) MaterialTheme.colorScheme.onPrimary else c.muted, Motion.smooth(Motion.FAST), label = "tint")
                Row(
                    Modifier
                        .onGloballyPositioned { bounds[t] = it.positionInParent().x to it.size.width.toFloat() }
                        .pressScale(interaction, Motion.PressSmall)
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable(interaction, null) { onSelect(t) }
                        .padding(horizontal = if (tight) (if (active) 12.dp else 10.dp) else if (active) 18.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Icon(t.icon, t.label, tint = tint, modifier = Modifier.size(22.dp))
                        if (t == Tab.HISTORY) {
                            val show = unseen > 0 && !active
                            val s by animateFloatAsState(if (show) 1f else 0f, Motion.bounceSpring(0.4f, 0.45f), label = "badge")
                            Box(
                                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp).size(9.dp)
                                    .graphicsLayer { scaleX = s; scaleY = s; alpha = s.coerceIn(0f, 1f) }
                                    .clip(RoundedCornerShape(50)).background(c.sys),
                            )
                        }
                    }
                    AnimatedVisibility(
                        active && showLabel,
                        enter = fadeIn(tween(Motion.FAST, 60, Motion.SmoothOut)) + androidx.compose.animation.expandHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)),
                        exit = fadeOut(tween(Motion.MICRO)) + androidx.compose.animation.shrinkHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)),
                    ) {
                        Text(t.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge, color = tint, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

