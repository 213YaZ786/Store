package com.yaz.store.feature.home

// The Update button (Updates rows, Update all, the app page): red glass with a slow glint across it. Sources:
// - the red glass is Dialer's coloured answer and hang up buttons (our own code, MIT, https://github.com/213YaZ786/Dialer,
//   app/src/main/java/com/yaz/dialer/feature/call/IncomingChoice.kt, rememberTinted): the same GlassLook copy with zoneTint and floatTint set,
//   never a change to the shared shader; the tint is the theme's error colour at 0.66, as Dialer's deep glass;
// - the glint is the front of Dialer's hang up wave (this app's copies of the panes kit, ui/component/GlassWave.kt, drawGlassWave): a soft
//   band (no hairline, Suite U19) and Android 12's sparkles in a band along the front (ui/component/SparkleRipple.kt, AOSP's RippleShader),
//   here from a point left of the button, so the front crosses it once and leaves; no wash behind it;
// - it runs only while the button is on screen and the app is resumed: Modifier.onVisibilityChanged
//   (https://developer.android.com/reference/kotlin/androidx/compose/ui/layout/package-summary#(androidx.compose.ui.Modifier).onVisibilityChanged(kotlin.Long,kotlin.Float,androidx.compose.ui.layout.RootCoordinates,kotlin.Function1))
//   and Lifecycle.currentStateAsState (https://developer.android.com/reference/kotlin/androidx/lifecycle/compose/package-summary#(androidx.lifecycle.Lifecycle).currentStateAsState()).
// - "More", the small link just before the button of an update row: iOS App Store's "more" beside its Update button.
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.yaz.store.R
import com.yaz.store.ui.component.BoldButton
import com.yaz.store.ui.component.ReadableMinSize
import com.yaz.store.ui.component.SparkleRipple
import com.yaz.store.ui.component.sinkClickable
import com.yaz.store.ui.glass.GlassLook
import com.yaz.store.ui.glass.LocalGlass
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * The button of an update: red glass, shining. Without glass, Material's filled Button in error and onError. Its shape is the kit's
 * pill (ButtonDefaults.outlinedShape), the glass, glint and wave drawn on that shape.
 */
@Composable
internal fun UpdateButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    // The kit's default pill, as every button (BoldButton's ButtonDefaults.outlinedShape).
    shape: Shape = ButtonDefaults.outlinedShape,
    // The label's style when the button is not at Material's default size (Home's rows use the Medium size, titleMedium).
    labelStyle: TextStyle? = null
) {
    val glass = LocalGlass.current
    if (glass == null) {
        // Glass off: Material's filled Button in the scheme's error and onError (the kit's BoldButton given its colors).
        val colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
        BoldButton(onClick = onClick, modifier = modifier, filled = true, shape = shape, colors = colors) {
            UpdateLabel(label, MaterialTheme.colorScheme.onError, labelStyle)
        }
        return
    }
    // The theme's error colour; by night its deep container, since the night's error is a pale pink that does not read as red glass.
    val scheme = MaterialTheme.colorScheme
    val red = if (glass.dark) scheme.errorContainer else scheme.error
    val onRed = if (glass.dark) scheme.onErrorContainer else scheme.onError
    val tinted = remember(glass, red) { tintedLook(glass, red.copy(alpha = if (glass.dark) 0.85f else 0.66f)) }
    val progress = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val shining = visible && resumed
    // One pass every few seconds, slow; nothing runs while the button is off screen or the app is not in front.
    // The front moves: the theme's slow spatial spring (Material 3 Expressive's MotionScheme).
    val glintSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(shining) {
        progress.snapTo(0f)
        if (!shining) return@LaunchedEffect
        delay(600)
        while (true) {
            progress.snapTo(0f)
            progress.animateTo(1f, glintSpec)
            delay(3200)
        }
    }
    val sparkle = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SparkleRipple() else null }
    CompositionLocalProvider(LocalGlass provides tinted) {
        BoldButton(
            onClick = onClick,
            shape = shape,
            // A filled kind in red glass: no outline (the kit's border goes on unfilled buttons only).
            border = null,
            modifier = modifier
                .onVisibilityChanged(minDurationMs = 0L, minFractionVisible = 0.1f) { visible = it }
                .drawWithContent {
                    drawContent()
                    val p = progress.value
                    if (p > 0f && p < 1f) {
                        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithContent)) }
                        clipPath(path) { drawGlint(sparkle, p) }
                    }
                }
        ) { UpdateLabel(label, onRed, labelStyle) }
    }
}

/**
 * The label wraps between words. Beside another button (a [TwoActions] pair) it is drawn at the one size the pair
 * computed ([LocalGroupFontSize]); alone, a single word still too wide for the button shrinks as the last resort:
 * Compose's TextAutoSize.StepBased (https://developer.android.com/develop/ui/compose/text/autosize), as SMS's PersonActionTile.
 */
@Composable
private fun UpdateLabel(label: String, color: Color, style: TextStyle?) {
    val group = LocalGroupFontSize.current
    if (group.isSpecified) {
        Text(label, color = color, textAlign = TextAlign.Center, fontSize = group)
        return
    }
    val textStyle = style ?: LocalTextStyle.current
    val size = style?.fontSize ?: MaterialTheme.typography.labelLarge.fontSize
    Text(
        label,
        style = textStyle,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = ReadableMinSize, maxFontSize = size, stepSize = 0.5.sp)
    )
}

/** The size a [TwoActions] pair computed for both labels; unspecified outside a pair. */
internal val LocalGroupFontSize = compositionLocalOf { TextUnit.Unspecified }

/** The label of a button of a [TwoActions] pair: wraps between words, at the pair's one size. */
@Composable
internal fun GroupLabel(text: String) {
    Text(text, textAlign = TextAlign.Center, fontSize = LocalGroupFontSize.current)
}

/**
 * One text size for all the labels of a group, computed once: the largest size from the style's down to [min], in
 * 0.5 sp steps, at which the longest word of every label fits [textWidth]; the labels are then drawn at that size,
 * wrapping between words, so no two read in two sizes (Material's type scale; Apple's Dynamic Type). The ladder is
 * Compose's TextAutoSize.StepBased, asked of the whole group at once
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/AutoSize.kt),
 * the fit measured with TextMeasurer (https://developer.android.com/develop/ui/compose/text/measure-text-layout) as
 * SMS's rememberGroupLabelSize does (https://github.com/213YaZ786/SMS, ui/component/GroupLabelSize.kt).
 */
@Composable
internal fun rememberGroupFontSize(labels: List<String>, style: TextStyle, textWidth: Dp, min: TextUnit = ReadableMinSize): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, textWidth, min, density) {
        val max = style.fontSize
        val words = labels.flatMap { it.split(' ', '\n') }.filter { it.isNotEmpty() }.distinct()
        if (!max.isSp || max.value <= min.value || words.isEmpty() || textWidth.value <= 0f) return@remember max
        val limit = with(density) { textWidth.toPx() }
        var size = max.value
        while (size > min.value) {
            val sized = style.copy(fontSize = size.sp)
            if (words.all { measurer.measure(it, sized, softWrap = false, maxLines = 1).size.width <= limit }) return@remember size.sp
            size -= 0.5f
        }
        min
    }
}

/** Dialer's rememberTinted without the remember: the same glass as [look], tinted with [tint] instead of the zone's own fill. */
private fun tintedLook(look: GlassLook, tint: Color) =
    GlassLook(look.dark, look.ground, look.halos, zoneTint = tint, floatTint = tint, accentTint = look.accentTint)

/**
 * The front of Dialer's wave (drawGlassWave) from a point left of the button, at [progress] (0 to 1): a soft band of white and the
 * sparkles in a band along it, no bright hairline (Suite U19, 2026-12-03). Fades out as it leaves.
 */
private fun DrawScope.drawGlint(sparkle: SparkleRipple?, progress: Float) {
    val origin = Offset(-size.height, size.height / 2f)
    val far = hypot(size.width - origin.x, size.height / 2f)
    val radius = far * progress
    if (radius < 1f) return
    val alpha = 1f - progress * progress * progress
    drawCircle(Color.White.copy(alpha = 0.26f * alpha), radius, origin, style = Stroke(width = 20.dp.toPx()))
    if (sparkle != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        // The shader's ring sits at maxRadius x its progress, so it follows the front up to where its sparkles fade (GlassWave's span).
        sparkle.update(
            centre = origin,
            area = size,
            maxRadius = far / SPARKLE_SPAN,
            progress = progress * SPARKLE_SPAN,
            noisePhase = (SystemClock.uptimeMillis() % 100_000) * SparkleRipple.PHASE_PER_MS,
            color = Color.Transparent,
            sparkle = Color.White.copy(alpha = alpha)
        )
        val band = Path().apply {
            fillType = PathFillType.EvenOdd
            addOval(Rect(origin, radius + 8.dp.toPx()))
            addOval(Rect(origin, (radius - 22.dp.toPx()).coerceAtLeast(0f)))
        }
        clipPath(band) { drawRect(ShaderBrush(sparkle.shader)) }
    }
}

private const val SPARKLE_SPAN = 0.47f
