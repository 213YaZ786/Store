package com.yaz.store.ui.component

import com.yaz.store.navigation.LocalReadableInset
import com.yaz.store.ui.glass.LocalGlassBackdrop
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.animation.core.tween
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

/**
 * The suite's long press menu for any held item, SMS's message menu made generic (ported from
 * https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/thread/MessageMenu.kt and
 * MenuPlacement.kt). The item lifts out of its place, crisp, over the screen blurred 24 dp under Kyant0's dim
 * (BlurBehind), and travels to the middle of the screen. Under it the actions are GlassMenu's grouped menu, the
 * dangerous ones last in a group of their own in the error colour ([HoldPalette]). Over it, if the caller gives
 * [reactions], a bar of emoji comes in one by one (StaggeredEntrance.kt). The whole block is centred both ways (Frontr point 66, the
 * user 2026-12-02: "il faut center horizontally et vertically toujours"). A tap outside or Back closes it, the item
 * travelling back to its place first.
 *
 * How a caller uses it: keep a `menuOpen` flag and the item's bounds, taken with
 * `Modifier.onGloballyPositioned { bounds = it.boundsInWindow() }`. A long press sets `menuOpen = true`. While it
 * is open the original is hidden with `Modifier.graphicsLayer { alpha = if (menuOpen) 0f else 1f }`, as SMS's
 * ThreadScreen.kt does at lines 1904 to 1969, and `if (menuOpen) HoldMenu(bounds, actions, { menuOpen = false }) { ... }`
 * is composed beside it. The lambda `held` draws the item again, at the size of [bounds], and HoldMenu lifts that
 * copy. The "+" after the reactions shows only when both [onMoreReactions] and [moreIcon] are given.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
@Composable
fun HoldMenu(
    bounds: Rect,
    actions: List<HoldAction>,
    onDismiss: () -> Unit,
    reactions: List<String>? = null,
    chosen: List<String> = emptyList(),
    onReact: (String) -> Unit = {},
    onMoreReactions: (() -> Unit)? = null,
    moreIcon: ImageVector? = null,
    held: @Composable () -> Unit
) {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val gap = with(density) { 10.dp.roundToPx() }
    val edge = with(density) { 12.dp.roundToPx() }
    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    var listSize by remember { mutableStateOf(IntSize.Zero) }
    // The pane's height with all its rows, reported by HoldPalette, whatever room it is given.
    var naturalPane by remember { mutableIntStateOf(0) }
    // The item's own window: the bounds are in its coordinates, the dialog's window may sit elsewhere.
    val host = LocalView.current
    val heldBounds = bounds
    // The item's lift (0 at rest, 1 lifted) and the veil and panes' fade. Closing runs the lift back to 0 while the
    // veil and panes fade, then calls onDismiss, so nothing drops in one frame
    // (Animatable.animateTo, https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation-core/samples/src/main/java/androidx/compose/animation/core/samples/AnimatableSamples.kt#AnimatableAnimateToGenericsType).
    val rise = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    // The item's way from its own place (0) to its centred one (1).
    val travel = remember { Animatable(0f) }
    // The lift and the travel on Material 3 Expressive's default spatial spring, both ways.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
    // not ported: expressive (platform: the app's theme supplies it)
    val defaultSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    var dialogWindow by remember { mutableStateOf<android.view.Window?>(null) }
    // [after] runs once the menu is gone: an action starts on an item that is back in place.
    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            // One progress, 250 ms accelerating (SystemUI's STANDARD_ACCELERATE, PathInterpolator(0.3, 0, 1, 1)),
            // fades the veil, the panes, the blur and the dim while the copy springs back; whichever ends last.
            // GlobalActionsDialogLite.startAnimation (isEnter false) then hides the window and dismisses at once.
            // https://github.com/LineageOS/android_frameworks_base/blob/lineage-24.0/packages/SystemUI/src/com/android/systemui/globalactions/GlobalActionsDialogLite.java#startAnimation
            val fading = launch { fade.animateTo(0f, tween(250, easing = CubicBezierEasing(0.3f, 0f, 1f, 1f))) }
            // The item travels back to its own place on the spring it came by, so the action starts on an item in place.
            val back = launch { travel.animateTo(0f, defaultSpatialSpec) }
            rise.animateTo(0f, defaultSpatialSpec)
            fading.join()
            back.join()
            // Hide the window, then dismiss: the original card shows in this same frame.
            dialogWindow?.decorView?.visibility = android.view.View.INVISIBLE
            onDismiss()
            after()
        }
    }
    // A window of its own over the screen, which the app blurs behind it, as PillMenu does (this kit's PillMenu.kt):
    // Dialog with usePlatformDefaultWidth = false and decorFitsSystemWindows = false, BlurBehind and
    // rememberCrossWindowBlur from ZoneDialog.kt.
    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        // The activity's own screen blurred 24 dp (Android 12 and later); below, BlurBehind gives a stronger dim, as PillMenu's.
        val blur = rememberCrossWindowBlur()
        val dialogView = LocalView.current
        LaunchedEffect(dialogView) { dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window }
        // Blur and dim rise with the lift and fall with the close, the window's own animations off.
        BlurBehind(
            radiusDp = 24,
            blur = blur,
            strength = { minOf(rise.value.coerceIn(0f, 1f), fade.value) },
            noWindowAnimation = true
        )
        // Where the dialog's window starts on the screen, against the item's: PillMenu maps the item's
        // bounds the same way (item = state.bounds.translate(-at), positionOnScreen).
        var origin by remember { mutableStateOf<Offset?>(null) }
        val bounds = origin?.let { at ->
            val hostAt = IntArray(2).also { host.getLocationOnScreen(it) }
            heldBounds.translate(Offset(hostAt[0].toFloat(), hostAt[1].toFloat()) - at)
        } ?: heldBounds
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin = it.positionOnScreen() }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { close() })
        ) {
            var window by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.fillMaxSize().onSizeChanged { window = it })
            // The reaction bar and the actions are centred in the readable column, which on a tablet is narrower than
            // the window: Alignment.CenterHorizontally aligns their width in the column's, (space - size) / 2 rounded,
            // the same in both directions. The item keeps its own x.
            // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/commonMain/kotlin/androidx/compose/ui/Alignment.kt#CenterHorizontally
            val columnInset = with(density) { LocalReadableInset.current.roundToPx() }
            val layoutDirection = LocalLayoutDirection.current
            fun xFor(width: Int): Int =
                columnInset + Alignment.CenterHorizontally.align(width, window.width - 2 * columnInset, layoutDirection)
            // The item itself, above the veil, lifted a little.
            LaunchedEffect(Unit) { rise.animateTo(1f, defaultSpatialSpec) }
            // Nothing is drawn until the window's origin and every size are measured: no frame at a guessed place.
            val ready = origin != null && window.width > 0 && listSize != IntSize.Zero &&
                (reactions == null || rowSize != IntSize.Zero)
            // Once measured, the item travels from its own place to its centred one, on defaultSpatialSpec.
            LaunchedEffect(ready) {
                if (ready && !closing) travel.animateTo(1f, defaultSpatialSpec)
            }
            // The room is the window less the system bars (WindowInsets.safeDrawing, Android's inset types,
            // https://developer.android.com/develop/ui/compose/system/insets) and the edge margin. The block (the
            // reactions bar, the lifted item, the gap and the groups) is centred in it, always, as
            // Alignment.CenterVertically aligns a size in a space. Taller than the room (the 200 % font, a tall item),
            // the three are stacked by priority: the reactions bar always whole, then the item, whole if it fits with
            // a first part of the pane, else clipped to a quarter of the window with a soft fade at the cut (Signal's
            // long press shows a clipped preview of a long message), then the pane takes the rest and its groups
            // scroll: the block then fills the room from its top.
            val bars = WindowInsets.safeDrawing
            val top = bars.getTop(density) + edge
            val bottomLimit = window.height - bars.getBottom(density) - edge
            val msgTop = bounds.top.roundToInt()
            val msgH = bounds.height.roundToInt()
            // The lift below (scale up to 1.05 around the centre, 4 dp up) draws the item beyond its bounds: graphicsLayer
            // changes only the drawing, never the layout (TransformOrigin.Center,
            // https://developer.android.com/develop/ui/compose/graphics/draw/modifiers). Its top edge rises by half the
            // growth plus 4 dp, its bottom edge drops by half the growth less 4 dp; the gaps are kept beyond those
            // edges, else a tall item at 200 % touches the reactions bar.
            val rise4 = with(density) { 4.dp.roundToPx() }
            // The lift's scale is capped so the copy is never wider than the window less a 16 dp gutter on each side:
            // a card as wide as the list lifts a little narrower instead, inside the gutter; its growth sets the gaps.
            val gutter = with(density) { 16.dp.toPx() }
            val liftScale = if (window.width > 0 && bounds.width > 0f) minOf(1.05f, (window.width - 2 * gutter) / bounds.width) else 1.05f
            val growth = (msgH * (liftScale - 1f) / 2f).roundToInt()
            val liftTop = growth + rise4
            val liftBottom = (growth - rise4).coerceAtLeast(0)
            // Lifted, the copy's edges are brought inside the gutter when they would cross it (a bubble near an edge),
            // the shift growing with the lift so the copy still starts exactly on the original.
            val liftedLeft = bounds.center.x - bounds.width * liftScale / 2f
            val liftedRight = bounds.center.x + bounds.width * liftScale / 2f
            val inward = (gutter - liftedLeft).coerceAtLeast(0f) - (liftedRight - (window.width - gutter)).coerceAtLeast(0f)
            // What goes above the item's lifted top: the reactions bar and its gap, or only the lift.
            val headH = if (reactions != null) rowSize.height + gap + liftTop else liftTop
            val total = bottomLimit - top
            val stacked = window.height > 0 && headH + msgH + liftBottom + gap + naturalPane > total
            val paneMin = minOf(naturalPane, with(density) { 220.dp.roundToPx() })
            val shownH = if (!stacked || total - headH - gap - liftBottom - msgH >= paneMin) msgH else minOf(msgH, window.height / 4)
            val paneRoom = total - headH - shownH - liftBottom - gap
            val stackH = headH + shownH + liftBottom + gap + minOf(naturalPane, paneRoom).coerceAtLeast(0)
            val stackTop = top + Alignment.CenterVertically.align(stackH, total).coerceAtLeast(0)
            val rowY = stackTop
            val msgY = stackTop + headH
            val listY = msgY + shownH + liftBottom + gap
            val paneMax = if (window.height <= 0) Dp.Unspecified else with(density) { paneRoom.coerceAtLeast(0).toDp() }
            // The item itself, above the veil, lifted a little; clipped with a fade when only part of it fits. It is
            // drawn from its own place to its centred one as [travel] goes from 0 to 1.
            val clipped = shownH < msgH
            Box(
                Modifier
                    .offset { IntOffset(bounds.left.roundToInt(), msgTop + ((msgY - msgTop) * travel.value).roundToInt()) }
                    // fixed size: the held item's own measured bounds, so the copy lands exactly on the original
                    .size(with(density) { bounds.width.toDp() }, with(density) { shownH.toDp() })
                    .graphicsLayer {
                        alpha = if (ready) 1f else 0f
                        val s = 1f + (liftScale - 1f) * rise.value
                        scaleX = s
                        scaleY = s
                        translationX = if (window.width > 0) inward * rise.value else 0f
                        translationY = -4.dp.toPx() * rise.value
                    }
                    // Cut short, the end fades out instead of ending on a hard line: the layer is drawn offscreen and a
                    // gradient from opaque to transparent is drawn over its last 48 dp with BlendMode.DstIn, the bottom
                    // edge of OuterTune's fadingEdge (GPL-3.0,
                    // https://github.com/OuterTune/OuterTune/blob/main/app/src/main/java/com/dd3boh/outertune/ui/utils/FadingEdge.kt),
                    // clipped to the bounds first (https://developer.android.com/develop/ui/compose/graphics/draw/modifiers).
                    .then(
                        if (clipped) {
                            Modifier
                                .clipToBounds()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startY = size.height - 48.dp.toPx(),
                                            endY = size.height
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                        } else Modifier
                    )
            ) {
                if (clipped) {
                    // fixed size: the item laid out at its whole measured bounds, then cut by the box above
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(with(density) { bounds.width.toDp() }, with(density) { msgH.toDp() })) { held() }
                } else held()
            }

            if (reactions != null) {
                ZoneSurface(
                    shape = CircleShape,
                    // Material's menu shadow, with glass off (a glass zone draws none, Suite U19).
                    shadowElevation = androidx.compose.material3.MenuDefaults.ShadowElevation,
                    modifier = Modifier
                        .offset { IntOffset(xFor(rowSize.width), rowY) }
                        .onSizeChanged { rowSize = it }
                        .graphicsLayer { alpha = if (ready) fade.value else 0f }
                        .popIn()
                ) {
                    Row(
                        Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // One after the other, as Material's FAB menu items (StaggeredEntrance.kt); the first one first,
                        // right to left too.
                        val visibleCount = rememberVisibleCount(true, reactions.size)
                        reactions.forEachIndexed { i, emoji ->
                            val on = emoji in chosen
                            Box(
                                Modifier
                                    // A 44 dp touch target at least, growing with its emoji at a large font (the 200 % font):
                                    // defaultMinSize applies the minimum only where the Row leaves the size free.
                                    // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/Size.kt#defaultMinSize
                                    .defaultMinSize(minWidth = ReactionCellMin, minHeight = ReactionCellMin)
                                    .staggeredItem(i < visibleCount)
                                    .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent, CircleShape)
                                    // The press is Android 12's sparkle ripple in a circle (SparklePress), never a square.
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = rememberSparklePress(CircleShape),
                                        onClickLabel = emoji
                                    ) {
                                        haptics.tick()
                                        onReact(emoji)
                                        close()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(emoji, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        // Any other emoji, from Android's picker: shown only when the caller gives both the action and its icon.
                        if (onMoreReactions != null && moreIcon != null) {
                            Box(
                                // The emoji's cell minimum, centred on the row as they grow.
                                Modifier.defaultMinSize(minWidth = ReactionCellMin, minHeight = ReactionCellMin).clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = rememberSparklePress(CircleShape),
                                    onClickLabel = "More reactions"
                                ) {
                                    haptics.tick()
                                    close(onMoreReactions)
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(moreIcon, contentDescription = "More reactions", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            HoldPalette(
                actions,
                { after -> close(after) },
                Modifier
                    .offset { IntOffset(xFor(listSize.width), listY) }
                    .onSizeChanged { listSize = it }
                    .graphicsLayer { alpha = if (ready) fade.value else 0f }
                    .popIn(),
                maxHeight = paneMax,
                onNatural = { naturalPane = it }
            )
        }
    }
}

/** One action of a held item's menu: its icon, its word, red when it takes something away. */
data class HoldAction(val icon: ImageVector, val label: String, val danger: Boolean = false, val run: () -> Unit)

/**
 * The actions as Material 3 Expressive's grouped menu, in this kit's glass: GlassMenu.kt's DropdownMenuGroup and
 * DropdownMenuItem, the groups spaced by GroupSpacing, each group's shape by its index and the count (MenuDefaults'
 * groupShape, GlassMenu's segmentedShape). Every action that takes nothing away in a first group, in the caller's
 * order; the dangerous ones in a last group of their own, word and icon in the error colour. The column is
 * GlassMenu's width, 280 dp at most, never wider than the window less 16 dp on each side; the whole column comes in
 * as Material's menu does ([popIn], in the caller's [modifier]), its rows with no entrance of their own. Taller than [maxHeight] (the
 * window less the system bars and the reactions bar, the 200 % font), the groups scroll and the column stays on
 * screen; shorter, nothing clips the groups' shadows.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuGroup
 * not ported: DropdownMenuGroup (GlassMenu.kt's own, called here with its index and count), the shapes, colours,
 * elevations and padding parameters (the glass group draws its own)
 */
@Composable
private fun HoldPalette(
    actions: List<HoldAction>,
    onClose: (after: () -> Unit) -> Unit,
    modifier: Modifier,
    maxHeight: Dp = Dp.Unspecified,
    onNatural: (Int) -> Unit = {}
) {
    val density = LocalDensity.current
    val width = minOf(HoldMenuWidth, (LocalConfiguration.current.screenWidthDp - 2 * 16).dp.coerceAtLeast(0.dp))
    val groups = listOf(actions.filterNot { it.danger }, actions.filter { it.danger }).filter { it.isNotEmpty() }
    // The groups' whole height, whatever room they are given; past [maxHeight] the column scrolls (Modifier.verticalScroll
    // under heightIn, as the tiles did), which clips.
    var natural by remember { mutableIntStateOf(0) }
    val scrolls = maxHeight.isSpecified && natural > with(density) { maxHeight.roundToPx() }
    val scrollState = rememberScrollState()
    // Over the dimmed screen in a window of its own the groups float on no backdrop, as GlassMenu provides it.
    CompositionLocalProvider(LocalGlassBackdrop provides null) {
        Column(
            modifier
                .widthIn(max = width)
                // Both cut edges fade while more waits beyond them, as ChoiceDialog's list does, never a hard clip.
                // https://raw.githubusercontent.com/android/snippets/main/compose/snippets/src/main/java/com/example/compose/snippets/graphics/GraphicsModifiersSnippets.kt#FadedEdgeBox
                .then(
                    if (scrolls) Modifier
                        .heightIn(max = maxHeight)
                        .softTopEdge({ 0.dp }, { if (scrollState.canScrollBackward) 1f else 0f })
                        .softBottomEdge({ 0.dp }, { if (scrollState.canScrollForward) 1f else 0f })
                        .verticalScroll(scrollState)
                    else Modifier
                )
        ) {
            Column(
                Modifier.onSizeChanged {
                    natural = it.height
                    onNatural(it.height)
                },
                verticalArrangement = Arrangement.spacedBy(GroupSpacing)
            ) {
                groups.forEachIndexed { index, group ->
                    DropdownMenuGroup(index = index, count = groups.size) {
                        group.forEach { action ->
                            val color = if (action.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            DropdownMenuItem(
                                text = action.label,
                                onClick = { onClose(action.run) },
                                color = color,
                                leadingIcon = {
                                    Icon(
                                        action.icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp),
                                        tint = if (action.danger) color else LocalContentColor.current
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

// GlassMenu.kt's MenuWidth (private there): the grouped menu's width.
private val HoldMenuWidth = 280.dp

// A reaction's cell at the least, the round 44 dp the bar's cells had; an emoji larger than it widens its cell.
private val ReactionCellMin = 44.dp

/**
 * The menu coming in, as Material's DropdownMenu does: from [ClosedScaleTarget] on the fast spatial spring, fading in
 * on the fast effects spring.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuContent
 * not ported: DropdownMenuContent (platform: only its motion, the glass panes are the caller's)
 * not ported: transformOrigin (platform: the menu is centred, not anchored to a button)
 * not ported: Surface, Column, verticalScroll, isInspecting (platform: the caller draws and scrolls its own panes)
 */
@Composable
internal fun Modifier.popIn(): Modifier {
    val motion = MaterialTheme.motionScheme
    // Menu open animation.
    val expandedState = remember { MutableTransitionState(false) }.apply { targetState = true }
    val transition = rememberTransition(expandedState, "DropDownMenu")
    val scaleAnimationSpec = motion.fastSpatialSpec<Float>()
    val alphaAnimationSpec = motion.fastEffectsSpec<Float>()
    val scale by
        transition.animateFloat(transitionSpec = { scaleAnimationSpec }) { expanded ->
            if (expanded) ExpandedScaleTarget else ClosedScaleTarget
        }
    val alpha by
        transition.animateFloat(transitionSpec = { alphaAnimationSpec }) { expanded ->
            if (expanded) ExpandedAlphaTarget else ClosedAlphaTarget
        }
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha.coerceIn(0f, 1f)
    }
}
