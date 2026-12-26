package com.yaz.store.ui.component

// The mark's clock moves only while running: two pictures of the mark a quarter breath apart are the same at rest and differ
// while running. The clock driven by hand with autoAdvance off, as Compose's own test of a paused clock
// (https://developer.android.com/develop/ui/compose/testing/synchronization, "Disabling automatic synchronization"),
// the pictures taken with captureToImage under Robolectric's native graphics (Roborazzi's set up).
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.store.ui.theme.AppLightColors
import com.yaz.store.ui.theme.AppTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class LoadingMarkTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun pixels(): IntArray {
        val image = compose.onRoot().captureToImage()
        val out = IntArray(image.width * image.height)
        image.readPixels(out)
        return out
    }

    /** The mark drawn, then pictured twice a quarter breath apart. */
    private fun twoFrames(running: Boolean): Pair<IntArray, IntArray> {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AppTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.size(96.dp)) { LoadingMark(size = 96.dp, running = running) }
            }
        }
        compose.mainClock.advanceTimeBy(200)
        val first = pixels()
        compose.mainClock.advanceTimeBy(LOOP_MILLIS / 4L)
        return first to pixels()
    }

    @Test
    fun idleWhenNotRunning() {
        val (first, later) = twoFrames(running = false)
        assertArrayEquals(first, later)
    }

    // The icon's relief, not a flat shape: the storefront is ivory (229, 224, 218 in the icon, lit from 0.8 to 1.05), and the shaded disc
    // keeps the plain accent on 0.30 of its pixels, measured on the three pictures, where a flat disc under the storefront keeps it on
    // 0.76: the limit is half. Its pixels are read as androidx's containsColor reads them, by a range and counted.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/test-utils/src/androidMain/kotlin/androidx/compose/testutils/ImageAssertions.android.kt#containsColor
    @Test
    fun theMarkIsTheIconsRelief() {
        val (rest, _) = twoFrames(running = false)
        val colors = rest.map { Color(it) }
        val disc = (PI * (0.70 * sqrt(rest.size.toDouble()) / 2).pow(2)).toInt()
        val ivory = colors.count { it.red > 0.7f && it.red < 0.96f && it.red - it.green in 0.01f..0.04f && it.green - it.blue in 0.01f..0.04f }
        val plain = colors.count { it.toArgb() == AppLightColors.primary.toArgb() }
        assertTrue("ivory pixels: $ivory of a disc of $disc", ivory > disc / 10)
        assertTrue("plain accent pixels: $plain of a disc of $disc", plain < disc / 2)
    }

    @Test
    fun breathesWhileRunning() {
        val (first, later) = twoFrames(running = true)
        assertFalse(first.contentEquals(later))
    }

    @Test
    fun pullGlidesOnTheBreathCurve() {
        assertEquals(0f, pullClock(0f), 1e-6f)
        assertEquals(0.25f, pullClock(1f), 1e-6f)
        assertEquals(0.25f, pullClock(3f), 1e-6f)
        assertEquals(0f, pullClock(-1f), 1e-6f)
    }
}
