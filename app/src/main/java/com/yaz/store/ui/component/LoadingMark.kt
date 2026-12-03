package com.yaz.store.ui.component

// Ported from Files (YAZ/Files at HEAD, ui/component/LoadingMark.kt): the same signature, drawing the placeholder icon's storefront (Material
// Symbols "storefront", rounded, Apache License 2.0, https://github.com/google/material-design-icons, symbols/android/storefront; the path is
// that of marella/material-symbols svg/400/rounded/storefront-fill.svg, on a grid running from y -960 to 0) instead of Files' folder.
// Its clock is the readers' (Frontr's ui/component/LoadingMark.kt, LoadingMark, lines 85 to 104): one Animatable that a frame loop
// advances only while running, a pull's progress gliding the same clock, read only while drawing; nothing animates at rest.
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * Store's loading mark, the launcher icon in motion: the storefront breathes while [running], and rests otherwise.
 * [progress] from 0 to 1 swells it as far as a gesture has gone.
 */
@Composable
fun LoadingMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    running: Boolean = true,
    progress: Float = 0f
) = LoadingMark(modifier = modifier, size = size, running = running, progress = { progress })

/**
 * The same mark with [progress] read in the draw phase (a pull's distanceFraction): a change redraws the storefront without
 * recomposing. One time source for both ways: the clock continues from where it stands and a gesture's progress glides from
 * there, so the storefront never jumps when [running] changes. One turn of the clock is LOOP_MILLIS, one breath.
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
    // The scheme's accent, so the mark follows Material You by day and by night.
    val indicatorColor = MaterialTheme.colorScheme.primary
    val path = remember { PathParser().parsePathString(STOREFRONT).toPath() }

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
            // A gesture's progress is the clock's phase that swells the storefront as far.
            snapshotFlow { pullClock(coercedProgress()) }.collectLatest { clock.animateTo(it, tween(90, easing = LinearEasing)) }
        }
    }

    // The clock is read while drawing, never in composition.
    Canvas(modifier.size(size)) {
        val breath = 1f + BREATH * sin(2f * PI.toFloat() * clock.value)
        val scaleFactor = this.size.minDimension * PLATE / STORE_WIDTH * breath
        val middle = center
        withTransform({
            // The storefront's centre, (480, -480) on its grid, to the canvas centre.
            translate(middle.x, middle.y)
            scale(scaleFactor, scaleFactor, Offset.Zero)
            translate(-480f, 480f)
        }) {
            drawPath(path, indicatorColor)
        }
    }
}

/**
 * The clock's value whose breath swells the storefront by [progress] (0 at rest, 1 fully): asin(p) / 2pi, the inverse of the
 * breath's curve on its rising quarter, as Frontr's pullClock inverts its dots' gathering.
 */
internal fun pullClock(progress: Float): Float = asin(progress.coerceIn(0f, 1f)) / (2f * PI.toFloat())

/** Material Symbols "storefront", rounded, filled, on its grid (x 0 to 960, y -960 to 0). */
private const val STOREFRONT =
    "M179-120q-24 0-42-18t-18-42v-339q-28-24-37-59t2-70l43-135q8-27 28-42t46-15h553q28 0 49 15.5t29 41.5l44 135q11 35 1.5 70T840-519v339q0 24-18 42t-42 18H179Zm391-430q29 0 49-19t16-46l-25-165H510v165q0 26 17 45.5t43 19.5Zm-187 0q28 0 47.5-19t19.5-46v-165H350l-25 165q-4 26 14 45.5t44 19.5Zm-182 0q24 0 41.5-16.5T263-607l26-173H189l-46 146q-10 31 8 57.5t50 26.5Zm557 0q32 0 50.5-26t8.5-58l-46-146H671l26 173q3 24 20.5 40.5T758-550Z"

/** The storefront's width on its grid (80 to 880). */
private const val STORE_WIDTH = 800f
/** The storefront's share of the mark. */
private const val PLATE = 0.94f
private const val BREATH = 0.05f
internal const val LOOP_MILLIS = 1800
