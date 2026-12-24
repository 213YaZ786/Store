package com.yaz.store.ui.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.toSize

/**
 * A zone made of glass over the ambient light: a card, a banner, a section.
 *
 * The zone bends the ambient light behind it near its edges and tints it,
 * inside its shape only: no rim, bevel, specular or shadow (Suite U19,
 * 2026-12-03); its edge and elevation are Material 3's own. The ambient light
 * is known (see GlassLook), so the bent part is computed right here in a
 * shader from the zone's place in the window, instead of capturing the
 * screen: any number of zones can scroll at no real cost. Below Android 13,
 * which has no runtime shaders, the zone is a tinted pane over the same light.
 *
 * [flanks] is ignored since the side light went (2026-12-03): kept so SMS's
 * ThreadScreen and Keyboard's drawables still compile until their sessions.
 */
fun Modifier.glassZone(shape: Shape, look: GlassLook, lens: Float = 0.7f, flanks: Float = 0f): Modifier =
    this then GlassZoneElement(shape, look, lens, flanks)

private data class GlassZoneElement(val shape: Shape, val look: GlassLook, val lens: Float, val flanks: Float) :
    ModifierNodeElement<GlassZoneNode>() {
    override fun create() = GlassZoneNode(shape, look, lens, flanks)
    override fun update(node: GlassZoneNode) {
        node.shape = shape; node.look = look; node.lens = lens; node.flanks = flanks; node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "glassZone" }
}

private class GlassZoneNode(var shape: Shape, var look: GlassLook, var lens: Float, var flanks: Float) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var origin = Offset.Zero
    private var window = Size.Zero
    private var shader: Any? = null
    private var shaderFailed = false

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val o = coordinates.positionInRoot()
        val w = coordinates.findRootCoordinates().size.toSize()
        if (o != origin || w != window) {
            origin = o; window = w; invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        if (look.quiet && !look.liquidZones) {
            // Quiet glass: one flat tint, no shader. The tint is
            // DialogContent's containerColor, Kyant0/AndroidLiquidGlass (Apache-2.0),
            // https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/destinations/DialogContent.kt
            // A zone on the page has nothing recorded behind it to bend (only the floating panes record a
            // backdrop, see GlassBackdrop), so it keeps the tint alone. With liquidZones the zone takes the
            // shader below instead: the known ground bent at its edge, under the quiet look's clear tint.
            drawOutline(outline, look.zoneTint)
            drawContent()
            return
        }
        // A RuntimeShader on a software canvas throws (a bitmap capture, a software layer): the plain pane there, as
        // AOSP's RippleDrawable skips its shader on a canvas that is not hardware accelerated.
        // https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/main/graphics/java/android/graphics/drawable/RippleDrawable.java#drawPatterned
        val hardware = drawContext.canvas.nativeCanvas.isHardwareAccelerated
        // Typed as Shader inside the checked branch, so the RuntimeShader cast (API 33) sits under the check.
        val zone: android.graphics.Shader? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hardware && window.width > 0f && !shaderFailed) {
            runCatching { zoneShader(outline) }
                .onFailure { shaderFailed = true; android.util.Log.w("Glass", "zone shader failed", it) }
                .getOrNull()
        } else {
            null
        }
        if (zone != null) {
            drawOutline(outline, ShaderBrush(zone))
        } else {
            drawOutline(outline, look.zoneTint)
        }
        drawContent()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun ContentDrawScope.zoneShader(outline: Outline): RuntimeShader? {
        // A shader the phone's engine refuses leaves the plain pane, never a crash.
        val s = (shader as? RuntimeShader) ?: runCatching { RuntimeShader(ZONE_AGSL) }
            .onFailure { shaderFailed = true; android.util.Log.w("Glass", "zone shader refused", it) }
            .getOrNull()?.also { shader = it } ?: return null
        s.setFloatUniform("size", size.width, size.height)
        val r = cornerRadii(outline)
        s.setFloatUniform("radii", r[0], r[1], r[2], r[3])
        s.setFloatUniform("flanks", flanks)
        s.setFloatUniform("origin", origin.x, origin.y)
        s.setFloatUniform("dpr", density)
        s.setFloatUniform("lens", lens)
        s.setFloatUniform("dark", if (look.dark) 1f else 0f)
        s.setColorUniform("ground", look.ground.toArgb())
        s.setColorUniform("tint", look.zoneTint.toArgb())
        setHalos(s, look, window)
        return s
    }
}

/** The corner radius of a rounded outline, in pixels; a plain rectangle has none. */
internal fun cornerRadius(outline: Outline): Float = when (outline) {
    // The smallest corner: a bubble's tail (one tight corner) is glass too, not left bare.
    is Outline.Rounded -> with(outline.roundRect) { minOf(topLeftCornerRadius.x, topRightCornerRadius.x, bottomLeftCornerRadius.x, bottomRightCornerRadius.x) }
    is Outline.Rectangle -> 0f
    is Outline.Generic -> 0f
}

/** Each corner's radius in pixels (top start, top end, bottom end, bottom start), so the lens follows a bubble's tail and its round corners alike. */
internal fun cornerRadii(outline: Outline): FloatArray = when (outline) {
    is Outline.Rounded -> with(outline.roundRect) { floatArrayOf(topLeftCornerRadius.x, topRightCornerRadius.x, bottomRightCornerRadius.x, bottomLeftCornerRadius.x) }
    else -> floatArrayOf(0f, 0f, 0f, 0f)
}

/** The halos as four plain uniforms each, placed in window pixels; a missing one has no strength. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun setHalos(shader: RuntimeShader, look: GlassLook, window: Size) {
    for (i in 0 until HALOS) {
        val halo = look.halos.getOrNull(i)
        if (halo == null) {
            shader.setFloatUniform("halo$i", 0f, 0f, 1f, 0f)
            shader.setFloatUniform("colour$i", 0f, 0f, 0f, 0f)
        } else {
            shader.setFloatUniform("halo$i", halo.x * window.width, halo.y * window.height, halo.radius * window.width, 0f)
            shader.setFloatUniform("colour$i", halo.color.red, halo.color.green, halo.color.blue, halo.color.alpha)
        }
    }
}

internal const val HALOS = 4

/** Rounded box distance and its normal for the lens, shared by both shaders. */
internal const val GLASS_COMMON = """
    float sdb(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + r;
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }
    // A rounded box with its own radius at each corner (top left, top right, bottom right, bottom left).
    float sdb4(float2 p, float2 b, float4 r) {
        float rr = p.x < 0.0 ? (p.y < 0.0 ? r.x : r.w) : (p.y < 0.0 ? r.y : r.z);
        return sdb(p, b, rr);
    }
    float2 normalAt4(float2 q, float2 b, float4 r, float e) {
        float2 n = float2(sdb4(q + float2(e, 0.0), b, r) - sdb4(q - float2(e, 0.0), b, r),
                          sdb4(q + float2(0.0, e), b, r) - sdb4(q - float2(0.0, e), b, r));
        return normalize(n + 1e-6);
    }
    float2 normalAt(float2 q, float2 b, float r, float e) {
        float2 n = float2(sdb(q + float2(e, 0.0), b, r) - sdb(q - float2(e, 0.0), b, r),
                          sdb(q + float2(0.0, e), b, r) - sdb(q - float2(0.0, e), b, r));
        return normalize(n + 1e-6);
    }
"""

/** The zone's shader: also drawn on a View's canvas by Keyboard's keys. */
internal const val ZONE_AGSL = """
    uniform float2 size;
    uniform float4 radii;
    uniform float flanks; // ignored since 2026-12-03 (no side light), still set by SMS and Keyboard
    uniform float2 origin;
    uniform float dpr;
    uniform float lens;
    uniform float dark;
    layout(color) uniform half4 ground;
    layout(color) uniform half4 tint;
    uniform float4 halo0;
    uniform float4 halo1;
    uniform float4 halo2;
    uniform float4 halo3;
    uniform float4 colour0;
    uniform float4 colour1;
    uniform float4 colour2;
    uniform float4 colour3;
""" + GLASS_COMMON + """
    half3 over(half3 c, float2 w, float4 h, float4 col) {
        float a = col.a * clamp(1.0 - length(w - h.xy) / max(h.z, 1.0), 0.0, 1.0);
        return mix(c, half3(col.rgb), half(a));
    }
    half3 ambient(float2 w) {
        half3 c = ground.rgb;
        c = over(c, w, halo0, colour0);
        c = over(c, w, halo1, colour1);
        c = over(c, w, halo2, colour2);
        c = over(c, w, halo3, colour3);
        return c;
    }
    half4 main(float2 p) {
        float2 b = size * 0.5;
        float2 q = p - b;
        float d = sdb4(q, b, radii);
        float2 n = normalAt4(q, b, radii, 1.5 * dpr);
        float depth = -d;
        float k = 1.0 - clamp(depth / min(min(b.x, b.y), 22.0 * dpr), 0.0, 1.0);
        k = k * k;
        float2 src = b + q * (1.0 - 0.05 * lens) - n * k * lens * 20.0 * dpr;
        half3 c = ambient(origin + src);
        c = mix(c, tint.rgb, tint.a);
        return half4(c, 1.0);
    }
"""
