package com.yaz.store.feature.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.store.navigation.StoreApp
import com.yaz.store.navigation.StoreFrame
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Home's list keeps its place, as Frontr's KeptPlaceTest proves it for its feed: the real StoreApp (StoreFrame) on a list long enough
 * to scroll, scrolled to a row and part of it, then the place read again after a return from the app's page (the NavHost keeps Home's
 * saved state while the page is on top), from Settings (the dock's pager keeps both places alive) and after a recreation
 * (StateRestorationTester: Home's rememberLazyListState comes back from its saver). The place is read as Frontr reads it: the same
 * row first, at the same offset (here the first row's top in the window).
 *
 * Ports:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/ui/component/KeptPlaceTest.kt#KeptPlaceTest
 * https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/StateRestorationTester.kt#StateRestorationTester
 * not ported: places, show, Home, switchTo, headerHalfOut and assertBackOnAll's folder switch, rememberKeptPlace, MarkSeenPassed,
 * unreadAbove, feedItemKey and FeedPlaces (Frontr's feeds, folders and read marks: Store has one list and no kept place on disk, its
 * place is the list's own saved state); the tests of a post inserted above, of passed posts left unread, of a folder switch and of
 * keepPlace off (no such thing in Store)
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class KeptPlaceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun start() = StoreFrame.start(compose.activity.application, StoreFrame.entries(30))

    @After
    fun stop() = StoreFrame.stop()

    private fun show() {
        compose.setContent { StoreFrame.AppSurface { StoreApp() } }
        ready()
    }

    private fun ready() {
        compose.mainClock.autoAdvance = false
        waitUntil("the list") { compose.onAllNodes(row("App 01")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `back from the app's page, Home mid list, stays still`() {
        show()
        val place = scrollTo(14, 37f)
        // A row well inside the window, clear of the title floating at the top.
        val below = "App " + (place.first.removePrefix("App ").toInt() + 3).toString().padStart(2, '0')
        compose.onNode(row(below)).performClick()
        settle(1_500)
        assertTrue("the page is open", compose.onAllNodes(dockTab, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
        assertEquals(place, firstRow())
    }

    @Test
    fun `back from Settings, Home mid list, stays still`() {
        show()
        val place = scrollTo(14, 37f)
        tab("Settings")
        tab("Apps")
        assertEquals(place, firstRow())
    }

    @Test
    fun `Home at its top stays at its top after the app's page`() {
        show()
        val place = firstRow()
        compose.onNode(row("App 02")).performClick()
        settle(1_500)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
        assertEquals(place, firstRow())
    }

    // StateRestorationTester: Home leaves composition and comes back from the saver, as Frontr's assertKeptAcrossRoute.
    @Test
    fun `a recreation, Home mid list, stays still`() {
        val tester = StateRestorationTester(compose)
        tester.setContent { StoreFrame.AppSurface { StoreApp() } }
        ready()
        val place = scrollTo(14, 37f)
        tester.emulateSavedInstanceStateRestore()
        settle(1_500)
        assertEquals(place, firstRow())
    }

    private val dockTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun row(label: String) = hasText(label) and hasClickAction()

    // Home's list: the one that scrolls up and down by index and holds the rows (the pager scrolls sideways; Home's sections are
    // its items, so the place is moved in pixels).
    private val homeList = hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
        hasAnyDescendant(hasText("App 01"))

    // The list moved down [rows] rows' worth of pixels plus [by], the clock stepped until it rests; the place it holds.
    private fun scrollTo(rows: Int, by: Float): Pair<String, Float> {
        val rowHeight = compose.onNode(row("App 02")).fetchSemanticsNode().boundsInWindow.height
        compose.onNode(homeList).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, rows * rowHeight + by) }
        settle(500)
        val place = firstRow()
        assertTrue("the list has moved", place.first != "App 01")
        return place
    }

    // The first row shown under the top of the window: its name and its top in the window.
    private fun firstRow(): Pair<String, Float> {
        val rows = compose.onAllNodes(hasClickAction() and SemanticsMatcher("an app's row") { node ->
            node.config.getOrElseNullable(SemanticsProperties.Text) { null }.orEmpty().any { NAME.matches(it.text) }
        }).fetchSemanticsNodes()
        val width = compose.activity.window.decorView.width
        val shown = rows.filter { it.boundsInWindow.bottom > 0f && it.boundsInWindow.left >= 0f && it.boundsInWindow.right <= width }
        val first = shown.minBy { it.boundsInWindow.top }
        val name = first.config[SemanticsProperties.Text].map(AnnotatedString::text).first { NAME.matches(it) }
        return name to first.boundsInWindow.top
    }

    // A dock place by a touch on it, as ListingScreenshotTest's tab.
    private fun tab(label: String) {
        compose.onNode(dockTab and hasAnyDescendant(hasContentDescription(label)), useUnmergedTree = true).performClick()
        settle(1_500)
    }

    // ListingScreenshotTest's settle: the Compose clock and the main looper stepped together.
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#delay
    private fun settle(durationMillis: Long) {
        var remainingMillis = durationMillis
        while (remainingMillis > 0) {
            val stepMillis = minOf(STEP_MILLIS, remainingMillis)
            compose.mainClock.advanceTimeBy(stepMillis)
            ShadowLooper.idleMainLooper(stepMillis, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            remainingMillis -= stepMillis
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < until) { "Timed out waiting for $what" }
            settle(STEP_MILLIS)
            Thread.sleep(STEP_MILLIS)
        }
        settle(500)
    }

    private companion object {
        val NAME = Regex("App \\d\\d")
        const val STEP_MILLIS = 50L
        const val READ_TIMEOUT = 30_000L
    }
}
