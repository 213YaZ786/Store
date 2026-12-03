package com.yaz.store.ui.theme

// Ported from Files (YAZ/Files at HEAD, ui/theme/Theme.kt), itself from Calculator (https://github.com/213YaZ786/Calculator, ui/theme/Theme.kt), package changed.
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.yaz.store.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isSpecified

/** Material 3 with the wallpaper's colours, the same way as the other apps. */
// Files' AppTheme.
@Composable
fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    textScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        // minSdk is 31, so dynamic colour is always available. The flag exists
        // for the fallback palette, should it ever be offered as a choice.
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> AppDarkColors
        else -> AppLightColors
    }.let { scheme ->
        if (darkTheme && pureBlack) {
            scheme.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black
            )
        } else {
            scheme
        }
    }

    // No scale under 1: every text stays at 14 sp or more (Type.kt); a 0.9 stored by an older version reads as 1.
    val typography = remember(textScale) { AppTypography.scaled(textScale.coerceAtLeast(1f)) }

    // Material 3 Expressive (Suite U19, 2026-12-03): the theme with its expressive springs.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MaterialTheme.kt#MaterialExpressiveTheme
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
    // Shapes left null: MaterialExpressiveTheme's own Shapes(), as before.
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = typography,
        content = content
    )
}

/**
 * Text size steps offered in Settings. Applied on top of Android's own font size. None under 1 ("Small", 0.9, is gone): it took the
 * 14 sp floor of every text under it.
 */
val TEXT_SCALES = listOf(1f, 1.15f, 1.3f)

// Files' textScaleLabel, its words in strings.xml; a scale under 1, stored by an older version, reads as the default.
@Composable
fun textScaleLabel(scale: Float): String = when (scale.coerceAtLeast(1f)) {
    1f -> stringResource(R.string.settings_text_default)
    1.15f -> stringResource(R.string.settings_text_large)
    1.3f -> stringResource(R.string.settings_text_largest)
    else -> "${(scale * 100).toInt()}%"
}

/**
 * Every style scaled by [factor], line height included so lines keep their
 * rhythm. Scaling the typography rather than the density leaves icons,
 * padding and touch targets alone, only words grow.
 */
// Files' Typography.scaled.
fun Typography.scaled(factor: Float): Typography {
    if (factor == 1f) return this
    fun TextStyle.s() = copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight
    )
    return copy(
        displayLarge = displayLarge.s(),
        displayMedium = displayMedium.s(),
        displaySmall = displaySmall.s(),
        headlineLarge = headlineLarge.s(),
        headlineMedium = headlineMedium.s(),
        headlineSmall = headlineSmall.s(),
        titleLarge = titleLarge.s(),
        titleMedium = titleMedium.s(),
        titleSmall = titleSmall.s(),
        bodyLarge = bodyLarge.s(),
        bodyMedium = bodyMedium.s(),
        bodySmall = bodySmall.s(),
        labelLarge = labelLarge.s(),
        labelMedium = labelMedium.s(),
        labelSmall = labelSmall.s()
    )
}
