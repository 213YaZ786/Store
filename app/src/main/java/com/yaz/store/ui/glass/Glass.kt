package com.yaz.store.ui.glass

import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.yaz.store.ui.component.calculateContrast
import com.yaz.store.ui.component.groundSide
import com.yaz.store.ui.component.washedGround

/*
 * Liquid glass over Material You.
 *
 * Material You gives the colour, the glass gives the matter. Every zone of
 * the app, and the few controls floating above it, is a pane of glass: it
 * bends what lies behind it near its edges (lensing) and takes a light tint of
 * the theme, inside its shape only. No rim, bevel, specular or glass shadow
 * (Suite U19, 2026-12-03): borders, outlines and elevation are Material 3's
 * own, by component; with glass off the app is stock Material You.
 *
 * Behind the zones lies an ambient light: four soft halos of the theme's
 * accents over the page's own ground. Because that light is known, a zone
 * computes the part of it that it bends on its own, in a shader, without
 * capturing the screen, so a list of cards costs almost nothing. The floating
 * controls do capture what scrolls under them, see GlassBackdrop.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */

/** One halo of the ambient light, placed and sized in fractions of the window width and height. */
@Immutable
class Halo(val x: Float, val y: Float, val radius: Float, val color: Color)

/** The glass for the current theme. Null in LocalGlass when the reader turned glass off. */
@Immutable
class GlassLook(
    val dark: Boolean,
    /** The page's own ground, under the halos. */
    val ground: Color,
    val halos: List<Halo>,
    /** The tint of a zone: enough for text to sit on it comfortably. */
    val zoneTint: Color,
    /** The tint of a floating control: lighter, it carries only icons. */
    val floatTint: Color,
    /** The tint of the drop that marks the chosen tab or the switched on state. */
    val accentTint: Color,
    /**
     * The quiet glass: what lies behind, with Kyant0's colour controls, a blur and its lens (a floating
     * pane over a backdrop, see GlassBackdrop) and one flat translucent tint (DialogContent's containerColor),
     * inside the shape. Kyant0/AndroidLiquidGlass's DialogContent
     * (Apache-2.0), https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/destinations/DialogContent.kt
     * (the user, 2026-11-06: too opaque, no liquid inside).
     */
    val quiet: Boolean = false,
    /**
     * With [quiet], the zones keep GlassZone's own shader (the ground bent at their edge) under quietFill instead of one flat
     * tint: Dialer's clear cards, every app's by default. A look built by hand with its own tint keeps that flat fill
     * unless it says otherwise; the window's look comes from glassLookOf or rememberGlassLook, whose defaults stay true.
     * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/theme/DialerSurface.kt#DialerSurface
     * not ported: DialerSurface (platform: each app draws its own surface)
     */
    val liquidZones: Boolean = false,
    /** The ink of a heading on the bare ground: the accent, its tone read over every halo. Null in a look built by hand: the scheme's primary. */
    val headingTint: Color? = null,
    /** The same for a word in error over the ground or a clear card (a missed call, a message not sent). Null: the scheme's error. */
    val errorTint: Color? = null,
    /** The ground under the halo the accent reads worst on: what an ink that may stand anywhere is measured on. Null: [ground]. */
    val haloGround: Color? = null
)

val LocalGlass = staticCompositionLocalOf<GlassLook?> { null }

/** The glass for [scheme], or null when [enabled] is false. */
@Composable
fun rememberGlassLook(scheme: ColorScheme, enabled: Boolean, quiet: Boolean = false, liquidZones: Boolean = true): GlassLook? =
    remember(scheme, enabled, quiet, liquidZones) {
        if (enabled) glassLookOf(scheme, quiet, liquidZones) else null
    }

/**
 * The glass for [scheme], outside Compose too (Keyboard's keys, drawn on a View's canvas).
 * The body of rememberGlassLook moved out of remember, which wraps a plain factory as in
 * Jetpack Compose's state guide (https://developer.android.com/develop/ui/compose/state).
 */
fun glassLookOf(scheme: ColorScheme, quiet: Boolean = false, liquidZones: Boolean = true): GlassLook {
    val dark = scheme.background.luminance() < 0.5f
    // Quiet: DialogContent's containerColor, Kyant0/AndroidLiquidGlass (Apache-2.0),
    // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/destinations/DialogContent.kt
    // (alpha 0.25 by day since point 56, the page's blur reads through the dock; 0.4 by night), laid over its blur,
    // colour controls and lens. The colour is the scheme's surfaceContainer, not a fixed grey, so the glass follows Material You.
    // Ported from https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/glass/Glass.kt#rememberGlassLook
    val quietFill = scheme.surfaceContainer.copy(alpha = if (dark) 0.4f else 0.25f)
    // A quiet zone on the page (ZoneSurface: a card, a tile, a row) takes Material's filled card role, so it stands apart
    // from the ground by its tone as Material separates surfaces, at the dialog pane's own alphas (ZoneDialog's dialogGlass,
    // 0.72 by day, 0.62 by night); a floating pane keeps quietFill (floatTint), its blur showing through.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/FilledCardTokens.kt#ContainerColor
    // (FilledCardTokens.ContainerColor = ColorSchemeKeyTokens.SurfaceContainerHighest)
    val quietZone = scheme.surfaceContainerHighest.copy(alpha = if (dark) 0.62f else 0.72f)
    // Clear enough for the light behind to show through, as polished glass.
    // Liquid zones: the floating panes' clear tint, laid by GlassZone's shader over the bent ground.
    val zoneTint = if (quiet && liquidZones) quietFill else if (quiet) quietZone else if (dark) scheme.surfaceContainerLow.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.32f)
    // Four halos over the ground, chosen by the user on 2026-12-24.
    // https://raw.githubusercontent.com/213YaZ786/Contacts/main/app/src/main/java/com/yaz/contacts/ui/glass/Glass.kt#glassLookOf
    val halos = listOf(
        Halo(0.15f, 0.18f, 0.55f, scheme.primary.copy(alpha = if (dark) 0.30f else 0.35f)),
        Halo(0.95f, 0.45f, 0.60f, scheme.tertiary.copy(alpha = if (dark) 0.24f else 0.30f)),
        // On the ground's side whatever the wallpaper (groundSide, point 169): the container on Material's baseline.
        Halo(0.25f, 0.85f, 0.55f, groundSide(scheme.primaryContainer, scheme.onPrimaryContainer, dark).copy(alpha = if (dark) 0.55f else 0.80f)),
        Halo(0.80f, 0.95f, 0.40f, scheme.primary.copy(alpha = 0.22f))
    )
    // A heading on the bare ground keeps the accent (the user, 2026-10-31); where the accent is under a label's ratio on
    // the halo it reads worst on, its tone alone moves until it reaches it, its hue and chroma kept (M3 HCT).
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core/src/main/java/androidx/core/graphics/ColorUtils.java#M3HCTToColor
    val (hue, chroma, tone) = FloatArray(3).also { ColorUtils.colorToM3HCT(scheme.primary.toArgb(), it) }
    // Read bare and under the clear card, a name on a card standing over the same halo.
    val haloGround = halos.map { washedGround(scheme.background, it.color) }
        .flatMap { listOf(it, washedGround(it, zoneTint)) }
        .minBy { calculateContrast(scheme.primary, it) }
    val haloTone = FloatArray(3).also { ColorUtils.colorToM3HCT(haloGround.toArgb(), it) }[2].toDouble()
    val headingTone = if (dark) Contrast.lighter(haloTone, Contrast.RATIO_45) else Contrast.darker(haloTone, Contrast.RATIO_45)
    return GlassLook(
        dark = dark,
        ground = scheme.background,
        halos = halos,
        zoneTint = zoneTint,
        floatTint = if (quiet) quietFill else if (dark) scheme.surfaceContainerLow.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.42f),
        // By night a deep wash of the accent, so what sits on it reads light as all the night's text.
        // By day as clear as the floating glass (0.70 gave a flat disc, the send button, 2026-10-17),
        // so a chosen or prominent pane stays glass.
        accentTint = if (dark) scheme.primary.copy(alpha = 0.30f) else groundSide(scheme.primaryContainer, scheme.onPrimaryContainer, false).copy(alpha = 0.42f),
        quiet = quiet,
        liquidZones = liquidZones,
        // No tone reaches it: the container's pair on the words' side, the darker by day, the lighter by night.
        headingTint = when {
            Contrast.ratioOfTones(tone.toDouble(), haloTone) >= Contrast.RATIO_45 -> scheme.primary
            headingTone != null -> Color(ColorUtils.M3HCTToColor(hue, chroma, headingTone.toFloat()))
            else -> groundSide(scheme.primaryContainer, scheme.onPrimaryContainer, !dark)
        },
        // The error's red, its lightness alone moved.
        errorTint = Color(ContrastColorUtil.ensureTextContrast(scheme.error.toArgb(), haloGround.toArgb(), dark)),
        haloGround = haloGround
    )
}

/**
 * The page's ground, with the ambient light when glass is on. [origin] is
 * where this drawing sits in the window and [window] the window's size, so a
 * halo lands in the same place whoever draws it.
 */
fun DrawScope.drawGround(look: GlassLook?, ground: Color, origin: Offset = Offset.Zero, window: Size = size) {
    drawRect(look?.ground ?: ground)
    look ?: return
    if (window.width <= 0f || window.height <= 0f) return
    for (halo in look.halos) {
        val centre = Offset(halo.x * window.width, halo.y * window.height) - origin
        val radius = halo.radius * window.width
        drawRect(Brush.radialGradient(listOf(halo.color, halo.color.copy(alpha = 0f)), centre, radius))
    }
}

/**
 * Paints the whole window's ground: the root of the app. Compose's drawBehind with [drawGround] as its drawing, its
 * [look] told to the inspector, where the checks kit reads the ground a page should show.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/draw/DrawModifier.kt#drawBehind
 * not ported: drawBehind (in shared/base/main/ui/glass/Glass.kt.tpl#glassGround)
 */
fun Modifier.glassGround(look: GlassLook?, ground: Color): Modifier = this then DrawBehindElement(look, ground)

// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/draw/DrawModifier.kt#DrawBehindElement
private class DrawBehindElement(val look: GlassLook?, val ground: Color) : ModifierNodeElement<DrawBackgroundModifier>() {
    override fun create() = DrawBackgroundModifier(look, ground)

    override fun update(node: DrawBackgroundModifier) {
        node.look = look
        node.ground = ground
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassGround"
        properties["look"] = look
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DrawBehindElement) return false

        if (look !== other.look || ground != other.ground) return false

        return true
    }

    override fun hashCode(): Int {
        return 31 * look.hashCode() + ground.hashCode()
    }
}

// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/draw/DrawModifier.kt#DrawBackgroundModifier
private class DrawBackgroundModifier(var look: GlassLook?, var ground: Color) : Modifier.Node(), DrawModifierNode {

    override fun ContentDrawScope.draw() {
        drawGround(look, ground)
        drawContent()
    }
}

/**
 * Paints the ground behind this element as it lies at this place of the
 * window, halos included, for an element that must hide what scrolls behind
 * it and still look like the page: the band above a top bar.
 */
fun Modifier.groundHere(look: GlassLook?, ground: Color): Modifier =
    if (look == null) background(ground) else this then GroundHereElement(look)

private data class GroundHereElement(val look: GlassLook) : ModifierNodeElement<GroundHereNode>() {
    override fun create() = GroundHereNode(look)
    override fun update(node: GroundHereNode) { node.look = look; node.invalidateDraw() }
    override fun InspectorInfo.inspectableProperties() { name = "groundHere" }
}

private class GroundHereNode(var look: GlassLook) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var origin = Offset.Zero
    private var window = Size.Zero

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val o = coordinates.positionInRoot()
        val w = coordinates.findRootCoordinates().size.toSize()
        if (o != origin || w != window) { origin = o; window = w; invalidateDraw() }
    }

    override fun ContentDrawScope.draw() {
        drawGround(look, look.ground, origin, window)
        drawContent()
    }
}
