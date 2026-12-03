package com.yaz.store.ui.component

// The pull to refresh of the readers (Frontr's ui/component/PullIndicator.kt, PullRevealBox, lines 112 to 153): Material's pull state and
// modifier, the app's own mark alone at 72 dp sliding down under the status bar, no disc, glass, shadow or surface; a haptic tick at the
// threshold.
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The pull to refresh that shows only the app's mark: LoadingMark at 72 dp, straight in the layer, no disc, glass, shadow or
 * blur. The list does not move: the mark slides down over it from under the status bar and lands just under the top line at
 * the threshold and while refreshing. Its alpha comes from the pull and is held at 1 while refreshing. The hand feels the
 * threshold: a crisp tick when the pull has gone far enough, a faint one if it is brought back short, only from the person's
 * own drag.
 * PullToRefreshBox's Box with Modifier.pullToRefresh, then content, then the indicator driven by state.distanceFraction:
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/pulltorefresh/PullToRefresh.kt#IndicatorBox
 * not ported: IndicatorBox's drawWithContent clipRect, shape, containerColor, background and shadowElevation (the mark has none)
 * not ported: IndicatorBox's SpinnerContainerSize (the mark's own 72 dp takes its place)
 * not ported: pullToRefresh (Material's own modifier is called, not copied)
 * not ported: Frontr's progress, count, countLabel and lastUpdated parameters (kept there for the other readers' callers only)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullRevealBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = rememberPullToRefreshState(),
    content: @Composable BoxScope.() -> Unit
) {
    val threshold = PullToRefreshDefaults.PositionalThreshold
    val haptics = rememberHaptics()
    val refreshing by rememberUpdatedState(isRefreshing)
    LaunchedEffect(state) {
        var reached = false
        snapshotFlow { (state.distanceFraction >= 1f) to (state.isAnimating || refreshing) }
            .collect { (over, settling) ->
                if (!settling && over != reached) haptics.threshold(over)
                reached = over
            }
    }
    // The mark is composed only while something of it is on screen: its motion never runs at rest.
    val markOn by remember { derivedStateOf { refreshing || state.distanceFraction > 0f } }
    Box(
        modifier.pullToRefresh(
            state = state,
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            threshold = threshold
        )
    ) {
        content()
        if (markOn) {
            PullMarkBox(
                distanceFraction = { state.distanceFraction },
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars)
            ) {
                LoadingMark(size = 72.dp, running = isRefreshing, progress = { state.distanceFraction.coerceIn(0f, 1f) })
            }
        }
    }
}

// The distance at which the mark's foot lands: Home's top line (64 dp, FloatingTop's 48 dp action and its 8 dp above and below),
// the mark's 72 dp and 4 dp of air, so at the threshold the mark sits just under the top line, over the first row.
internal val PullMaxDistance = 140.dp

// IndicatorBox of PullToRefresh.kt without its shape, background and elevation: the box places itself with a layer,
// translationY = distanceFraction * maxDistance - height, read in the layer and not in composition. The alpha comes from
// the pull (fraction * 2, clamped) and is 1 while refreshing.
@Composable
internal fun PullMarkBox(
    distanceFraction: () -> Float,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    maxDistance: Dp = PullMaxDistance,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .size(72.dp)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.placeWithLayer(
                        0,
                        0,
                        layerBlock = {
                            translationY = distanceFraction() * maxDistance.roundToPx() - size.height
                            alpha = if (isRefreshing) 1f else (distanceFraction() * 2f).coerceIn(0f, 1f)
                        }
                    )
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}
