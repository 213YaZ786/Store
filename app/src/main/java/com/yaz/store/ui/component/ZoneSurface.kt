package com.yaz.store.ui.component

import com.yaz.store.ui.glass.ContrastColorUtil
import com.yaz.store.ui.glass.GlassLook
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.glassZone
import com.yaz.store.ui.theme.zone
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A zone of the app: a card, a banner, a section, a row. Tinted by Material
 * You, and made of glass when glass is on (see ui/glass): then the fill, the
 * outline and the elevation give way to the glass, inside the shape, with no
 * rim, edge or shadow (Suite U19, 2026-12-03); without glass, Material's own.
 * Every zone goes through here, so the whole app changes at once.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@Composable
fun ZoneSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    /** The zone's fill without glass; unspecified, [accent] picks primaryContainer, else the zone tone. */
    color: Color = Color.Unspecified,
    border: BorderStroke? = null,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    /** A chosen option: in glass, a wash of the accent over the glass; without glass, primaryContainer. */
    accent: Boolean = false,
    content: @Composable () -> Unit
) {
    val glass = LocalGlass.current
    val scheme = MaterialTheme.colorScheme
    val wash = if (glass != null && accent) remember(glass, scheme) { chosenWash(glass, scheme) } else Color.Transparent
    val look = when {
        glass == null -> modifier
        accent -> modifier.glassZone(shape, glass).background(wash, shape)
        else -> modifier.glassZone(shape, glass)
    }
    // Without glass a chosen zone takes Material's container pair: primaryContainer, its content onPrimaryContainer, as
    // ColorScheme.contentColorFor pairs them (primaryContainer -> onPrimaryContainer); a colour the caller gives is kept.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/ColorScheme.kt#contentColorFor
    val backgroundColor = color.takeOrElse {
        if (accent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.zone
    }
    val fill = if (glass == null) backgroundColor else Color.Transparent
    val edge = if (glass == null) border else null
    val tonal = if (glass == null) tonalElevation else 0.dp
    val shadow = if (glass == null) shadowElevation else 0.dp
    // A transparent fill has no text colour of its own, and Material would
    // fall back to black: the glass carries the page's text colour instead.
    val text = when {
        glass == null -> contentColorFor(backgroundColor)
        // Read on the wash over the halo it reads worst on, always on the words' side of the page, so it reads beside the
        // halo too: by night the page's own text, lightened up to white, by day the darker of the pair, darkened up to
        // black, until it reaches a label's ratio there (Android's ensureTextContrast).
        accent -> remember(glass, scheme, wash) {
            val background = washedGround(glass.haloGround ?: glass.ground, wash)
            val words = if (glass.dark) scheme.onSurface else groundSide(scheme.onSurface, scheme.onPrimaryContainer, true)
            Color(ContrastColorUtil.ensureTextContrast(words.toArgb(), background.toArgb(), glass.dark))
        }
        else -> MaterialTheme.colorScheme.onSurface
    }
    if (onClick == null) {
        Surface(look, shape, fill, text, tonal, shadow, edge, content)
    } else {
        Surface(onClick, look, shape = shape, color = fill, contentColor = text, border = edge, tonalElevation = tonal, shadowElevation = shadow, content = content)
    }
}

/**
 * Of [light] and [dark], the text colour that reads best on [ground]: the higher WCAG contrast ratio,
 * androidx's ColorUtils.calculateContrast
 * (https://github.com/androidx/androidx/blob/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java).
 * An accent zone's wash depends on the wallpaper's palette (Material You): a fixed colour per theme
 * left "Name and photo · On" unreadable on some phones by night (the user, 2026-10-28).
 */
// https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/ZoneSurface.kt#readableOn
// Its two ratios now from calculateContrast below (the same WCAG ratio, on Compose's Color, so a plain JVM test calls it).
internal fun readableOn(ground: Color, light: Color, dark: Color): Color {
    val a = calculateContrast(light.copy(alpha = 1f), ground)
    val b = calculateContrast(dark.copy(alpha = 1f), ground)
    return if (a >= b) light else dark
}

/**
 * Returns the contrast ratio between [foreground] and [background]. [background] must be opaque; a translucent
 * [foreground] is composited over it first (WCAG 2.0's contrast ratio).
 * androidx's ColorUtils.calculateContrast on Compose's Color: compositeOver for compositeColors, Color.luminance (the
 * sRGB relative luminance) for calculateLuminance.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#calculateContrast
 */
internal fun calculateContrast(foreground: Color, background: Color): Double {
    require(background.alpha >= 1f) { "background can not be translucent: #" + Integer.toHexString(background.toArgb()) }
    // If the foreground is translucent, composite the foreground over the background
    val composited = if (foreground.alpha < 1f) foreground.compositeOver(background) else foreground

    val luminance1 = composited.luminance() + 0.05
    val luminance2 = background.luminance() + 0.05

    // Now return the lighter luminance divided by the darker luminance
    return max(luminance1, luminance2) / min(luminance1, luminance2)
}

/** WCAG 2.2's least ratio for a label (1.4.3 Contrast, minimum), and for a sign, an icon or a tick (1.4.11 Non-text contrast). */
internal const val LABEL_CONTRAST = 4.5
internal const val SIGN_CONTRAST = 3.0

/**
 * What lies under a content colour drawn on glass: the page's [background] with each translucent wash the site draws
 * in its shape, in their order, composited over it (ColorUtils.compositeColors, as ZoneSurface's accent text read it,
 * by Compose's compositeOver).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#calculateContrast
 */
internal fun washedGround(background: Color, foreground: Color, over: Color? = null): Color {
    val composited = foreground.compositeOver(background.copy(alpha = 1f))
    return over?.compositeOver(composited) ?: composited
}

/**
 * A content colour on a translucent wash (requests.md point 169): a container's `on` role holds its ratio only on that
 * container drawn opaque (Material's SPEC_2026 builds primaryContainer from the wallpaper's own tone, light by night
 * for a light wallpaper, its on colour near black). So [foreground], the site's own colour, is kept while it reaches
 * [keep] against [background] (washedGround), else the better of [foreground] and [other] by readableOn; when that
 * one stays under [ratio], [third] (the scheme's surface, the darkest of its roles by night and the lightest by day) is weighed
 * against that better one the same way. [keep] is the ground's kind: LABEL_CONTRAST on a pane washed with the page's
 * accent or tonal tint, a sign as a label; SIGN_CONTRAST for a sign on a call accent role (CustomColors' onAccent on
 * its accent, the same by day and by night), whose validated colour stays while it reaches the sign's bar.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#calculateContrast
 */
internal fun readableOver(
    background: Color,
    foreground: Color,
    other: Color,
    ratio: Double,
    third: Color? = null,
    keep: Double = LABEL_CONTRAST,
): Color {
    if (calculateContrast(foreground, background) >= keep) return foreground
    val composited = readableOn(background, foreground, other)
    if (third == null || calculateContrast(composited.copy(alpha = 1f), background) >= ratio) return composited
    return readableOn(background, composited, third)
}

/**
 * The euclidean distance between two colours in CIE Lab (CIE76): androidx's ColorUtils.distanceEuclidean on Compose's
 * Color, its Lab by convert(ColorSpaces.CieLab), the components L, a, b (as Harmonic-HN's perceptualColorDistance).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#distanceEuclidean
 */
internal fun distanceEuclidean(labX: Color, labY: Color): Double {
    val x = labX.convert(ColorSpaces.CieLab)
    val y = labY.convert(ColorSpaces.CieLab)
    return sqrt(
        (x.red - y.red).toDouble().pow(2.0) +
            (x.green - y.green).toDouble().pow(2.0) +
            (x.blue - y.blue).toDouble().pow(2.0)
    )
}

/** The least distanceEuclidean between a chosen zone and an unchosen one for the choice to be seen. */
internal const val CHOSEN_DISTANCE = 10.0

/**
 * The wash of a chosen zone in glass: the glass look's accentTint while the zone washed with it stands at least
 * CHOSEN_DISTANCE from the unchosen one (the zoneTint over the ground), else the accentTint this kit's glassLookOf
 * (ui/glass) gives by night, the scheme's primary at 0.30. A pale palette's primaryContainer barely showed by day
 * (the user, 2026-12-23). The test on distance is distanceEuclidean's.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#distanceEuclidean
 */
internal fun chosenWash(glass: GlassLook, scheme: ColorScheme): Color {
    val unchosen = washedGround(glass.ground, glass.zoneTint)
    val chosen = washedGround(glass.ground, glass.zoneTint, glass.accentTint)
    return if (distanceEuclidean(chosen, unchosen) >= CHOSEN_DISTANCE) glass.accentTint else scheme.primary.copy(alpha = 0.30f)
}

/**
 * A translucent accent wash on the ground's side (requests.md point 169): of [foreground] (a container) and [other]
 * (its on colour), the darker by night, the lighter by day, by calculateContrast's luminance. On a palette whose
 * containers keep the page's side (Material's baseline) that is the container; under SPEC_2026 a light wallpaper's
 * night container is light and its on colour dark, so the wash stays dark under the night's light text.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#calculateContrast
 */
internal fun groundSide(foreground: Color, other: Color, dark: Boolean): Color {
    val luminance1 = foreground.luminance()
    val luminance2 = other.luminance()
    return if (dark) {
        if (luminance1 <= luminance2) foreground else other
    } else {
        if (luminance1 >= luminance2) foreground else other
    }
}
