package com.yaz.store.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * What a swipe does to an item; [removes] makes the item leave the way it was pushed. [confirmValueChange] true
 * confirms the item's dismissed value: it settles out at the side it was thrown to and stays there; false (the default)
 * brings it back to rest once [run] has run.
 */
class SwipeAction(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean = false,
    val removes: Boolean = danger,
    val confirmValueChange: () -> Boolean = { false },
    val run: () -> Unit
)

/**
 * Where a swiped item rests, as Material's SwipeToDismissBoxValue: dismissed towards the end, towards the start, or at
 * rest.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SwipeToDismissBox.kt#SwipeToDismissBoxValue
 */
private enum class SwipeToDismissBoxValue { StartToEnd, EndToStart, Settled }

/**
 * An item of a list that a swipe acts on, as SMS's conversations: it follows
 * the finger, the action it uncovers grows under it, past a point the action
 * lights with a tick, and letting go runs it. [start] is uncovered by a swipe
 * towards the end, [end] by a swipe towards the start; null leaves that side
 * still. The item keeps its own taps and long press.
 */
@Composable
fun SwipeRow(start: SwipeAction?, end: SwipeAction?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    val reach = with(LocalDensity.current) { 88.dp.toPx() }
    // The item's slides read the theme's motion scheme (MotionScheme.expressive() in every app's theme): the fling out on its
    // fastSpatialSpec, the return to rest on its defaultSpatialSpec.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
    // not ported: MotionScheme's standard() and slow specs (the theme is expressive; nothing here is slow); the effects specs (the
    // action's alpha follows the finger, not a spec)
    val motionScheme = MaterialTheme.motionScheme
    fun sideOf(x: Float) = if (x < 0f) end else start
    // Material's settle: an item whose removing action confirms its value settles at the dismissed value, at the side it
    // was thrown to, and stays there; the gestures are off while it is not settled at rest, and its action runs once it
    // has settled (onDismiss). Its anchors follow the item's width (draggableAnchors: StartToEnd at width, EndToStart at
    // -width), so a dismissed item stays out when its width changes.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SwipeToDismissBox.kt#SwipeToDismissBox
    // The drag and its threshold are the kit's own above; the action's icon and label are drawn by SwipeRow.
    // not ported: anchoredDraggable and its flingBehavior, backgroundContent's Row (in ui/component/SwipeRow.kt#SwipeRow)
    // not ported: the deprecated SwipeToDismissBox without onDismiss (platform: binary compatibility only, nothing to call)
    var settledValue by remember { mutableStateOf(SwipeToDismissBoxValue.Settled) }
    // The direction in which the item has been or is being dismissed, from its offset, as SwipeToDismissBoxState's.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SwipeToDismissBox.kt#dismissDirection
    fun dismissDirection() = when {
        pull.value == 0f || pull.value.isNaN() -> SwipeToDismissBoxValue.Settled
        pull.value > 0f -> SwipeToDismissBoxValue.StartToEnd
        else -> SwipeToDismissBoxValue.EndToStart
    }
    // SwipeToDismissBox's onDismiss: the action of the side the item was dismissed to runs.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SwipeToDismissBox.kt#SwipeToDismissBox
    fun onDismiss(direction: SwipeToDismissBoxValue) = (if (direction == SwipeToDismissBoxValue.EndToStart) end else start)?.run?.invoke()
    val enabled = settledValue == SwipeToDismissBoxValue.Settled
    LaunchedEffect(settledValue) {
        // Only call when the item is settled in a dismissed direction.
        if (settledValue != SwipeToDismissBoxValue.Settled) onDismiss(dismissDirection())
    }
    Box(modifier.pointerInput(start, end, motionScheme, enabled) {
        if (!enabled) return@pointerInput
        detectHorizontalDragGestures(
            onDragEnd = {
                val action = sideOf(pull.value)
                val fire = armed && action != null
                armed = false
                scope.launch {
                    if (fire && action!!.removes) {
                        val targetValue = if (pull.value < 0f) SwipeToDismissBoxValue.EndToStart else SwipeToDismissBoxValue.StartToEnd
                        val confirmed = action.confirmValueChange()
                        val width = size.width.toFloat()
                        pull.animateTo(if (targetValue == SwipeToDismissBoxValue.EndToStart) -width else width, motionScheme.fastSpatialSpec())
                        if (confirmed) {
                            settledValue = targetValue
                        } else {
                            action.run()
                            pull.snapTo(0f)
                        }
                    } else {
                        if (fire) action!!.run()
                        pull.animateTo(0f, motionScheme.defaultSpatialSpec())
                    }
                }
            },
            onDragCancel = {
                armed = false
                scope.launch { pull.animateTo(0f, motionScheme.defaultSpatialSpec()) }
            },
            onHorizontalDrag = { change, dx ->
                val beyond = kotlin.math.abs(pull.value) > reach
                val next = (pull.value + dx * (if (beyond) 0.35f else 1f)).coerceIn(if (end == null) 0f else -reach * 1.6f, if (start == null) 0f else reach * 1.6f)
                scope.launch { pull.snapTo(next) }
                val now = kotlin.math.abs(next) >= reach && sideOf(next) != null
                if (now != armed) {
                    armed = now
                    haptics.threshold(now)
                }
                change.consume()
            }
        )
    }) {
        val side = sideOf(pull.value)
        if (pull.value != 0f && side != null) {
            val tint = when {
                !armed -> MaterialTheme.colorScheme.onSurfaceVariant
                side.danger -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(if (pull.value < 0f) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 20.dp)
                    .graphicsLayer {
                        val shown = (kotlin.math.abs(pull.value) / reach).coerceIn(0f, 1f)
                        alpha = shown
                        scaleX = 0.7f + 0.3f * shown
                        scaleY = 0.7f + 0.3f * shown
                    }
            ) {
                Icon(side.icon, contentDescription = null, tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(side.label, style = MaterialTheme.typography.labelLarge, color = tint)
            }
        }
        // A dismissed item sits on its anchor, the item's width away (draggableAnchors), even when that width changes.
        Box(Modifier.graphicsLayer {
            val width = size.width
            translationX = when (settledValue) {
                SwipeToDismissBoxValue.StartToEnd -> width
                SwipeToDismissBoxValue.EndToStart -> -width
                SwipeToDismissBoxValue.Settled -> pull.value
            }
        }) { content() }
    }
}
