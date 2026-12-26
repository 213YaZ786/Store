package com.yaz.store.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yaz.store.R
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * Store's loading mark, the launcher icon in motion: while [running] the disc breathes and the storefront rocks a little on it,
 * and both rest otherwise. [progress] from 0 to 1 moves them as far as a gesture has gone.
 */
@Composable
fun LoadingMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    running: Boolean = true,
    progress: Float = 0f
) = LoadingMark(modifier = modifier, size = size, running = running, progress = { progress })

/**
 * The same mark with [progress] read in the draw phase (a pull's distanceFraction): a change redraws the mark without
 * recomposing. Dialer's mark drawn with Store's icon: a grey body multiplied by the theme's accent, its white rim over it, the
 * storefront on top in the handset's place, each of the icon's three layers cropped to the disc.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/LoadingMark.kt#LoadingMark
 * One time source for both ways, in place of Dialer's infinite transition: the clock continues from where it stands and a
 * gesture's progress glides from there, so the mark never jumps when [running] changes. One turn of the clock is LOOP_MILLIS,
 * one breath of the disc and two swings of the storefront, Dialer's own two for one.
 * Material's LoadingIndicator in its two forms, a progress read as a lambda and an Animatable remembered and driven in a
 * LaunchedEffect, read in the draw phase:
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/LoadingIndicator.kt#LoadingIndicatorImpl
 * The Animatable moved by animateTo in a coroutine, as androidx's sample:
 * https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation-core/samples/src/main/java/androidx/compose/animation/core/samples/AnimatableSamples.kt#AnimatableAnimateToGenericsType
 * not ported: AnimatableAnimateToGenericsType's tap detection and Offset (the target is the loop's time or the pull, not a touch)
 * not ported: LoadingIndicatorImpl's polygons, morph sequence, scale factor, container shape and semantics (Store draws its
 * storefront, which breathes), its spring and infiniteRepeatable (a frame loop advances one clock, so a pull glides from it)
 */
@Composable
fun LoadingMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    running: Boolean = true,
    progress: () -> Float
) {
    val body = ImageBitmap.imageResource(R.drawable.store_mark_body)
    val shine = ImageBitmap.imageResource(R.drawable.store_mark_shine)
    val front = ImageBitmap.imageResource(R.drawable.store_mark_front)
    // The theme's own colour, so the mark follows Material You by day and by night.
    val accent = MaterialTheme.colorScheme.primary
    val tint = remember(accent) { ColorFilter.tint(accent, BlendMode.Modulate) }

    val coercedProgress by rememberUpdatedState(progress)
    val clock = remember { Animatable(if (running) 0f else pullClock(coercedProgress())) }
    LaunchedEffect(running) {
        if (running) {
            // The infinite frame clock, as InfiniteTransition runs on: a test waiting for idle does not wait for it.
            var last = withInfiniteAnimationFrameMillis { it }
            while (true) {
                val now = withInfiniteAnimationFrameMillis { it }
                val next = clock.value + (now - last).toFloat() / LOOP_MILLIS
                clock.snapTo(if (next >= 1f) next - 1f else next)
                last = now
            }
        } else {
            // A gesture's progress is the clock's phase that swells the disc as far.
            snapshotFlow { pullClock(coercedProgress()) }.collectLatest { clock.animateTo(it, tween(90, easing = LinearEasing)) }
        }
    }

    // The clock is read while drawing, never in composition.
    Canvas(modifier.size(size)) {
        val t = clock.value
        val r = this.size.minDimension / 2f * DISC
        val breath = 1f + 0.035f * sin(2f * PI.toFloat() * t)
        val rock = 4f * sin(2f * PI.toFloat() * t * 2f)
        scale(breath) {
            layer(body, r, tint)
            layer(shine, r, null)
            rotate(rock) { layer(front, r, null) }
        }
    }
}

// https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/LoadingMark.kt#layer
private fun DrawScope.layer(image: ImageBitmap, r: Float, filter: ColorFilter?) {
    val side = (r * 2f).toInt()
    drawImage(
        image,
        dstOffset = IntOffset((center.x - r).toInt(), (center.y - r).toInt()),
        dstSize = IntSize(side, side),
        colorFilter = filter,
        filterQuality = FilterQuality.High
    )
}

/**
 * The clock's value whose breath swells the disc by [progress] (0 at rest, 1 fully): asin(p) / 2pi, the inverse of the
 * breath's curve on its rising quarter, as Frontr's pullClock inverts its dots' gathering.
 */
internal fun pullClock(progress: Float): Float = asin(progress.coerceIn(0f, 1f)) / (2f * PI.toFloat())

/** The disc's share of the mark. */
private const val DISC = 0.70f
internal const val LOOP_MILLIS = 1800
