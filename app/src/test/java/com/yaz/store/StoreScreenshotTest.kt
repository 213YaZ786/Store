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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.WindowInsets as InsetsOverride
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.intl.LocaleList
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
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
    // [frame] wraps the whole window's content, outermost, so the theme and the page both see what it overrides: a
    // DeviceConfigurationOverride (the Arabic locale, a status bar), or nothing.
    private fun drawn(night: Boolean, glass: Boolean = true, frame: @Composable (@Composable () -> Unit) -> Unit = { it() }, body: @Composable () -> Unit) {
        val picture = pictures++
        // A picture taken at a set clock time (the egg) paused the clock: each screen starts on the running clock again.
        compose.mainClock.autoAdvance = true
        compose.activity.setContent {
            frame {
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
        }
        compose.waitForIdle()
    }

    // [open] runs once the content is drawn, before the picture: a tap that opens a dialog; the click is the semantics
    // action (no touch, no ripple), the dialog's entrance and its blur run to their end on the clock ([settle]: 5 s), or
    // the clock is left where [open] put it when [settle] is 0 (a frame of the egg).
    private fun opened(open: (() -> Unit)?, settle: Long = 5_000) {
        if (open == null) return
        open()
        if (settle > 0) compose.mainClock.advanceTimeBy(settle)
        compose.waitForIdle()
    }

    // As captureMultiDevice and captureForDevice: the qualifiers first, then the content set on the activity again.
    // A dialog is a window of its own: [screen] takes every window, Roborazzi's captureScreenRoboImage
    // https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
    // [rtl] false for what is not a page of its own (a theme variant, a dialog, a frame of an animation).
    private fun capture(
        name: String,
        screen: Boolean = false,
        open: (() -> Unit)? = null,
        glass: Boolean = true,
        rtl: Boolean = true,
        settle: Long = 5_000,
        body: @Composable () -> Unit
    ) {
        devices.forEach { (device, qualifiers) ->
            RuntimeEnvironment.setQualifiers(qualifiers)
            listOf(false, true).forEach { night ->
                drawn(night, glass, body = body)
                opened(open, settle)
                val file = "src/test/screenshots/${name}_${device}_${if (night) "dark" else "light"}.png"
                if (screen) captureScreenRoboImage(file, roborazziOptions = options)
                else compose.onRoot().captureRoboImage(file, roborazziOptions = options)
            }
        }
        captureEdge(name, screen, open, body, sizes = name in edges, rtl = rtl)
    }

    // The screens also drawn at the edges (ui-rules 10 and 18).
    private val edges = setOf(
        "home_updates", "home_failed", "settings", "setup_start", "setup_blocked", "page_update",
        "home_current", "page_current", "settings_on", "home_two_actions", "page_description", "page_update_permission",
        "page_downloading"
    )

    // The screen at 200 % text and on a 360 dp phone, by day: the font scale set before the content and put back after, as
    // Roborazzi's captureRoboImage does with its fontScale, the device by qualifiers as captureMultiDevice.
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // [sizes] draws those two; [rtl] adds the phone in Arabic, by day (ui-rules 11 and 18): the locale given by arabic() below.
    private fun captureEdge(name: String, screen: Boolean, open: (() -> Unit)?, body: @Composable () -> Unit, sizes: Boolean = true, rtl: Boolean = false) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            if (sizes) listOf(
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
            if (rtl) {
                RuntimeEnvironment.setQualifiers(devices.first().second)
                if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
                drawn(night = false, frame = { arabic(it) }, body = body)
                opened(open)
                val file = "src/test/screenshots/${name}_edge_rtl.png"
                if (screen) captureScreenRoboImage(file, roborazziOptions = options)
                else compose.onRoot().captureRoboImage(file, roborazziOptions = options)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // The content under the locale "ar": resources resolved for Arabic and the layout direction right to left, as the locales say.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-test/src/androidMain/kotlin/androidx/compose/ui/test/DeviceConfigurationOverride.android.kt#Locales
    // not ported: OverriddenConfiguration (private there; DeviceConfigurationOverride.Locales is the public API that runs it), DarkMode
    // (AppTheme takes darkTheme), FontScale, FontWeightAdjustment, LayoutDirection, WindowSize and the other overrides (qualifiers set
    // the size and the font scale here).
    @Composable
    private fun arabic(contentUnderTest: @Composable () -> Unit) =
        DeviceConfigurationOverride(DeviceConfigurationOverride.Locales(LocaleList("ar")), contentUnderTest)

    // A phone's status bar of 48 dp given to the content, as the window would give it, so what scrolls under it shows.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-test/src/androidMain/kotlin/androidx/compose/ui/test/DeviceConfigurationOverride.android.kt#WindowInsets
    // not ported: the AbstractComposeView's dispatchApplyWindowInsets and requestFitSystemWindows (inside the public
    // DeviceConfigurationOverride.WindowInsets called here).
    @Composable
    private fun statusBar(contentUnderTest: @Composable () -> Unit) {
        val top = with(LocalDensity.current) { 48.dp.roundToPx() }
        val windowInsets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0)).build()
        DeviceConfigurationOverride(DeviceConfigurationOverride.InsetsOverride(windowInsets), contentUnderTest)
    }

    // Scrolled by a real swipe up (ui-rules 24), the page under a 48 dp status bar, on a phone by day and by night: what scrolls
    // fades under the pinned title, no band left empty at the top. [open] first opens what must be open (a section).
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    // not ported: Frontr's sendInsets and dispatchApplyWindowInsets (DeviceConfigurationOverride.WindowInsets gives the status bar
    // here, as the brief's ui-test has it), its Koin start (Store's screens take no Koin), its longLines (the data is Store's).
    private fun scrolled(name: String, open: (() -> Unit)? = null, body: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(devices.first().second)
        listOf(false, true).forEach { night ->
            drawn(night, frame = { statusBar(it) }, body = body)
            opened(open)
            swipe()
            // The override draws the page in a view of its own inside the window: the window is taken whole.
            captureScreenRoboImage("src/test/screenshots/${name}_scrolled_phone_${if (night) "dark" else "light"}.png", roborazziOptions = options)
        }
    }

    // A real swipe up on what scrolls, then idle, as Frontr's draft scrolls its page.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#swipe
    private fun swipe() {
        compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    @Test
    fun homeWithUpdates() = capture("home_updates") {
        HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details), onRetry = {})
    }

    // The same screen in another theme, as captureMultiTheme draws each theme variant: here Glass effects off.
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiTheme
    @Test
    fun homeWithUpdatesPlain() = capture("home_updates_plain", glass = false, rtl = false) {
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
    fun settingsPlain() = capture("settings_plain", glass = false, rtl = false) {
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

    // The missing states of point 7, each captureMultiDevice's picture as the others of this class (phone and tablet, day and night,
    // the Arabic phone; at 200 % and 360 dp those in [edges]):
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice

    // A second update waiting beside Calculator, and an app the list no longer has.
    private val notes = Fixtures.status("Notes", "Notes", AppState.UPDATE, "0.1.0", "0.1.1", description = "Offline notes")
    private val recorder = Fixtures.status("Recorder", "Recorder", AppState.NOT_INSTALLED, null, "0.1.0", description = "Sound recorder")

    private fun downloading(status: com.yaz.store.data.catalog.AppStatus, serial: Long, progress: Float) =
        InstallJob(status.entry, handOver = false, serial = serial, step = JobStep.DOWNLOADING, progress = progress)

    // The first opening: no list yet, the mark alone.
    @Test
    fun homeLoading() = capture("home_loading") {
        HomeContent(HomeState(), onRetry = {})
    }

    // Offline over the list kept from the last opening: the list, and above it its one line with Try again.
    @Test
    fun homeOfflineList() = capture("home_offline_list") {
        HomeContent(
            HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details, error = CatalogError.Offline, listCached = true),
            onRetry = {}
        )
    }

    // A job whose app left the list: its own row, its step, the progress and Cancel.
    @Test
    fun homeOrphan() = capture("home_orphan") {
        HomeContent(HomeState(loaded = true, apps = Fixtures.current, jobs = listOf(downloading(recorder, 1, 0.6f))), onRetry = {})
    }

    // One update downloading, one waiting: Update all and Cancel all, side by side or stacked (TwoActions).
    @Test
    fun homeTwoActions() = capture("home_two_actions") {
        HomeContent(
            HomeState(loaded = true, apps = Fixtures.everything + notes, details = Fixtures.details, jobs = listOf(downloading(Fixtures.calculator, 1, 0.42f))),
            onRetry = {}
        )
    }

    // Update all running: every update downloading, Cancel all alone.
    @Test
    fun homeCancelAll() = capture("home_cancel_all") {
        HomeContent(
            HomeState(
                loaded = true, apps = Fixtures.everything + notes, details = Fixtures.details,
                jobs = listOf(downloading(Fixtures.calculator, 1, 0.42f), downloading(notes, 2, 0.1f))
            ),
            onRetry = {}
        )
    }

    @Test
    fun pageForeign() = capture("page_foreign") {
        AppPageContent(Fixtures.mtga, null, null, actions)
    }

    @Test
    fun pageTooNew() = capture("page_too_new") {
        AppPageContent(Fixtures.keyboard, null, null, actions)
    }

    @Test
    fun pageNoApk() = capture("page_no_apk") {
        AppPageContent(Fixtures.voice, null, null, actions)
    }

    @Test
    fun pageDownloading() = capture("page_downloading") {
        AppPageContent(Fixtures.calculator, downloading(Fixtures.calculator, 1, 0.42f), Fixtures.release, actions)
    }

    // https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
    // The page while the queue checks, then installs, the app (point 22): the bar indeterminate, the step's words under it; captured as
    // pageDownloading is, through capture() above.
    @Test
    fun pageChecking() = capture("page_checking", rtl = false) {
        AppPageContent(Fixtures.calculator, InstallJob(Fixtures.calculator.entry, handOver = false, serial = 1, step = JobStep.CHECKING), Fixtures.release, actions)
    }

    // https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
    @Test
    fun pageInstalling() = capture("page_installing", rtl = false) {
        AppPageContent(Fixtures.calculator, InstallJob(Fixtures.calculator.entry, handOver = false, serial = 1, step = JobStep.INSTALLING), Fixtures.release, actions)
    }

    @Test
    fun pageFailed() = capture("page_failed") {
        val failed = InstallJob(
            Fixtures.calculator.entry, handOver = false, serial = 1, step = JobStep.FAILED,
            why = "Not enough storage space",
            detail = "There is not enough storage space.\nINSTALL_FAILED_INSUFFICIENT_STORAGE: Failed to allocate 52428800 bytes"
        )
        AppPageContent(Fixtures.calculator, failed, Fixtures.release, actions)
    }

    @Test
    fun pageHandOver() = capture("page_hand_over") {
        AppPageContent(Fixtures.sms2, null, null, actions)
    }

    // A tap on the tile or the section that holds [text], as the person taps it (the click is the semantics action, as opened()).
    private fun tap(text: String) {
        compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // Settings with Appearance open: folded open on a phone, its page beside the list on a tablet.
    @Test
    fun settingsOpen() = capture("settings_open", open = { tap("Appearance") }) {
        SettingsContent(Settings())
    }

    // Each dialog Settings opens (its three ChoiceDialogs), open over the page.
    @Test
    fun settingsThemeDialog() = capture("settings_theme_dialog", screen = true, rtl = false, open = { tap("Appearance"); tap("Theme") }) {
        SettingsContent(Settings())
    }

    @Test
    fun settingsTextSizeDialog() = capture("settings_text_size_dialog", screen = true, rtl = false, open = { tap("Appearance"); tap("Text size") }) {
        SettingsContent(Settings())
    }

    @Test
    fun settingsNetworkDialog() = capture("settings_network_dialog", screen = true, rtl = false, open = { tap("Updates"); tap("Download on") }) {
        SettingsContent(Settings())
    }

    // The egg, still: Home's title tapped seven times by touch, the clock stopped 400 ms into the storefront's pop and the wave.
    @Test
    fun egg() = capture("egg", rtl = false, settle = 0, open = {
        compose.mainClock.autoAdvance = false
        // Each tap handled before the next, as a person's taps come apart.
        repeat(7) {
            compose.onNodeWithText("Installed").performTouchInput { click() }
            compose.waitForIdle()
        }
        compose.mainClock.advanceTimeBy(400)
    }) {
        HomeContent(HomeState(loaded = true, apps = listOf(Fixtures.dialer, Fixtures.sms, Fixtures.mushaf)), onRetry = {})
    }

    // A long list of our apps, installed and current, under the ones of every state.
    private val many = Fixtures.everything + listOf(
        "Notes" to "Offline notes", "Gallery" to "Photos and videos, offline", "Recorder" to "Sound recorder",
        "Browser" to "Web browser", "Launcher" to "Home screen", "Language" to "Speech recognition and translation",
        "Passwords" to "Passwords, passkeys and codes", "Store" to "Installs and updates our apps"
    ).map { (name, words) -> Fixtures.status(name, name, AppState.UP_TO_DATE, "0.1.0", "0.1.0", description = words) }

    @Test
    fun homeScrolled() = scrolled("home") {
        HomeContent(HomeState(loaded = true, apps = many, details = Fixtures.details), onRetry = {})
    }

    @Test
    fun settingsScrolled() = scrolled("settings", open = { tap("Appearance") }) {
        SettingsContent(Settings())
    }

    // A long What's new, as a release that gathered many changes.
    private val longNotes = listOf(
        "Calendar of the week on the home screen", "The converter keeps the last unit", "Sheets open twice as fast",
        "Fractions shown as fractions", "History kept across restarts", "A wider keypad on tablets", "Copy a result with a long press",
        "Percent works as on a desk calculator", "Degrees and radians in one tap", "Currency rates read offline",
        "Large numbers grouped by thousands", "Dark theme follows the phone", "Text size follows the phone",
        "Fixes a crash when pasting long numbers", "Fixes the last digit cut at 200 % text",
        "Units of cooking added to the converter", "Time zones in the converter", "Sheets sorted by a column",
        "Sheets export to CSV", "A graph for each function", "Roots of a polynomial", "Statistics on a column",
        "Matrices up to 6 by 6", "Binary, octal and hexadecimal", "Bitwise operations", "Scientific notation on demand",
        "The keypad answers faster", "Fixes the cursor jumping after an edit", "Fixes rounding of 0.1 + 0.2",
        "Fixes the converter on right to left phones"
    ).joinToString("\n")

    // A repo's full description as our fastlane files carry one: a few paragraphs, far more than three lines.
    private val longDescription = listOf(
        "Calculator computes, converts and keeps sheets, offline, with nothing sent anywhere.",
        "",
        "Type a sum as you would write it: fractions stay fractions, large numbers are grouped by thousands and percent works as on a desk calculator.",
        "",
        "The converter covers lengths, weights, cooking, time zones and currencies read offline. Sheets sort by a column, export to CSV and draw a graph for each function.",
        "",
        "Statistics, matrices up to 6 by 6, roots of a polynomial and binary, octal and hexadecimal are one tap away."
    ).joinToString("\n")

    private val shortNotes = "Calendar of the week on the home screen\nThe converter keeps the last unit"

    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // The full description folded to three lines with More, under What's new (phone, tablet, night, 200 %, 360 dp, Arabic).
    @Test
    fun pageDescriptionFolded() = capture("page_description") {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = shortNotes, description = longDescription)
    }

    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // More tapped: the whole text and Less.
    @Test
    fun pageDescriptionOpen() = capture("page_description_open", rtl = false, open = { tap("More") }) {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = shortNotes, description = longDescription)
    }

    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // A description three lines hold: no More.
    @Test
    fun pageDescriptionShort() = capture("page_description_short", rtl = false) {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = shortNotes, description = "Calculator computes, converts and keeps sheets, offline.")
    }

    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // An update that asks two permissions the installed app does not hold: one line under Update, Android's own labels.
    @Test
    fun pageUpdatePermission() = capture("page_update_permission", rtl = false) {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = shortNotes, newPermissions = listOf("take pictures and videos", "record audio"))
    }

    @Test
    fun pageScrolled() = scrolled("page") {
        AppPageContent(Fixtures.calculator, null, Fixtures.release, actions, whatsNew = longNotes)
    }

    // The pull's frames, as the frame pictures at set clock times: the mark alone under the status bar at 0, 50 and 100 % of the
    // threshold, over the empty state it pulls on (captureMultiDevice, above).
    private fun pullFrame(name: String, fraction: Float) = capture(name, rtl = false) {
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
