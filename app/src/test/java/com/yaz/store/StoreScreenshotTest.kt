package com.yaz.store

// The screens as drawn on a phone and a tablet, by day and by night, compared with the pictures kept in src/test/screenshots: a block moved
// or cut in two fails the build. Taken from SMS's PersonPageScreenshotTest (YAZ/SMS, feature/thread), itself Now in Android's captureForDevice
// (https://github.com/android/nowinandroid, core/screenshot-testing/.../ScreenshotHelper.kt): the screen's size set through Robolectric's
// qualifiers, inspection mode on, one picture each (Roborazzi, https://github.com/takahirom/roborazzi).
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.catalog.ReleaseDetails
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.JobStep
import com.yaz.store.data.install.installNotAllowedMessage
import com.yaz.store.data.settings.Settings
import com.yaz.store.feature.app.AppPageContent
import com.yaz.store.feature.home.CardActions
import com.yaz.store.feature.home.Fixtures
import com.yaz.store.feature.home.HomeContent
import com.yaz.store.feature.home.HomeState
import com.yaz.store.feature.settings.SettingsContent
import com.yaz.store.feature.setup.SetupContent
import com.yaz.store.ui.component.LoadingMark
import com.yaz.store.ui.component.PullMarkBox
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.glassGround
import com.yaz.store.ui.glass.rememberGlassLook
import com.yaz.store.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A plain Application: the app's own starts Koin, which a second test would start again.
@Config(application = android.app.Application::class, sdk = [36])
class StoreScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Now in Android's DefaultTestDevices, phone and tablet.
    private val devices = listOf(
        "phone" to "w411dp-h914dp-420dpi",
        "tablet" to "w1280dp-h800dp-320dpi"
    )

    private val options = RoborazziOptions(
        // Pixel-perfect, as Now in Android's DefaultRoborazziOptions: a word changed is a change.
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )

    // The activity keeps the saved state of the screen drawn before: a key per picture gives each its own.
    private var pictures = 0

    // captureForDevice's setContent, inside the frame every window of the app draws in, as AppSurface gives it
    // (ui/theme/AppSurface.kt): the theme, the quiet glass provided as LocalGlass, the page's ground under everything.
    // Without LocalGlass the panes fell back to flat and ZoneDialog drew no BlurBehind: the page was only dimmed.
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureForDevice
    // not ported: DeviceConfigurationOverride.DarkMode (AppTheme takes darkTheme), checkRoboAccessibility (ui-rules 19, point 7).
    // [glass] false draws Settings' Glass effects off: no look, stock Material You (Suite U19).
    private fun drawn(night: Boolean, glass: Boolean = true, body: @Composable () -> Unit) {
        val picture = pictures++
        compose.activity.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(darkTheme = night, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, glass && Settings().glass, quiet = true)
                    // Text takes the theme's colour, or it falls to black at night.
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        key(picture) {
                            Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) { body() }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    // [open] runs once the content is drawn, before the picture: a tap that opens a dialog; the click is the semantics
    // action (no touch, no ripple), the dialog's entrance and its blur run to their end on the clock.
    private fun opened(open: (() -> Unit)?) {
        if (open == null) return
        open()
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
    }

    // As captureMultiDevice and captureForDevice: the qualifiers first, then the content set on the activity again.
    // A dialog is a window of its own: [screen] takes every window, Roborazzi's captureScreenRoboImage
    // https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
    private fun capture(name: String, screen: Boolean = false, open: (() -> Unit)? = null, glass: Boolean = true, body: @Composable () -> Unit) {
        devices.forEach { (device, qualifiers) ->
            RuntimeEnvironment.setQualifiers(qualifiers)
            listOf(false, true).forEach { night ->
                drawn(night, glass, body)
                opened(open)
                val file = "src/test/screenshots/${name}_${device}_${if (night) "dark" else "light"}.png"
                if (screen) captureScreenRoboImage(file, roborazziOptions = options)
                else compose.onRoot().captureRoboImage(file, roborazziOptions = options)
            }
        }
        if (name in edges) captureEdge(name, screen, open, body)
    }

    // The screens also drawn at the edges (ui-rules 10 and 18).
    private val edges = setOf("home_updates", "home_failed", "settings", "setup_start", "setup_blocked", "page_update")

    // The screen at 200 % text and on a 360 dp phone, by day: the font scale set before the content and put back after, as
    // Roborazzi's captureRoboImage does with its fontScale, the device by qualifiers as captureMultiDevice.
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    private fun captureEdge(name: String, screen: Boolean, open: (() -> Unit)?, body: @Composable () -> Unit) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                drawn(night = false, body = body)
                opened(open)
                val file = "src/test/screenshots/${name}_edge_${edge}.png"
                if (screen) captureScreenRoboImage(file, roborazziOptions = options)
                else compose.onRoot().captureRoboImage(file, roborazziOptions = options)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    @Test
    fun homeWithUpdates() = capture("home_updates") {
        HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details), onRetry = {})
    }

    // The same screen in another theme, as captureMultiTheme draws each theme variant: here Glass effects off.
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiTheme
    @Test
    fun homeWithUpdatesPlain() = capture("home_updates_plain", glass = false) {
        HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details), onRetry = {})
    }

    @Test
    fun homeUpToDate() = capture("home_current") {
        HomeContent(HomeState(loaded = true, apps = Fixtures.current + Fixtures.keyboard), onRetry = {})
    }

    @Test
    fun homeDownloading() = capture("home_downloading") {
        val running = InstallJob(Fixtures.calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.42f)
        HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details, jobs = listOf(running)), onRetry = {})
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/ErrorDialog.kt#ErrorDialog
    // A failed Calculator in the list: its plain line and Copy details (ErrorDetails' copyError copies the title, the line and the details).
    @Test
    fun homeFailed() = capture("home_failed") {
        val failed = InstallJob(
            Fixtures.calculator.entry, handOver = false, serial = 1, step = JobStep.FAILED,
            why = "Not enough storage space",
            detail = "There is not enough storage space.\nINSTALL_FAILED_INSUFFICIENT_STORAGE: Failed to allocate 52428800 bytes"
        )
        HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details, jobs = listOf(failed)), onRetry = {})
    }

    @Test
    fun homeOffline()= capture("home_offline") {
        HomeContent(
            HomeState(loaded = true, apps = Fixtures.current, error = CatalogError.RateLimited(1_791_000_000L), listCached = true),
            onRetry = {}
        )
    }

    @Test
    fun homeEmpty() = capture("home_empty") {
        HomeContent(HomeState(loaded = true, error = CatalogError.Offline), onRetry = {})
    }

    private val actions = CardActions({}, {}, {}, {})

    @Test
    fun pageUpdate() = capture("page_update") {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = "Calendar of the week on the home screen\nThe converter keeps the last unit")
    }

    @Test
    fun pageUpToDate() = capture("page_current") {
        AppPageContent(Fixtures.dialer, null, null, actions)
    }

    @Test
    fun pageNotInstalled() = capture("page_install") {
        AppPageContent(Fixtures.files, null, Fixtures.release, actions)
    }

    @Test
    fun settings() = capture("settings") {
        SettingsContent(Settings())
    }

    // Settings with Glass effects off, its own theme variant as captureMultiTheme draws it.
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiTheme
    @Test
    fun settingsPlain() = capture("settings_plain", glass = false) {
        SettingsContent(Settings(glass = false))
    }

    @Test
    fun settingsOn() = capture("settings_on") {
        SettingsContent(Settings(backgroundCheck = true, network = 2, pureBlack = true))
    }

    @Test
    fun setupStart() = capture("setup_start") {
        SetupContent(canInstall = false, notifying = false)
    }

    // The phone blocks installs while Advanced Protection is on: the install tile says so in the error colour, no longer a required step.
    // captureMultiDevice's picture, as the others of this class:
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
    @Test
    fun setupBlocked() = capture("setup_blocked") {
        SetupContent(canInstall = false, notifying = false, blockedLine = installNotAllowedMessage(false, true))
    }

    @Test
    fun setupDone() = capture("setup_done") {
        SetupContent(canInstall = true, notifying = true)
    }

    // Reopened from Settings: Start reads Done (its description; the picture is the same cookie). Each picture below is
    // captureMultiDevice's, as the others of this class:
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
    @Test
    fun setupReopened() = capture("setup_reopened") {
        SetupContent(canInstall = true, notifying = true, backgroundCheck = true, reopened = true)
    }

    // The pull's frames, as the frame pictures at set clock times: the mark alone under the status bar at 0, 50 and 100 % of the
    // threshold, over the empty state it pulls on (captureMultiDevice, above).
    private fun pullFrame(name: String, fraction: Float) = capture(name) {
        Box(Modifier.fillMaxSize()) {
            HomeContent(HomeState(loaded = true), onRetry = {})
            PullMarkBox(
                distanceFraction = { fraction },
                isRefreshing = false,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars)
            ) {
                LoadingMark(size = 72.dp, running = false, progress = { fraction })
            }
        }
    }

    @Test
    fun pullNone() = pullFrame("pull_0", 0f)

    @Test
    fun pullHalf() = pullFrame("pull_50", 0.5f)

    @Test
    fun pullFull() = pullFrame("pull_100", 1f)
}
