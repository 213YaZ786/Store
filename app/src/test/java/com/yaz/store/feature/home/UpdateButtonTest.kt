package com.yaz.store.feature.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.glassGround
import com.yaz.store.ui.glass.rememberGlassLook
import com.yaz.store.ui.theme.AppTheme
import com.yaz.store.ui.theme.hangUpFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Point 34: Update is one red, Dialer's end call red, as drawn: by day, by night, on glass or without it, its fill is that red and
 * nothing of the page's ground shows through. The glint is still at the clock's start (autoAdvance off).
 * The pixels are read as androidx's assertPixels and assertPixelColor read them:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/test-utils/src/androidMain/kotlin/androidx/compose/testutils/ImageAssertions.android.kt#assertPixelColor
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class UpdateButtonTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var night by mutableStateOf(false)
    private var glass by mutableStateOf(true)

    @Test
    fun `Update is the same opaque red by day and by night, on glass or without it`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            key(night, glass) {
                AppTheme(darkTheme = night, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, glass, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look) {
                        Box(Modifier.glassGround(look, MaterialTheme.colorScheme.background)) {
                            UpdateButton(onClick = {}, label = "Update", modifier = Modifier.heightIn(min = 56.dp))
                        }
                    }
                }
            }
        }
        for (dark in listOf(false, true)) for (pane in listOf(true, false)) {
            compose.runOnUiThread { night = dark; glass = pane }
            compose.mainClock.advanceTimeBy(100)
            val image = compose.onNode(hasClickAction()).captureToImage()
            image.assertFill(hangUpFill.accent, "night $dark, glass $pane")
        }
    }

    // The ink on the red: a label's 4.5 to 1.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#calculateContrast
    @Test
    fun `its label reads on it`() {
        assertEquals(Color.White.toArgb(), hangUpFill.onAccent.toArgb())
        assertTrue(ColorUtils.calculateContrast(hangUpFill.onAccent.toArgb(), hangUpFill.accent.toArgb()) >= 4.5)
    }

    // assertPixelColor, exact, at the pill's two ends beside the label, where a tint over the ground showed it.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/test-utils/src/androidMain/kotlin/androidx/compose/testutils/ImageAssertions.android.kt#assertPixelColor
    private fun ImageBitmap.assertFill(expected: Color, message: String) {
        val pixels = toPixelMap()
        for (x in listOf(height / 4, width - height / 4)) {
            assertEquals("$message at $x", Integer.toHexString(expected.toArgb()), Integer.toHexString(pixels[x, height / 2].toArgb()))
        }
    }
}
