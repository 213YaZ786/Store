package com.yaz.store.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt

/**
 * What scrolls under the floating controls, for them to bend.
 *
 * The content a control floats over is recorded as it is drawn, with the
 * ambient light behind it, into one layer: [glassSource] on the content,
 * [glassFloating] on the control. A control never records itself: it floats
 * over a sibling, so its source is always the content next to it.
 */
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin = Offset.Zero
    internal var window = Size.Zero
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** The backdrop of the content the current controls float over, if glass is on. */
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/**
 * Records this content, over the ambient light, for the controls floating
 * above it. Redrawn whenever it moves in the window: a tab sliding in moves
 * its list without redrawing it, and the light painted under the list slid
 * along with it while the zones on it showed the light where it really is.
 */
fun Modifier.glassSource(backdrop: GlassBackdrop, look: GlassLook): Modifier =
    this then GlassSourceElement(backdrop, look)

private data class GlassSourceElement(val backdrop: GlassBackdrop, val look: GlassLook) :
    ModifierNodeElement<GlassSourceNode>() {
    override fun create() = GlassSourceNode(backdrop, look)
    override fun update(node: GlassSourceNode) {
        node.backdrop = backdrop; node.look = look; node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "glassSource" }
}

private class GlassSourceNode(var backdrop: GlassBackdrop, var look: GlassLook) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val o = coordinates.positionInRoot()
        val w = coordinates.findRootCoordinates().size.toSize()
        if (o != backdrop.origin || w != backdrop.window) {
            backdrop.origin = o; backdrop.window = w; invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val content = this
        backdrop.layer.record {
            if (backdrop.window.width > 0f) drawGround(look, look.ground, backdrop.origin, backdrop.window)
            content.drawContent()
        }
        drawLayer(backdrop.layer)
    }
}

/**
 * Material 3's elevation levels, for the floating panes' resting shadow by role
 * (Suite U19, 2026-12-03): Level3 a FAB, the search capsule, a dialog; Level2 a
 * floating toolbar (the dock), a menu; Level0 zones, cards, tiles, rows, buttons.
 */
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ElevationTokens.kt#Level3
object ElevationTokens {
    val Level0: Dp = 0.0.dp
    val Level1: Dp = 1.0.dp
    val Level2: Dp = 3.0.dp
    val Level3: Dp = 6.0.dp
    val Level4: Dp = 8.0.dp
    val Level5: Dp = 12.0.dp
}

/**
 * A control floating over [backdrop], in glass: what lies under it, bent
 * near its edges and barely frosted, in [tint], inside its shape only: no rim,
 * bevel or glass shadow (Suite U19, 2026-12-03). [shadowElevation] is
 * Material's resting elevation for the control's role (ElevationTokens), drawn
 * as Material's Surface draws it, under the opaque body. Below Android 13 the
 * lens is left out: frosted glass.
 */
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Surface.kt#Surface
// Port of Surface's private Modifier.surface: the graphics layer's shadowElevation in the shape, clip false; its
// border is not ported (the glass draws none, Suite U19), its background and clip are the glass body below.
fun Modifier.glassFloating(
    backdrop: GlassBackdrop,
    shape: Shape,
    look: GlassLook,
    tint: Color = look.floatTint,
    lens: Float = 1f,
    shadowElevation: Dp = ElevationTokens.Level0
): Modifier = this.then(
    if (shadowElevation > 0.dp) {
        Modifier.graphicsLayer {
            this.shadowElevation = shadowElevation.toPx()
            this.shape = shape
            clip = false
        }
    } else {
        Modifier
    }
) then GlassFloatingElement(backdrop, shape, look, tint, lens)

private data class GlassFloatingElement(
    val backdrop: GlassBackdrop,
    val shape: Shape,
    val look: GlassLook,
    val tint: Color,
    val lens: Float
) : ModifierNodeElement<GlassFloatingNode>() {
    override fun create() = GlassFloatingNode(backdrop, shape, look, tint, lens)
    override fun update(node: GlassFloatingNode) {
        node.backdrop = backdrop; node.shape = shape; node.look = look; node.tint = tint; node.lens = lens
        node.forget(); node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "glassFloating" }
}

private class GlassFloatingNode(
    var backdrop: GlassBackdrop,
    var shape: Shape,
    var look: GlassLook,
    var tint: Color,
    var lens: Float
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var position = Offset.Zero
    private var layer: GraphicsLayer? = null
    private var shader: Any? = null
    private var quietShader: Any? = null
    private var effectKey: Any? = null
    private var shaderFailed = false

    override fun onAttach() {
        layer = requireGraphicsContext().createGraphicsLayer()
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        layer = null
        forget()
    }

    fun forget() { effectKey = null }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInRoot()
        if (p != position) { position = p; invalidateDraw() }
    }

    override fun ContentDrawScope.draw() {
        val own = layer ?: return drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        // Room around the control, so the lens can pull in what lies just
        // outside its edge.
        val margin = (24f * density).roundToInt()
        val area = IntSize(size.width.roundToInt() + 2 * margin, size.height.roundToInt() + 2 * margin)
        own.record(size = area) {
            translate(backdrop.origin.x - position.x + margin, backdrop.origin.y - position.y + margin) {
                drawLayer(backdrop.layer)
            }
        }
        val radius = cornerRadius(outline)
        val radii = cornerRadii(outline)
        val key = listOf(area, radius, radii.toList(), tint, lens, look.dark, density, look.quiet)
        if (key != effectKey) {
            own.renderEffect = runCatching { effect(area, margin.toFloat(), radius, radii) }
                .onFailure { shaderFailed = true; android.util.Log.w("Glass", "lens failed", it) }
                .getOrNull()
            effectKey = key
        }
        // No glass shadow and no rim (Suite U19): the resting shadow is Material's, by role (shadowElevation).
        clipPath(Path().apply { addOutline(outline) }) {
            translate(-margin.toFloat(), -margin.toFloat()) { drawLayer(own) }
        }
        if (look.quiet || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaderFailed) {
            // The layer with its colour controls, blur and lens, DialogContent's flat tint (onDrawSurface).
            drawOutline(outline, tint)
        }
        drawContent()
    }

    private fun ContentDrawScope.effect(area: IntSize, margin: Float, radius: Float, cornerRadii: FloatArray): androidx.compose.ui.graphics.RenderEffect {
        if (look.quiet) {
            // Kyant0's dialog, effects in DialogContent's order, each over the previous one as BackdropEffectScope
            // does: colorControls innermost, then blur, then the lens outermost.
            // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/destinations/DialogContent.kt#DialogContent
            // not ported: DialogContent (its scaffold, title, text and buttons are the app's own; its effects, tint and shape come over)
            var renderEffect: RenderEffect? = null
            val padding = margin
            val size = Size(area.width - 2 * padding, area.height - 2 * padding)

            // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/ColorFilter.kt#colorControls
            fun colorControls(brightness: Float = 0f, contrast: Float = 1f, saturation: Float = 1f) {
                if (brightness == 0f && contrast == 1f && saturation == 1f) {
                    return
                }

                val colorFilter = colorControlsColorFilter(brightness, contrast, saturation)
                renderEffect = renderEffect?.let { RenderEffect.createColorFilterEffect(colorFilter, it) }
                    ?: RenderEffect.createColorFilterEffect(colorFilter)
            }

            // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Blur.kt#blur
            fun blur(radius: Float, edgeTreatment: Shader.TileMode = Shader.TileMode.CLAMP) {
                if (radius <= 0f) return
                renderEffect = renderEffect?.let { RenderEffect.createBlurEffect(radius, radius, it, edgeTreatment) }
                    ?: RenderEffect.createBlurEffect(radius, radius, edgeTreatment)
            }

            // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Lens.kt#lens
            // not ported: RoundedRectRefractionWithDispersionShaderString (Kyant0's dialog passes chromaticAberration false);
            // not ported: lens's padding reduction and its shape switch (our margin is fixed, cornerRadii(outline) takes any outline)
            fun lens(refractionHeight: Float, refractionAmount: Float, depthEffect: Boolean = false) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaderFailed) return
                if (refractionHeight <= 0f || refractionAmount <= 0f) return
                // A shader the phone's engine refuses leaves colour controls and blur, never a crash.
                val shader = (quietShader as? RuntimeShader) ?: runCatching { RuntimeShader(QUIET_LENS_AGSL) }
                    .onFailure { shaderFailed = true; android.util.Log.w("Glass", "lens shader refused", it) }
                    .getOrNull()?.also { quietShader = it } ?: return
                shader.apply {
                    setFloatUniform("size", size.width, size.height)
                    setFloatUniform("offset", -padding, -padding)
                    setFloatUniform("cornerRadii", cornerRadii)
                    setFloatUniform("refractionHeight", refractionHeight)
                    setFloatUniform("refractionAmount", -refractionAmount)
                    setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
                }
                val effect = RenderEffect.createRuntimeShaderEffect(shader, "content")
                renderEffect = renderEffect?.let { RenderEffect.createChainEffect(effect, it) } ?: effect
            }

            colorControls(
                brightness = if (look.dark) 0f else 0.2f,
                saturation = 1.5f
            )
            blur(if (look.dark) 8f * density else 16f * density)
            val (refractionHeight, refractionAmount) = lensRefraction(24f * density, 48f * density, size)
            lens(refractionHeight, refractionAmount, depthEffect = true)
            return renderEffect!!.asComposeRenderEffect()
        }
        val frost = RenderEffect.createBlurEffect(2f * density, 2f * density, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return frost.asComposeRenderEffect()
        // A shader the phone's engine refuses leaves frosted glass, never a crash.
        val s = (shader as? RuntimeShader) ?: (if (shaderFailed) null else runCatching { RuntimeShader(LENS_AGSL) }
            .onFailure { shaderFailed = true; android.util.Log.w("Glass", "lens shader refused", it) }
            .getOrNull())?.also { shader = it } ?: return frost.asComposeRenderEffect()
        s.setFloatUniform("box", area.width - 2 * margin, area.height - 2 * margin)
        s.setFloatUniform("margin", margin)
        s.setFloatUniform("radius", radius)
        s.setFloatUniform("dpr", density)
        s.setFloatUniform("lens", lens)
        s.setFloatUniform("dark", if (look.dark) 1f else 0f)
        s.setColorUniform("tint", tint.toArgb())
        val lensing = RenderEffect.createRuntimeShaderEffect(s, "content")
        return RenderEffect.createChainEffect(lensing, frost).asComposeRenderEffect()
    }
}

// The lens a pane of [size] can take: no deeper than half its smaller side, as Kyant0 holds the corner radii he hands
// the same shader (maxRadius = size.minDimension / 2f), the amount kept in its ratio to the height. Deeper, the two
// sides of a pane under 48 dp (a title pill) reach past its middle and meet in a line, seen by night.
// https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Lens.kt#L74-L87
internal fun lensRefraction(refractionHeight: Float, refractionAmount: Float, size: Size): Pair<Float, Float> {
    val maxRadius = size.minDimension / 2f
    if (refractionHeight <= maxRadius) return refractionHeight to refractionAmount
    return maxRadius to refractionAmount * (maxRadius / refractionHeight)
}

// https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/ColorFilter.kt#colorControlsColorFilter
// not ported: colorFilter, opacity, colorControls, vibrancy (DialogContent's colorControls is applied in effect() below)
private fun colorControlsColorFilter(
    brightness: Float = 0f,
    contrast: Float = 1f,
    saturation: Float = 1f
): android.graphics.ColorFilter {
    val invSat = 1f - saturation
    val r = 0.213f * invSat
    val g = 0.715f * invSat
    val b = 0.072f * invSat

    val c = contrast
    val t = (0.5f - c * 0.5f + brightness) * 255f
    val s = saturation

    val cr = c * r
    val cg = c * g
    val cb = c * b
    val cs = c * s

    val colorMatrix = android.graphics.ColorMatrix(
        floatArrayOf(
            cr + cs, cg, cb, 0f, t,
            cr, cg + cs, cb, 0f, t,
            cr, cg, cb + cs, 0f, t,
            0f, 0f, 0f, 1f, 0f
        )
    )
    return android.graphics.ColorMatrixColorFilter(colorMatrix)
}

// Kyant0/AndroidLiquidGlass (Apache-2.0), backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt:
// RoundedRectSDF and RoundedRectRefractionShaderString, as they are.
// https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt#RoundedRectRefractionShaderString
// not ported: RoundedRectRefractionWithDispersionShaderString (Kyant0's dialog passes chromaticAberration false),
// DefaultHighlightShaderString and the other highlight shaders (no rim or highlight on our glass, Suite U19)
private const val RoundedRectSDF = """
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

private const val QUIET_LENS_AGSL = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;

""" + RoundedRectSDF + """

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    return content.eval(refractedCoord);
}"""

private const val LENS_AGSL = """
    uniform shader content;
    uniform float2 box;
    uniform float margin;
    uniform float radius;
    uniform float dpr;
    uniform float lens;
    uniform float dark;
    layout(color) uniform half4 tint;
""" + GLASS_COMMON + """
    half4 main(float2 p) {
        float2 b = box * 0.5;
        float2 centre = float2(margin) + b;
        float2 q = p - centre;
        float d = sdb(q, b, radius);
        if (d > 0.0) return content.eval(p);
        float2 n = normalAt(q, b, radius, 1.5 * dpr);
        float depth = -d;
        float k = 1.0 - clamp(depth / min(min(b.x, b.y), 22.0 * dpr), 0.0, 1.0);
        k = k * k;
        float2 src = centre + q * (1.0 - 0.05 * lens) - n * k * lens * 20.0 * dpr;
        half4 s = content.eval(src);
        half3 c = mix(s.rgb, tint.rgb, tint.a);
        return half4(c, 1.0);
    }
"""
