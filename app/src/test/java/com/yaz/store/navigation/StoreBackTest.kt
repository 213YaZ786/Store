package com.yaz.store.navigation

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yaz.store.data.install.ConfirmNotices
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
 * Back while a page is over Home, the app's or Settings (PlainBack and the NavHost's own handler, enabled while its back stack holds
 * more than one entry), pops to Home; on Home no handler of the app is enabled, so the system takes the gesture. What asks for Home or
 * an app's page while Settings is open leaves no Settings behind. The real StoreApp in MainActivity's frame (StoreFrame).
 * https://github.com/androidx/androidx/blob/androidx-main/navigation/navigation-compose/src/commonMain/kotlin/androidx/navigation/compose/NavHost.kt#NavHost
 * not ported: NavHost's transitions and seeking (the app's own NavHost runs them; this test reads where back leads)
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class StoreBackTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // The package MainActivity hands to StoreApp when Android asks for its details.
    private var showApp by mutableStateOf<String?>(null)

    @Before
    fun start() {
        StoreFrame.start(compose.activity.application, StoreFrame.entries(4))
        compose.setContent { StoreFrame.AppSurface { StoreApp(showApp, onShown = { showApp = null }) } }
        compose.mainClock.autoAdvance = false
        waitUntil("the list") { onScreen(hasText("App 01")) }
    }

    @After
    fun stop() = StoreFrame.stop()

    @Test
    fun `back from the app's page returns to Home`() {
        compose.onNode(hasText("App 02") and hasClickAction()).performClick()
        settle(1_500)
        assertFalse("the Settings button left with Home", onScreen(settingsButton))
        assertTrue("the NavHost takes back on the page", hasEnabledBack())

        back()
        assertTrue("Home is back with its Settings button", onScreen(settingsButton))
        compose.onNode(hasText("App 02") and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun `on Home no back handler is enabled, the system takes the gesture`() {
        assertFalse(hasEnabledBack())
        // Also after a round trip to the page and back.
        compose.onNode(hasText("App 03") and hasClickAction()).performClick()
        settle(1_500)
        back()
        assertFalse(hasEnabledBack())
    }

    // Settings as Frontr's test opens a post's page and leaves it: what is on screen, who holds back, then back.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/navigation/FrontrBackTest.kt#FrontrBackTest
    @Test
    fun `back on Settings brings Home back first, then nothing is held`() {
        openSettings()
        assertTrue("the NavHost takes back on Settings", hasEnabledBack())
        back()
        assertHome()
    }

    // Two touches before the page has come over Home: one Settings page, so one back leaves it.
    @Test
    fun `the Settings button touched twice opens one page`() {
        compose.onNode(settingsButton).performClick()
        compose.onNode(settingsButton).performClick()
        settle(1_500)
        assertFalse(onScreen(hasText("App 01")))
        back()
        assertHome()
    }

    // The guide from Settings opens over Home: closed, it leaves Home, not Settings.
    @Test
    fun `the guide from Settings goes back to Home`() {
        openSettings()
        compose.onNode(hasText("About") and hasClickAction()).performClick()
        settle(1_500)
        compose.onNode(hasText("Guide") and hasClickAction()).performClick()
        settle(1_500)
        assertTrue("the guide is open", onScreen(hasContentDescription("Done")))
        back()
        assertFalse("the guide is closed", onScreen(hasContentDescription("Done")))
        assertHome()
    }

    // A failure notice's tap, the activity's new intent (InstallNotices' EXTRA_HOME), over Settings.
    @Test
    fun `a notice's tap over Settings brings Home`() {
        openSettings()
        val tap = Intent().putExtra(ConfirmNotices.EXTRA_HOME, true)
        compose.runOnUiThread { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, tap) }
        settle(1_500)
        assertHome()
    }

    // Android's "App details" over Settings: the app's page, and back from it Home, not Settings.
    @Test
    fun `an app's page asked over Settings goes back to Home`() {
        openSettings()
        compose.runOnUiThread { showApp = "com.yaz.app03" }
        settle(1_500)
        assertTrue("the app's page is open", onScreen(hasText("App 03")))
        assertFalse("alone: no list behind it", onScreen(hasText("App 01")))
        back()
        assertHome()
    }

    // Home's round button, FloatingAction: its label and its click.
    private val settingsButton = hasContentDescription("Settings") and hasClickAction()

    private fun openSettings() {
        compose.onNode(settingsButton).performClick()
        settle(1_500)
        assertFalse("Home left", onScreen(hasText("App 01")))
        assertTrue("Settings' sections are there", onScreen(hasText("Appearance")))
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(1_500)
    }

    private fun assertHome() {
        compose.onNode(hasText("App 01") and hasClickAction()).assertIsDisplayed()
        assertFalse(hasEnabledBack())
    }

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
