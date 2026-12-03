package com.yaz.store.ui.component

// The mark's clock moves only while running: two pictures of the mark a quarter breath apart are the same at rest and differ
// while running. The clock driven by hand with autoAdvance off, as Compose's own test of a paused clock
// (https://developer.android.com/develop/ui/compose/testing/synchronization, "Disabling automatic synchronization"),
// the pictures taken with captureToImage under Robolectric's native graphics (Roborazzi's set up).
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.store.ui.theme.AppTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
