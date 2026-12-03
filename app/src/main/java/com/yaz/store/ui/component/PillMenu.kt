package com.yaz.store.ui.component

import com.yaz.store.ui.glass.LocalGlassBackdrop
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The long press menu of every list, as iOS's context menu: the item held
 * lifts out of its place over the screen blurred 24 dp under Kyant0's dim
 * (BlurBehind) and travels to the middle of the screen; under it the actions
 * are GlassMenu's grouped menu, each icon before its name, the dangerous ones
 * last in a group of their own in the error colour. The item and the groups
 * are one block centred both ways (Frontr point 66, the user 2026-12-02); a
 * tall item is not lifted and the groups open alone in the middle. Each action
 * answers with its own small motion before it acts; a tap beside the groups or
 * Back closes it.
 *
 * The line puts [tracker] on its outer box (it records the item to lift),
 * calls [open] on a long press, and places [PillMenu] inside that box.
 * [pressAt] is still recorded for the callers that read or set it.
 */
@Stable
class PillMenuState internal constructor(private val haptics: Haptics) {
    internal var pressAt by mutableStateOf(Offset.Zero)
    internal var shown by mutableStateOf(false)
    internal var bounds = Rect.Zero
    internal var picture: GraphicsLayer? = null

    val tracker: Modifier = Modifier
        .pointerInput(Unit) {
            awaitEachGesture {
                pressAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
            }
        }
        .onGloballyPositioned { bounds = Rect(it.positionOnScreen(), it.size.let { s -> androidx.compose.ui.geometry.Size(s.width.toFloat(), s.height.toFloat()) }) }
        .drawWithCache {
            val layer = obtainGraphicsLayer()
            picture = layer
            onDrawWithContent {
                layer.record { this@onDrawWithContent.drawContent() }
                drawLayer(layer)
            }
        }

    fun open() {
        haptics.firm()
        shown = true
    }

    fun close() {
        shown = false
    }
}

@Composable
fun rememberPillMenu(): PillMenuState {
    val haptics = rememberHaptics()
    return remember { PillMenuState(haptics) }
}

enum class PillMotion { DROP, WIGGLE, BOUNCE }

/** One action of the menu; [danger] writes it in the error colour (delete, block). */
data class PillItem(
    val icon: ImageVector,
    val label: String,
    val motion: PillMotion,
    val tint: Color? = null,
    val danger: Boolean = false,
    val action: () -> Unit
)

/** [columns] is kept for the callers of the older menu: the actions are one list now. */
@Composable
fun PillMenu(state: PillMenuState, items: List<PillItem>, @Suppress("UNUSED_PARAMETER") columns: Int = 1) {
    if (!state.shown) return
    Dialog(
        onDismissRequest = state::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        // The activity's own screen blurred 24 dp (Android 12 and later); below, a stronger dim, as ZoneDialog's.
        val blur = rememberCrossWindowBlur()
        BlurBehind(radiusDp = 24, blur = blur)
        val density = LocalDensity.current
        val lift = remember { Animatable(0f) }
        val pane = remember { Animatable(0f) }
        // The picture's way from the item's own place (0) to its centred one (1), on Material 3 Expressive's default
        // spatial spring, the defaultSpatialSpec of MotionScheme.expressive().
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
        val travel = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            launch { lift.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f)) }
            launch { travel.animateTo(1f, spring(SpringDefaultSpatialDamping, SpringDefaultSpatialStiffness)) }
            pane.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f))
        }
        var origin by remember { mutableStateOf<Offset?>(null) }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin = it.positionOnScreen() }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = state::close)
        ) {
            val at = origin ?: return@BoxWithConstraints
            val screenW = constraints.maxWidth.toFloat()
            val screenH = constraints.maxHeight.toFloat()
            val margin = with(density) { 12.dp.toPx() }
            val item = state.bounds.translate(-at)
            val gap = with(density) { 10.dp.toPx() }
            // A tall item (a long message) is not lifted: the pane opens alone, centred both ways.
            val lifted = state.picture != null && item.height < screenH * 0.45f && item.width > 0f
            // The actions as Material 3 Expressive's grouped menu in this kit's glass (GlassMenu.kt's DropdownMenuGroup,
            // spaced by GroupSpacing, each group's shape by its index and the count): every action that takes nothing away
            // in a first group, in the caller's order, the dangerous ones in a last group of their own, in the error colour.
            // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuGroup
            // not ported: DropdownMenuGroup (GlassMenu.kt's own, called with its index and count), the shapes, colours,
            // elevations and padding parameters (the glass group draws its own)
            val groups = listOf(items.filterNot { it.danger }, items.filter { it.danger }).filter { it.isNotEmpty() }
            // The pane is measured, not computed from a row count: its rows grow with their labels (another
            // language, the 200 % font), so its height and width come from them. Width: at least 260 dp, the
            // widest label's one line width when that is more, never past the screen less its margins; height
            // up to 60 % of the screen and never more than the picture leaves, then the list scrolls. A custom
            // Layout places the picture and the pane once measured, as Compose's custom layouts recipe does
            // (https://developer.android.com/develop/ui/compose/layouts/custom): the picture, the gap and the pane
            // are one block centred in the screen less its margins, as Alignment.CenterVertically aligns a size in a
            // space, the pane centred across the screen as Alignment.CenterHorizontally does; the picture keeps its x.
            // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Alignment.kt#CenterHorizontally
            Layout(
                content = {
                    // The item lifted: its picture, drawn again at the item's size.
                    if (lifted) {
                        val picture = state.picture!!
                        Box(
                            Modifier
                                .graphicsLayer {
                                    val s = 1f + 0.035f * lift.value
                                    scaleX = s
                                    scaleY = s
                                }
                                .drawWithCache { onDrawBehind { drawLayer(picture) } }
                        )
                    }
                    // Over the dimmed screen in a window of its own the groups float on no backdrop, as GlassMenu provides it.
                    CompositionLocalProvider(LocalGlassBackdrop provides null) {
                        Column(
                            Modifier
                                .graphicsLayer {
                                    val v = pane.value
                                    alpha = v.coerceIn(0f, 1f)
                                    scaleX = 0.6f + 0.4f * v
                                    scaleY = 0.6f + 0.4f * v
                                    // It grows from its top centre under the picture, from its centre when alone.
                                    transformOrigin = TransformOrigin(0.5f, if (lifted) 0f else 0.5f)
                                }
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                                .verticalScroll(rememberScrollState())
                                // Room inside the scroll's clip for the groups' shadows, above the first and under the last.
                                .padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(GroupSpacing)
                        ) {
                            groups.forEachIndexed { index, group ->
                                DropdownMenuGroup(index = index, count = groups.size) {
                                    group.forEach { entry ->
                                        PillRow(entry) {
                                            state.close()
                                            entry.action()
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) { measurables, outer ->
                // Measured then placed as the custom layouts recipe's MyBasicColumn: each measurable measured once
                // with its constraints, then placed in layout(width, height); the block centred with Alignment's own
                // align, the vertical space being the screen less its margins.
                // https://developer.android.com/develop/ui/compose/layouts/custom
                // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Alignment.kt#CenterVertically
                val box = measurables.last()
                val maxW = (screenW - 2 * margin).toInt().coerceAtLeast(0)
                val minW = PANE_WIDTH.roundToPx().coerceAtMost(maxW)
                val contentW = box.maxIntrinsicWidth(Constraints.Infinity)
                val paneW = contentW.coerceIn(minW, maxW)
                val itemW = item.width.roundToInt()
                val itemH = item.height.roundToInt()
                val space = (screenH - 2 * margin).roundToInt().coerceAtLeast(0)
                val head = if (lifted) itemH + gap.roundToInt() else 0
                val maxHeight = minOf((screenH * 0.6f).toInt(), space - head).coerceAtLeast(0)
                val placeable = box.measure(Constraints(minWidth = paneW, maxWidth = paneW, maxHeight = maxHeight))
                val picture = if (lifted) measurables.first().measure(Constraints.fixed(itemW, itemH)) else null
                val blockTop = margin.roundToInt() + Alignment.CenterVertically.align(head + placeable.height, space).coerceAtLeast(0)
                val paneX = Alignment.CenterHorizontally.align(paneW, outer.maxWidth, layoutDirection)
                val paneY = blockTop + head
                layout(outer.maxWidth, outer.maxHeight) {
                    // The picture from the item's own place to the block's top as [travel] goes from 0 to 1.
                    val itemY = item.top.roundToInt()
                    picture?.place(item.left.roundToInt(), itemY + ((blockTop - itemY) * travel.value).roundToInt())
                    placeable.place(paneX, paneY)
                }
            }
        }
    }
}

/** An item's motion: plays it, then runs the action once. */
@Stable
private class PillPlay(private val scope: kotlinx.coroutines.CoroutineScope) {
    val drop = Animatable(0f)
    val turn = Animatable(0f)
    private var busy = false

    fun run(motion: PillMotion, onDone: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            when (motion) {
                PillMotion.DROP -> drop.animateTo(1f, tween(180))
                PillMotion.WIGGLE -> {
                    turn.animateTo(-20f, tween(70))
                    turn.animateTo(20f, tween(110))
                    turn.animateTo(0f, tween(70))
                }
                PillMotion.BOUNCE -> {
                    drop.animateTo(0.6f, tween(110))
                    drop.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
                }
            }
            onDone()
        }
    }
}

/**
 * A row of a group: GlassMenu.kt's DropdownMenuItemContent (the whole row the tap target, 48 dp at least, 16 dp from the
 * sides, 12 dp above and below), its icon first, then its name, as DropdownMenuItem lays a leadingIcon and its text;
 * the action's motion plays on the icon, then it runs. Icon and name are one group centred in the row (the row's
 * default arrangement), the name weighted with fill = false and centred. It wraps between words (a longer language,
 * the 200 % font) and a single word too wide for the row shrinks last (TextAutoSize.StepBased,
 * https://developer.android.com/develop/ui/compose/text/autosize).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuGroup
 */
@Composable
private fun PillRow(item: PillItem, onDone: () -> Unit) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val play = remember { PillPlay(scope) }
    val ink = if (item.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItemContent(
        selected = false,
        interaction = Modifier.clickable(
            role = Role.Button,
            onClick = {
                haptics.tick()
                play.run(item.motion, onDone)
            }
        )
    ) {
        Icon(
            item.icon,
            contentDescription = null,
            tint = if (item.danger) ink else item.tint ?: ink,
            modifier = Modifier.size(24.dp).graphicsLayer {
                translationY = play.drop.value * 10.dp.toPx()
                rotationZ = play.turn.value
                if (item.motion == PillMotion.DROP) alpha = 1f - play.drop.value * 0.8f
            }
        )
        val style = MaterialTheme.typography.bodyLarge
        BasicText(
            item.label,
            style = style.copy(color = ink, textAlign = TextAlign.Center),
            autoSize = TextAutoSize.StepBased(minFontSize = ReadableMinSize, maxFontSize = style.fontSize, stepSize = 0.5.sp),
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

private val PANE_WIDTH = 260.dp

// Material 3 Expressive's default spatial spring, the tokens MotionScheme.expressive() builds its defaultSpatialSpec from
// (ExpressiveMotionTokens is internal to material3).
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ExpressiveMotionTokens.kt#SpringDefaultSpatialDamping
private const val SpringDefaultSpatialDamping = 0.8f
private const val SpringDefaultSpatialStiffness = 380.0f
