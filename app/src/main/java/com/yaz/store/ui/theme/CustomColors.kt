package com.yaz.store.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.materialkolor.hct.Hct

/*
 * Material's custom colours, as Material Components for Android makes them (Apache-2.0, Google): a colour of the app's
 * own gives its four colour roles at the tones of a light or a dark theme. A filled button uses accent and onAccent.
 * https://raw.githubusercontent.com/material-components/material-components-android/master/docs/theming/Color.md#L640-L663
 * In Compose through MaterialKolor's material-color-utilities (MIT), the Kotlin port of Google's: its Hct. Dialer's file,
 * the parts its hang up red needs.
 */

/**
 * Each accent colour, provided as a group of four supplementary colour roles with different luminance, which can be
 * used in the UI to define emphasis and to provide a greater flexibility in expression.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/theme/CustomColors.kt#ColorRoles
 *
 * @property accent the accent colour, used as the main colour from the colour role.
 * @property onAccent used for content such as icons and text on top of the accent colour.
 * @property accentContainer used with less emphasis than the accent colour.
 * @property onAccentContainer used for content such as icons and text on top of the accent container colour.
 */
@Immutable
class ColorRoles(
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color
)

// The tones of the four roles in a light theme and in a dark one.
// https://raw.githubusercontent.com/material-components/material-components-android/master/lib/java/com/google/android/material/color/MaterialColors.java#L56-L59
// https://raw.githubusercontent.com/material-components/material-components-android/master/lib/java/com/google/android/material/color/MaterialColors.java#L62-L65
private const val TONE_ACCENT_LIGHT = 40
private const val TONE_ON_ACCENT_LIGHT = 100
private const val TONE_ACCENT_CONTAINER_LIGHT = 90
private const val TONE_ON_ACCENT_CONTAINER_LIGHT = 10
private const val TONE_ACCENT_DARK = 80
private const val TONE_ON_ACCENT_DARK = 20
private const val TONE_ACCENT_CONTAINER_DARK = 30
private const val TONE_ON_ACCENT_CONTAINER_DARK = 90

/**
 * The [ColorRoles] generated from the provided input colour.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/theme/CustomColors.kt#getColorRoles
 * https://raw.githubusercontent.com/material-components/material-components-android/master/lib/java/com/google/android/material/color/MaterialColors.java#L303-L315
 *
 * @param isLightTheme whether the input is light themed or not, true if light theme is enabled.
 */
fun getColorRoles(color: Int, isLightTheme: Boolean): ColorRoles =
    if (isLightTheme) {
        ColorRoles(
            Color(getColorRole(color, TONE_ACCENT_LIGHT)),
            Color(getColorRole(color, TONE_ON_ACCENT_LIGHT)),
            Color(getColorRole(color, TONE_ACCENT_CONTAINER_LIGHT)),
            Color(getColorRole(color, TONE_ON_ACCENT_CONTAINER_LIGHT))
        )
    } else {
        ColorRoles(
            Color(getColorRole(color, TONE_ACCENT_DARK)),
            Color(getColorRole(color, TONE_ON_ACCENT_DARK)),
            Color(getColorRole(color, TONE_ACCENT_CONTAINER_DARK)),
            Color(getColorRole(color, TONE_ON_ACCENT_CONTAINER_DARK))
        )
    }

/**
 * The colour at [tone], its hue and chroma kept (MaterialKolor's Hct is immutable: withTone for setTone).
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/theme/CustomColors.kt#getColorRole
 */
private fun getColorRole(color: Int, tone: Int): Int {
    var hctColor = Hct.fromInt(color)
    hctColor = hctColor.withTone(tone.toDouble())
    return hctColor.toInt()
}

/**
 * The red of Update, Dialer's hang up red (0xFFC5221F) at the light tones in every theme, never harmonized: a filled
 * container (accent) under its label (onAccent), the same by day and by night.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/theme/CustomColors.kt#hangUpFill
 */
val hangUpFill: ColorRoles = getColorRoles(0xFFC5221F.toInt(), isLightTheme = true)
