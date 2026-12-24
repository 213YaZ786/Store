package com.yaz.store.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch

/**
 * How many of [itemCount] items are in, one after the other, as Material's FAB menu staggers its own: an Int
 * animated on the scheme's slow effects spring. It starts from 0 at its first composition: the items here are
 * composed when their menu opens.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButtonMenu.kt#FloatingActionButtonMenuItemColumn
 * not ported: FloatingActionButtonMenuItemColumn (platform: only its stagger, the rows are the caller's)
 * not ported: updateTarget (platform: a composable holds the count, started from none)
 * not ported: Layout (platform: the caller's own rows lay the items)
 */
@Composable
internal fun rememberVisibleCount(expanded: Boolean, itemCount: Int): Int {
    val slowEffects: FiniteAnimationSpec<Int> = MaterialTheme.motionScheme.slowEffectsSpec()
    val staggerAnimSpec =
        remember(slowEffects) {
            if (slowEffects is SpringSpec<Int>) {
                // Apply a small visibilityThreshold to the provided SpringSpec to avoid a delay in
                // the appearance of the last item when the list is populated.
                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButtonMenu.kt#FloatingActionButtonMenuItemColumn
                spring(
                    stiffness = slowEffects.stiffness,
                    dampingRatio = slowEffects.dampingRatio,
                    visibilityThreshold = 1,
                )
            } else {
                slowEffects
            }
        }
    var visibleCount by remember { mutableIntStateOf(0) }
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButtonMenu.kt#FloatingActionButtonMenuItemColumn
    val staggerAnim = remember { Animatable(0, Int.VectorConverter) }
    val target = if (expanded) itemCount else 0
    LaunchedEffect(target) {
        staggerAnim.animateTo(target, staggerAnimSpec) { visibleCount = value }
    }
    return visibleCount
}

/**
 * One item coming in once [visible]: it grows from [ShowHideTargetScale] about its centre on the fast spatial spring
 * and fades in on the fast effects spring. Drawing only: its size never changes, the rows do not move.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#FabVisibleNode
 * not ported: updateNode (platform: composables replace the node, its two runs are below)
 * not ported: measure (platform: an item keeps its size, rows never move)
 */
@Composable
internal fun Modifier.staggeredItem(visible: Boolean): Modifier {
    val scaleAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val alphaAnimationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#FabVisibleNode
    val scaleAnimatable = remember { Animatable(0f) }
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#FabVisibleNode
    val alphaAnimatable = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        launch { scaleAnimatable.animateTo(targetValue = if (visible) 1f else 0f, animationSpec = scaleAnimationSpec) }
        launch { alphaAnimatable.animateTo(targetValue = if (visible) 1f else 0f, animationSpec = alphaAnimationSpec) }
    }
    return graphicsLayer {
        alpha = alphaAnimatable.value.coerceIn(0f, 1f)
        transformOrigin = TransformOrigin.Center
        scaleX = lerp(ShowHideTargetScale, 1f, scaleAnimatable.value)
        scaleY = lerp(ShowHideTargetScale, 1f, scaleAnimatable.value)
    }
}

// FloatingActionButtonDefaults.ShowHideTargetScale (internal to material3).
// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#ShowHideTargetScale
private const val ShowHideTargetScale = 0.2f
