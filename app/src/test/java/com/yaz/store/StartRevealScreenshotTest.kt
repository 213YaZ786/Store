package com.yaz.store

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.yaz.store.data.settings.Settings
import com.yaz.store.feature.home.Fixtures
import com.yaz.store.feature.home.HomeContent
import com.yaz.store.feature.home.HomeState
import com.yaz.store.feature.setup.SetupContent
import com.yaz.store.ui.component.StartRevealOverlay
import com.yaz.store.ui.component.StartRevealState
import com.yaz.store.ui.component.startRevealHole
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

/**
 * Point 20: the guide's opening after Start, frame by frame. The real SetupContent over the real HomeContent, laid out as
 * StoreApp draws them (showWelcome, revealing, closeWelcome, the Surface with startRevealHole, StartRevealOverlay), Start's own click
 * (its semantics action), the test clock stopped and moved to each instant, one picture each: start_reveal_<ms>_phone_light at 0, 150, 350, 600, 900,
 * 1250, 1750 and 2100 ms, and start_reveal_<ms>_phone_dark at 0 and 2100. At 2100 the ripple has ended (the kit's WAVE_TOTAL is
 * 2050 ms) and Home stands alone.
 *
 * Ports:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/StartRevealDraftScreenshotTest.kt#StartRevealDraftScreenshotTest
 * https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/navigation/StoreApp.kt#StoreApp
 * not ported: Frontr's sheet (each frame is its own picture here), its 600 ms detail picture, Koin (SetupContent and HomeContent take
 * their state), its hand-drawn Guide and Feed (Store's own SetupContent and HomeContent), ScreenshotBase (StoreScreenshotTest's
 * frame and options instead), filmstripLight and filmstripDark's sheet (frames and ripple as they are), the Reveal's own
 * LaunchedEffect on a flag (closeWelcome as StoreApp runs it on Start's click)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class StartRevealScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val times = listOf(0, 150, 350, 600, 900, 1250, 1750, 2100)

    // StoreScreenshotTest's options: pixel-perfect, pictures at half size.
    private val options = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )

    // One test per mode, each a Roborazzi test (a second setContent in the same test kept the first row's state).
    @Test
    fun filmstripLight() = row(night = false, captured = times)

    @Test
    fun filmstripDark() = row(night = true, captured = listOf(0, 2100))

    // The guide over Home, a real click on Start, a frame at each instant of [captured] on the stopped clock.
    private fun row(night: Boolean, captured: List<Int>) {
        RuntimeEnvironment.setQualifiers("w411dp-h914dp-420dpi")
        compose.mainClock.autoAdvance = false
        compose.activity.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(darkTheme = night, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, Settings().glass, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) { Reveal() }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        // Start's own click (StartCookie's onClick with its centre) through its semantics action: a touch left the button's press ripple
        // at 150 ms in a different shade from one run of the suite to the next, so the frames could not be compared pixel for pixel.
        compose.onNode(hasContentDescription("Start")).performSemanticsAction(SemanticsActions.OnClick)
        var elapsed = 0
        times.forEach { t ->
            compose.mainClock.advanceTimeBy((t - elapsed).toLong())
            elapsed = t
            if (t in captured) {
                compose.onRoot().captureRoboImage(
                    "src/test/screenshots/start_reveal_${t}_phone_${if (night) "dark" else "light"}.png",
                    roborazziOptions = options
                )
            }
        }
        compose.mainClock.autoAdvance = true
    }

    // StoreApp's frame without its NavHost: Home under, the guide's Surface over it with the reveal's hole while the
    // reveal runs, the ripple over both. showWelcome, revealing and closeWelcome as StoreApp holds them (setupDone aside: no store here).
    @Composable
    private fun Reveal() {
        var showWelcome by remember { mutableStateOf(true) }
        val startReveal = remember { StartRevealState() }
        var revealing by remember { mutableStateOf(false) }
        LaunchedEffect(revealing) {
            if (revealing) startReveal.startRipple { revealing = false }
        }

        fun closeWelcome(origin: Offset? = null) {
            showWelcome = false
            if (origin != null && origin != Offset.Unspecified) {
                startReveal.origin = origin
                startReveal.currentPlayTime = 0f
                revealing = true
            }
        }

        Box(Modifier.fillMaxSize()) {
            HomeContent(HomeState(loaded = true, apps = Fixtures.everything, details = Fixtures.details), onRetry = {})
            if (showWelcome || revealing) {
                Surface(
                    Modifier
                        .fillMaxSize()
                        .then(if (revealing) Modifier.startRevealHole(startReveal) else Modifier)
                        .glassGround(LocalGlass.current, MaterialTheme.colorScheme.background),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    SetupContent(canInstall = false, notifying = false, onStart = { origin -> closeWelcome(origin) })
                }
            }
            if (revealing) StartRevealOverlay(startReveal)
        }
    }
}
