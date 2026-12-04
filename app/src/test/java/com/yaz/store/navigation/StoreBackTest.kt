package com.yaz.store.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Point 21, predictive back on: the NavHost's own handler takes back while the app's page is open (NavHost's
 * rememberNavHostEventHandler, enabled while its back stack holds more than one entry) and pops to Home; on Home no handler of the
 * app is enabled, so the system takes the gesture (home, with its predictive animation). The real StoreApp in MainActivity's frame
 * (StoreFrame).
 * https://github.com/androidx/androidx/blob/androidx-main/navigation/navigation-compose/src/commonMain/kotlin/androidx/navigation/compose/NavHost.kt#NavHost
 * not ported: NavHost's transitions and seeking (the app's own NavHost runs them; this test reads where back leads)
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class StoreBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun start() {
        StoreFrame.start(compose.activity.application, StoreFrame.entries(4))
        compose.setContent { StoreFrame.AppSurface { StoreApp() } }
        compose.mainClock.autoAdvance = false
        waitUntil("the list") { onScreen(hasText("App 01")) }
    }

    @After
    fun stop() = StoreFrame.stop()

    @Test
    fun `back from the app's page returns to Home`() {
        compose.onNode(hasText("App 02") and hasClickAction()).performClick()
        settle(1_500)
        assertFalse("the dock left with Home", onScreen(dockTab))
        assertTrue("the NavHost takes back on the page", hasEnabledBack())

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
        assertTrue("Home is back with its dock", onScreen(dockTab))
        compose.onNode(hasText("App 02") and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun `on Home no back handler is enabled, the system takes the gesture`() {
        assertFalse(hasEnabledBack())
        // Also after a round trip to the page and back.
        compose.onNode(hasText("App 03") and hasClickAction()).performClick()
        settle(1_500)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
        assertFalse(hasEnabledBack())
    }

    @Test
    fun `back on Settings brings Apps back first, then nothing is held`() {
        compose.onNode(dockTab and hasSettings, useUnmergedTree = true).performClick()
        settle(1_500)
        compose.onNode(hasText("App 01") and hasClickAction()).assertIsNotDisplayed()
        assertTrue("Settings' handler brings Apps back", hasEnabledBack())
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
        compose.onNode(hasText("App 01") and hasClickAction()).assertIsDisplayed()
        assertFalse(hasEnabledBack())
    }

    private val dockTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val hasSettings = hasAnyDescendant(hasContentDescription("Settings"))

    private fun hasEnabledBack(): Boolean {
        var enabled = false
        compose.runOnUiThread { enabled = compose.activity.onBackPressedDispatcher.hasEnabledCallbacks() }
        return enabled
    }

    private fun onScreen(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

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

    // A wait on the catalogue read on IO threads in real time, capped.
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
        const val STEP_MILLIS = 50L
        const val READ_TIMEOUT = 30_000L
    }
}
