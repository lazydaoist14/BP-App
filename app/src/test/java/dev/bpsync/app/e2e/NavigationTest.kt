package dev.bpsync.app.e2e

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.testing.TestNavHostController
import dev.bpsync.app.ui.navigateToTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Back from any tab goes to Home; Back on Home leaves the app — including after first-run onboarding. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NavigationTest {
    @get:Rule val rule = createComposeRule()

    private fun host(start: String): TestNavHostController {
        lateinit var nav: TestNavHostController
        rule.setContent {
            nav = TestNavHostController(LocalContext.current).apply { navigatorProvider.addNavigator(ComposeNavigator()) }
            NavHost(nav, startDestination = start) {
                listOf("onboarding", "home", "history", "insights", "reports", "settings").forEach { r -> composable(r) { Text(r) } }
            }
        }
        rule.waitForIdle()
        return nav
    }

    private fun TestNavHostController.route() = currentBackStackEntry?.destination?.route

    @Test fun afterOnboardingTabsDontStack() {
        val nav = host("onboarding")
        rule.runOnUiThread {
            // What onboarding does when it finishes.
            nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
            listOf("history", "insights", "reports", "history", "insights").forEach { nav.navigateToTab(it) }
        }
        rule.runOnUiThread {
            assertEquals("insights", nav.route())
            nav.popBackStack()
            assertEquals("Back from a tab goes to Home", "home", nav.route())
            assertFalse("Back on Home leaves the app", nav.popBackStack())
        }
    }

    @Test fun homeTabReturnsHomeAndPushedScreensPopNormally() {
        val nav = host("home")
        rule.runOnUiThread {
            nav.navigateToTab("reports")
            nav.navigate("settings")
        }
        rule.runOnUiThread {
            nav.popBackStack()
            assertEquals("Back from Settings returns to the tab it came from", "reports", nav.route())
            nav.navigateToTab("home")
            assertEquals("home", nav.route())
            assertEquals(listOf("home"), nav.currentBackStack.value.mapNotNull { it.destination.route })
        }
    }

    /**
     * The phone's Back gesture, end to end: a real NavHost in a real activity, Back sent through
     * the activity's back dispatcher, checked by what is on screen and whether the app closes.
     */
    @Test fun systemBackGoesHomeThenClosesTheApp() {
        val ui = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
        ui.apply(object : org.junit.runners.model.Statement() {
            override fun evaluate() {
                lateinit var nav: androidx.navigation.NavHostController
                ui.setContent {
                    nav = androidx.navigation.compose.rememberNavController()
                    NavHost(nav, startDestination = "onboarding") {
                        listOf("onboarding", "home", "history", "insights", "reports", "settings").forEach { r -> composable(r) { Text("screen:$r") } }
                    }
                }
                ui.runOnUiThread {
                    nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                }
                ui.waitForIdle()
                listOf("history", "insights", "reports", "history", "insights", "reports").forEach { r ->
                    ui.runOnUiThread { nav.navigateToTab(r) }
                    ui.waitForIdle()
                }
                ui.onNodeWithText("screen:reports").assertExists()
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.waitForIdle()
                ui.onNodeWithText("screen:home").assertExists()
                assertFalse(ui.activity.isFinishing)
                ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
                ui.waitForIdle()
                org.junit.Assert.assertTrue("second Back closes the app", ui.activity.isFinishing)
            }
        }, org.junit.runner.Description.EMPTY).evaluate()
    }

    /** The previous logic, kept to show the reported bug: tabs piled up after onboarding. */
    @Test fun previousLogicStackedTabs() {
        val nav = host("onboarding")
        rule.runOnUiThread {
            nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
            listOf("history", "insights", "reports").forEach { r ->
                nav.navigate(r) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
        rule.runOnUiThread {
            assertEquals(listOf("home", "history", "insights", "reports"), nav.currentBackStack.value.mapNotNull { it.destination.route })
        }
    }
}
