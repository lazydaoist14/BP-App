package dev.bpsync.app.e2e

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.bpsync.app.ui.components.WheelPicker
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.ThemeMode
import dev.bpsync.app.ui.components.LocalToaster
import dev.bpsync.app.ui.components.ToastHost
import dev.bpsync.app.ui.components.Toaster
import dev.bpsync.app.ui.screens.AddReadingForm
import dev.bpsync.app.ui.screens.HistoryContent
import dev.bpsync.app.ui.screens.HistoryFilter
import dev.bpsync.app.ui.screens.HistoryUi
import dev.bpsync.app.ui.theme.BpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime

/** Drives the History screen and the toaster the way a person would: taps, swipes, wheels. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class InteractionTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val now = LocalDateTime.now().withSecond(0).withNano(0)
    private val dad = ProfileEntity(1, "Dad", 0, 1)

    private fun reading(id: Long, minutesAgo: Long, sys: Int, dia: Int, source: String) = ReadingEntity(
        id = id, deviceId = if (source == "ble") "AA" else "manual", userSlot = if (source == "ble") 1 else 0, profileId = 1,
        measuredAt = now.minusMinutes(minutesAgo), zoneId = "Asia/Kolkata", systolic = sys, diastolic = dia, pulse = 70,
        irregularHeartbeat = false, bodyMovement = false, raw = null, source = source, syncedAt = Instant.EPOCH,
    )

    private val manual = reading(1, 5, 141, 92, "manual")
    private val fromMonitor = reading(2, 30, 128, 82, "ble")
    private val ui = HistoryUi(
        listOf(now.toLocalDate() to listOf(manual, fromMonitor)), HistoryFilter.ALL, Settings(), 1, 2, latest = manual,
    )

    private val deleted = mutableListOf<ReadingEntity>()
    private val toggled = mutableListOf<ReadingEntity>()
    private val added = mutableListOf<List<Any?>>()

    private fun showHistory() = rule.setContent {
        BpTheme(ThemeMode.LIGHT) {
            HistoryContent(
                ui, PaddingValues(), {}, {}, { deleted += it }, { toggled += it },
                { t, s, d, p, n -> added += listOf(t, s, d, p, n) },
            )
        }
    }

    /**
     * Reported on a phone: the reading sheet's Save button wasn't visible. The content is taller
     * than the sheet, so it has to scroll. Shown in a box the height of an open sheet on a phone.
     */
    @Test fun readingSheetScrollsToSaveAndKeepsTheArmTag() {
        var tags by androidx.compose.runtime.mutableStateOf(emptySet<String>())
        var closed = 0
        rule.setContent {
            BpTheme(ThemeMode.LIGHT) {
                Box(Modifier.width(411.dp).height(640.dp)) {
                    dev.bpsync.app.ui.screens.ReadingDetails(
                        fromMonitor.copy(raw = ByteArray(16)), Settings(), "", {}, tags, { tags = it }, false, {}, { closed++ }, {},
                    )
                }
            }
        }
        rule.onNodeWithText("left arm").performClick()
        rule.onNodeWithText("Save").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(setOf("left arm"), tags)
        assertEquals(1, closed)
    }

    /** Reported on a phone with three-button navigation: the floating tab bar covered the + button. */
    @Test fun addButtonStaysClearOfTheTabBarWithThreeButtonNavigation() {
        lateinit var view: android.view.View
        // Edge to edge like the real app; otherwise the window absorbs the navigation bar itself.
        rule.runOnUiThread { androidx.core.view.WindowCompat.setDecorFitsSystemWindows(rule.activity.window, false) }
        rule.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            BpTheme(ThemeMode.LIGHT) {
                Box {
                    HistoryContent(ui, dev.bpsync.app.ui.tabBarSpace(), {}, {}, {}, {}, { _, _, _, _, _ -> })
                    dev.bpsync.app.ui.TabBar(dev.bpsync.app.ui.Tab.HISTORY, 0, {}, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).testTag("bar"))
                }
            }
        }
        fun barTop() = rule.onNodeWithTag("bar").fetchSemanticsNode().boundsInRoot.top
        val before = barTop()
        rule.runOnUiThread {
            val nav = (48 * view.resources.displayMetrics.density).toInt()
            val insets = androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.of(0, 0, 0, nav)).build()
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        rule.waitForIdle()
        assertTrue("the navigation bar must push the tab bar up", barTop() < before)
        // The tab bar's own 12 dp margin is inside its bounds.
        val add = rule.onNodeWithContentDescription("Add reading").fetchSemanticsNode().boundsInRoot
        assertTrue("+ ends at ${add.bottom}, tab bar starts at ${barTop()}", add.bottom <= barTop())
    }

    /** Small phone, large text: every tab must still be on screen. */
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun allTabsFitOnASmallPhoneWithLargeText() {
        rule.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) {
                BpTheme(ThemeMode.LIGHT) { dev.bpsync.app.ui.TabBar(dev.bpsync.app.ui.Tab.INSIGHTS, 0, {}) }
            }
        }
        listOf("Home", "History", "Insights", "Reports").forEach { t ->
            val b = rule.onNodeWithContentDescription(t, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertEquals("$t icon isn't squeezed", 22f * 2, b.boundsInRoot.width, 1f)
        }
    }

    /** The heartbeat line is the sync's progress bar, so screen readers must get the real value. */
    @Test fun heartbeatLineReportsSyncProgress() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            BpTheme(ThemeMode.LIGHT) {
                dev.bpsync.app.ui.components.SyncIsland(dev.bpsync.app.sync.SyncState.Working("Reading User 1", 0.42f), "", {}, {})
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(androidx.compose.ui.test.hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(0.42f, 0f..1f)), useUnmergedTree = true).assertExists()
    }

    /** Changing medication: remove the old medicine, add two, save as a change dated today. */
    @Test fun medicationEditorSavesAChange() {
        val today = java.time.LocalDate.of(2026, 12, 21)
        val old = dev.bpsync.app.data.MedicationChange(1, 1, today.minusDays(30), dev.bpsync.app.data.MedicationChange.encode(listOf(dev.bpsync.app.data.Medicine("Amlodipine", "5 mg"))))
        var saved: Pair<List<dev.bpsync.app.data.Medicine>, java.time.LocalDate>? = null
        rule.setContent {
            BpTheme(ThemeMode.LIGHT) {
                Box(Modifier.width(411.dp).height(891.dp)) {
                    dev.bpsync.app.ui.screens.MedicationEditor("Mom", dev.bpsync.app.data.MedicationHistory(listOf(old)), { m, d -> saved = m to d }, {}, today = today)
                }
            }
        }
        rule.onNodeWithText("Save change").assertIsNotEnabled()
        rule.onNodeWithText("Amlodipine").performTextReplacement("Telmisartan")
        rule.onAllNodesWithText("Dose")[0].performTextReplacement("40 mg")
        rule.onNodeWithText("Add medicine").performClick()
        rule.onAllNodesWithText("Medicine")[1].performTextInput("Chlorthalidone")
        // 1-0-0 → 1-0-1 for the first medicine: one tap on its Night slot.
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Night 0"))[0].performClick()
        rule.onNodeWithText("Save change").performScrollTo().performClick()
        assertEquals(
            listOf(dev.bpsync.app.data.Medicine("Telmisartan", "40 mg", "1-0-1"), dev.bpsync.app.data.Medicine("Chlorthalidone", "", "1-0-0")),
            saved!!.first,
        )
        assertEquals("Telmisartan 40 mg 1-0-1", saved!!.first[0].label)
        assertEquals(today, saved!!.second)
    }

    @Test fun swipeDeletesHandEnteredAndLeavesOutMonitorReadings() {
        showHistory()
        rule.onNodeWithText("141/92").performTouchInput { swipeLeft() }
        rule.waitUntil(3_000) { deleted.isNotEmpty() }
        assertEquals(manual.id, deleted.single().id)

        rule.onNodeWithText("128/82").performTouchInput { swipeLeft() }
        rule.waitUntil(3_000) { toggled.isNotEmpty() }
        assertEquals(fromMonitor.id, toggled.single().id)
        assertTrue("monitor reading must never be deleted by a swipe", deleted.none { it.id == fromMonitor.id })
    }

    @Test fun addSheetStartsAtLastReadingAndAdds() {
        showHistory()
        rule.onNodeWithContentDescription("Add reading").performClick()
        rule.onNodeWithText("Add a reading").assertIsDisplayed()
        // Pre-set to the last reading, so a typical entry is a few flicks away.
        // Touch input doesn't reach the sheet's window under Robolectric; invoke the button's
        // click action instead, which runs the same handler (validation, then onAdd).
        rule.onNodeWithText("Add 141/92").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(listOf(141, 92, 70, null), added.single().subList(1, 5))
    }

    // Robolectric doesn't deliver drags inside a bottom sheet's window (a plain LazyColumn there
    // doesn't scroll either), so the wheel's gesture is tested on its own.
    @Test fun wheelFlickChangesValueAndReportsIt() {
        var value = 0
        rule.setContent { BpTheme(ThemeMode.LIGHT) { WheelPicker(60..260, 141, { value = it }, Modifier.width(100.dp), label = "SYS") } }
        rule.waitForIdle()
        assertEquals(141, value)
        rule.onNodeWithContentDescription("SYS").performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("flick up raises the value: $value", value > 141)
        val up = value
        rule.onNodeWithContentDescription("SYS").performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertTrue("flick down lowers it: $value", value < up)
    }

    /** The real form, outside the sheet's window so touch input reaches it. */
    @Test fun wheelsInTheAddFormChangeWhatGetsAdded() {
        rule.setContent { BpTheme(ThemeMode.LIGHT) { AddReadingForm(manual, Settings(), null) { t, s, d, p, n -> added += listOf(t, s, d, p, n) } } }
        rule.onNodeWithText("Add 141/92").assertIsDisplayed()
        rule.onNodeWithContentDescription("SYS").performTouchInput { swipeUp() }
        rule.onNodeWithContentDescription("DIA").performTouchInput { swipeDown() }
        rule.waitForIdle()
        val label = rule.onAllNodesWithText("Add ", substring = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() } }
            .map { it.text }.first { Regex("Add \\d+/\\d+").matches(it) }
        val (sys, dia) = Regex("Add (\\d+)/(\\d+)").find(label)!!.destructured
        assertTrue("SYS up, DIA down: $label", sys.toInt() > 141 && dia.toInt() < 92)
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
        assertEquals(listOf(sys.toInt(), dia.toInt()), added.single().subList(1, 3))
    }

    @Test fun formRejectsDiastolicAboveSystolic() {
        val low = manual.copy(systolic = 90, diastolic = 88)
        rule.setContent { BpTheme(ThemeMode.LIGHT) { AddReadingForm(low, Settings(), null) { t, s, d, p, n -> added += listOf(t, s, d, p, n) } } }
        rule.onNodeWithContentDescription("DIA").performTouchInput { swipeUp() }
        rule.waitForIdle()
        val label = rule.onAllNodesWithText("Add ", substring = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() } }
            .map { it.text }.first { Regex("Add \\d+/\\d+").matches(it) }
        rule.onNodeWithText(label).performClick()
        rule.onNodeWithText("Diastolic should be lower than systolic").assertIsDisplayed()
        assertTrue(added.isEmpty())
    }

    @Test fun monthViewShowsCalendarAndDayReadings() {
        showHistory()
        rule.onNodeWithText("Month").performClick()
        rule.onNodeWithText("Measured on", substring = true).assertIsDisplayed()
        rule.onNodeWithText("141/92").assertIsDisplayed()
    }

    @Test fun toastUndoRunsTheAction() {
        val toaster = Toaster()
        var undone = false
        rule.setContent {
            BpTheme(ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalToaster provides toaster) {
                    Box(Modifier.fillMaxSize()) { ToastHost(toaster, Modifier.align(Alignment.BottomCenter)) }
                }
            }
        }
        toaster.show("Reading 141/92 deleted", action = "Undo") { undone = true }
        rule.onNodeWithText("Undo").performClick()
        assertTrue(undone)
        rule.waitUntil(2_000) { rule.onAllNodesWithText("Reading 141/92 deleted").fetchSemanticsNodes().isEmpty() }
    }
}
