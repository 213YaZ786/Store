package com.yaz.store.ui.component

import com.yaz.store.ui.glass.LocalGlassBackdrop
import android.view.Gravity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The long press menu of every list, as iOS's context menu: the item held
 * lifts out of its place over the screen blurred 24 dp under Kyant0's dim
 * (BlurBehind) and travels to the middle of the screen; under it the actions
 * are GlassMenu's grouped menu, each icon before its name, the dangerous ones
 * last in a group of their own in the error colour. The item and the groups
 * are one block centred both ways (Frontr point 66, the user 2026-12-02); a
 * tall item is not lifted and the groups open alone in the middle. Each action
 * runs in its tap, its own small motion playing while the menu leaves (the
 * entrance read backwards); a tap beside the groups or Back closes it.
 *
 * The line puts [tracker] on its outer box (it records the item to lift),
 * calls [open] on a long press, and places [PillMenu] inside that box.
 * [pressAt] is still recorded for the callers that read or set it.
 *
 * Placed beside its item ([PillPlacement.BESIDE], a home screen's menu), the
 * groups open about the icon the line marks with [iconBounds], else about the
 * whole item, or about a press given to open(x, y) (the wallpaper's touch).
 */
@Stable
class PillMenuState internal constructor(private val haptics: Haptics) {
    internal var pressAt by mutableStateOf(Offset.Zero)
    internal var shown by mutableStateOf(false)
    // Compose state, so the lifted copy follows the item when it moves (point 168).
    internal var bounds by mutableStateOf(Rect.Zero)
    // The veil's last strength (blur and dim, 0 to 1), the lift's and the exit's fade together.
    internal var veil = 0f
    internal var picture: GraphicsLayer? = null
    // The icon [iconBounds] marks, on the screen; its place in the item at the finger's down, before the press sinks the item; the icon the
    // menu opens about and the press it opens at (in the item's own coordinates), both fixed when it opens.
    internal var icon: Rect? = null
    private var iconAtPress: Rect? = null
    internal var iconTarget: Rect? = null
    internal var touch: Offset? = null

    val tracker: Modifier = Modifier
        .pointerInput(Unit) {
            awaitEachGesture {
                pressAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                iconAtPress = icon?.translate(-bounds.topLeft)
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

    /** On the item's icon: a menu placed beside its item opens about it (PopupContainerWithArrow.getTargetObjectLocation's icon). */
    val iconBounds: Modifier = Modifier.onGloballyPositioned { icon = Rect(it.positionOnScreen(), it.size.toSize()) }

    /** Opens the menu; [haptic] false when the press gave its own already (a menu filled before it shows opens once its rows are known). */
    fun open(haptic: Boolean = true) {
        if (haptic) haptics.firm()
        touch = null
        iconTarget = iconAtPress?.translate(bounds.topLeft) ?: icon
        leaving = false
        shown = true
    }

    /**
     * Opens the menu at a press, [x] and [y] in the item's own coordinates, as Launcher.showDefaultOptions(x, y) opens the wallpaper's; a
     * negative one (a key, TalkBack: no place) opens it about the middle of the screen. Placed beside its item only.
     */
    fun open(x: Float, y: Float, haptic: Boolean = true) {
        if (haptic) haptics.firm()
        touch = Offset(x, y)
        iconTarget = null
        leaving = false
        shown = true
    }

    // The menu leaving, as AnimatedVisibility keeps its content composed while its exit runs (MutableTransitionState's
    // currentState stays true until the exit is idle): [shown] stays true while the exit plays (the entrance read backwards), so the
    // rows a caller computes from [shown] stay as they are until it is gone; a second close while it leaves does nothing.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimatedVisibility.kt#AnimatedVisibility
    // not ported: AnimatedVisibility's transitions and scopes (platform: the menu animates its own Animatable values, read in place)
    internal var leaving by mutableStateOf(false)

    /** Closes the menu: it plays its exit, then leaves; the callers' rows stay drawn until then. */
    fun close() {
        if (shown) leaving = true
    }

    /** The exit idle: the menu leaves the composition (AnimatedVisibility's currentState turned false). */
    internal fun gone() {
        leaving = false
        shown = false
    }
}

@Composable
fun rememberPillMenu(): PillMenuState {
    val haptics = rememberHaptics()
    return remember { PillMenuState(haptics) }
}

enum class PillMotion { DROP, WIGGLE, BOUNCE }

/**
 * One row of the menu; [danger] writes it in the error colour (delete, block). [selected] null: an action, as DropdownMenuItem's
 * selected = null; true or false: a choice among its group, as SelectableDropdownMenuItem (Role.RadioButton, the chosen one in the
 * selected container with the check in place of its icon). [group]: rows of the same group together, groups in rising order, the
 * dangerous rows still last.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuItem
 */
data class PillItem(
    val icon: ImageVector,
    val label: String,
    val motion: PillMotion,
    val tint: Color? = null,
    val danger: Boolean = false,
    val selected: Boolean? = null,
    val group: Int = 0,
    val action: () -> Unit
)

/**
 * Where the groups open. [CENTRED], every app's menu: the item travels to the middle of the screen, the groups centred under it. [BESIDE], a
 * home screen's (Modules point 2): the item stays at its place, its lift kept, and the groups open beside it as Trebuchet's ArrowPopup places
 * its container about the long pressed icon (placeBeside, at the end of this file).
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#orientAboutObject
 */
enum class PillPlacement { CENTRED, BESIDE }

/** [columns] is kept for the callers of the older menu: the actions are one list now. [placement] is centred by default. */
@Composable
fun PillMenu(state: PillMenuState, items: List<PillItem>, @Suppress("UNUSED_PARAMETER") columns: Int = 1, placement: PillPlacement = PillPlacement.CENTRED) {
    if (!state.shown) return
    val beside = placement == PillPlacement.BESIDE
    Dialog(
        onDismissRequest = state::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        // The activity's own screen blurred 24 dp (Android 12 and later); below, a stronger dim, as ZoneDialog's.
        val blur = rememberCrossWindowBlur()
        val density = LocalDensity.current
        val lift = remember { Animatable(0f) }
        // The veil's fade on the way out: one progress, on the theme's default effects spec, fading the blur and the
        // dim with the lift; they leave with the window, never in one frame (point 168). The window's own animations are off, as HoldMenu's.
        // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/HoldMenu.kt#HoldMenu
        val fade = remember { Animatable(1f) }
        BlurBehind(
            radiusDp = 24,
            blur = blur,
            strength = { minOf(lift.value.coerceIn(0f, 1f), fade.value).also { state.veil = it } },
            noWindowAnimation = true
        )
        val pane = remember { Animatable(0f) }
        // The picture's way from the item's own place (0) to its centred one (1).
        val travel = remember { Animatable(0f) }
        // Every movement reads the theme's motion scheme (MotionScheme.expressive() in every app's theme): the lift, a small part, on its
        // fastSpatialSpec, the travel and the groups growing on its defaultSpatialSpec.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
        // not ported: MotionScheme's standard() and slow specs (platform: the theme is expressive, nothing here slow)
        val motionScheme = MaterialTheme.motionScheme
        LaunchedEffect(state.leaving) {
            if (!state.leaving) {
                launch { lift.animateTo(1f, motionScheme.fastSpatialSpec()) }
                // Beside its item the picture stays at its own place: no travel.
                if (!beside) launch { travel.animateTo(1f, motionScheme.defaultSpatialSpec()) }
                pane.animateTo(1f, motionScheme.defaultSpatialSpec())
            } else {
                // The exit, the entrance read backwards and short: the picture settles and travels back to the item's own place on the
                // fast spatial spec, the groups fade and shrink on the fast effects spec; then the menu is gone.
                // The way back never overshoots its place: the effects spec has no bounce (point 168), the spatial one
                // only brings it in. The veil fades on its own tween and the menu is gone when the last has ended.
                val back = launch { lift.animateTo(0f, motionScheme.fastEffectsSpec()) }
                val home = launch { if (!beside) travel.animateTo(0f, motionScheme.fastEffectsSpec()) }
                val veil = launch { fade.animateTo(0f, motionScheme.defaultEffectsSpec()) }
                pane.animateTo(0f, motionScheme.fastEffectsSpec())
                back.join()
                home.join()
                veil.join()
                state.gone()
            }
        }
        var origin by remember { mutableStateOf<Offset?>(null) }
        // Beside its item: the point the groups grow from (setPivotForOpenCloseAnimation's), known once they are placed; the drag layer's
        // insets, the safe drawing area of the menu's window, which is edge to edge (ui-rules.md 9: the system bars and the cutout, as
        // Trebuchet's LauncherRootView has them from WindowManagerProxy).
        var pivot by remember { mutableStateOf(TransformOrigin(0.5f, 0f)) }
        val safe = WindowInsets.safeDrawing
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
            // The caller's groups ([PillItem.group]) in rising order, each in the caller's order, as GroupedMenuSample lays its
            // DropdownMenuGroups one after the other; the dangerous rows still last.
            val groups = (items.filterNot { it.danger }.groupBy { it.group }.toSortedMap().values + listOf(items.filter { it.danger }))
                .filter { it.isNotEmpty() }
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
                        // Both cut edges fade while more waits beyond them, as ChoiceDialog's list does, never a hard
                        // clip; a pane that does not scroll takes no layer.
                        // https://raw.githubusercontent.com/android/snippets/main/compose/snippets/src/main/java/com/example/compose/snippets/graphics/GraphicsModifiersSnippets.kt#FadedEdgeBox
                        val scrollState = rememberScrollState()
                        val scrolls = scrollState.canScrollBackward || scrollState.canScrollForward
                        Column(
                            Modifier
                                .graphicsLayer {
                                    val v = pane.value
                                    alpha = v.coerceIn(0f, 1f)
                                    scaleX = 0.6f + 0.4f * v
                                    scaleY = 0.6f + 0.4f * v
                                    // It grows from its top centre under the picture, from its centre when alone; beside its item,
                                    // from ArrowPopup's pivot.
                                    transformOrigin = if (beside) pivot else TransformOrigin(0.5f, if (lifted) 0f else 0.5f)
                                }
                                // A tap on the pane is consumed so the scrim behind does not close, by no control: TalkBack
                                // finds no unnamed button here.
                                .pointerInput(Unit) { detectTapGestures { } }
                                .then(
                                    if (scrolls) Modifier
                                        .softTopEdge({ 0.dp }, { if (scrollState.canScrollBackward) 1f else 0f })
                                        .softBottomEdge({ 0.dp }, { if (scrollState.canScrollForward) 1f else 0f })
                                    else Modifier
                                )
                                .verticalScroll(scrollState)
                                // Room inside the scroll's clip for the groups' shadows, above the first and under the last.
                                .padding(vertical = PANE_SHADOW_ROOM),
                            verticalArrangement = Arrangement.spacedBy(GroupSpacing)
                        ) {
                            groups.forEachIndexed { index, group ->
                                DropdownMenuGroup(index = index, count = groups.size) {
                                    group.forEach { entry ->
                                        // As DropdownMenuItem's onClick: the action runs in the tap itself, the menu leaving
                                        // around it; a row tapped while the menu leaves does nothing.
                                        PillRow(entry) {
                                            if (!state.leaving) {
                                                state.close()
                                                entry.action()
                                            }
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
                if (beside) {
                    // Beside its item, as Trebuchet's ArrowPopup places its container (placeBeside): the groups measured at the same width and
                    // at most 60 % of the screen high (ArrowPopup measures its container unbounded; past that the groups scroll), placed about
                    // getTargetObjectLocation's rect in the drag layer (this window), the picture at the item's own place; measured then placed
                    // as the custom layouts recipe's MyBasicColumn, as the centred block below.
                    // https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#orientAboutObject
                    // https://developer.android.com/develop/ui/compose/layouts/custom#MyBasicColumn
                    val placeable = box.measure(Constraints(minWidth = paneW, maxWidth = paneW, maxHeight = minOf((screenH * 0.6f).toInt(), space)))
                    val picture = if (lifted) measurables.first().measure(Constraints.fixed(itemW, itemH)) else null
                    val dimens = PopupDimens.from(this)
                    val dragLayer = IntRect(0, 0, outer.maxWidth, outer.maxHeight)
                    val insets = IntRect(safe.getLeft(this, layoutDirection), safe.getTop(this), safe.getRight(this, layoutDirection), safe.getBottom(this))
                    // A press opens about Launcher.getPopupTarget's square, the touch taken into the window; one with no place stays negative.
                    val press = state.touch?.let { if (it.x < 0f || it.y < 0f) it else Offset(item.left + it.x, item.top + it.y) }
                    val targetRect = getTargetObjectLocation(item, state.iconTarget?.translate(-at), press?.let { getPopupTarget(it.x, it.y, dragLayer, dimens) })
                    // The groups' height without the shadow room above and below and without the GroupSpacing between them (popup_margin's
                    // 2 dp), the margins ArrowPopup adds once it has measured.
                    val shadowRoom = PANE_SHADOW_ROOM.roundToPx()
                    val numVisibleChildren = groups.size.coerceAtLeast(1)
                    val measuredHeight = placeable.height - 2 * shadowRoom - (numVisibleChildren - 1) * dimens.childContainerMargin
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val place = placeBeside(targetRect, paneW, measuredHeight, numVisibleChildren, dragLayer, insets, margin.roundToInt(), isRtl, dimens)
                    pivot = TransformOrigin(place.pivot.x / paneW.coerceAtLeast(1), (place.pivot.y + shadowRoom) / placeable.height.coerceAtLeast(1))
                    return@Layout layout(outer.maxWidth, outer.maxHeight) {
                        picture?.place(item.left.roundToInt(), item.top.roundToInt())
                        placeable.place(place.offset.x, place.offset.y - shadowRoom)
                    }
                }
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

/**
 * An item's motion: plays it once, while the menu leaves (the action has already run in the tap, as DropdownMenuItem's onClick).
 * Each step moves a small part (the row's icon), so each is on the theme's fastSpatialSpec, read by the row from
 * MaterialTheme.motionScheme.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
 */
@Stable
private class PillPlay(private val scope: kotlinx.coroutines.CoroutineScope) {
    val drop = Animatable(0f)
    val turn = Animatable(0f)
    private var busy = false

    fun run(motion: PillMotion, motionScheme: MotionScheme) {
        if (busy) return
        busy = true
        scope.launch {
            when (motion) {
                PillMotion.DROP -> drop.animateTo(1f, motionScheme.fastSpatialSpec())
                PillMotion.WIGGLE -> {
                    turn.animateTo(-20f, motionScheme.fastSpatialSpec())
                    turn.animateTo(20f, motionScheme.fastSpatialSpec())
                    turn.animateTo(0f, motionScheme.fastSpatialSpec())
                }
                PillMotion.BOUNCE -> {
                    drop.animateTo(0.6f, motionScheme.fastSpatialSpec())
                    drop.animateTo(0f, motionScheme.fastSpatialSpec())
                }
            }
        }
    }
}

/**
 * A row of a group: GlassMenu.kt's DropdownMenuItemContent (the whole row the tap target, 48 dp at least, 16 dp from the
 * sides, 12 dp above and below), its icon first, then its name, as DropdownMenuItem lays a leadingIcon and its text;
 * the action runs in the tap and its motion plays on the icon while the menu leaves. Icon and name are one group centred
 * in the row (the row's default arrangement), the name weighted with fill = false and centred. It wraps between words (a
 * longer language, the 200 % font) and a single word too wide for the row shrinks last (TextAutoSize.StepBased).
 * A choice ([PillItem.selected] not null) as Menu.kt's DropdownMenuItemContent with selected: Surface(selected, onClick), that
 * is Modifier.selectable, with Role.RadioButton as SelectableDropdownMenuItem; isSelected, the selected container and its
 * content colour, and the selectedLeadingIcon in the leadingIcon's place: the check, as SelectableDropdownMenuItem draws
 * MenuIcons.Check for its chosen row (DropdownMenuItem's `if (selected && selectedLeadingIcon != null) selectedLeadingIcon
 * else leadingIcon`). An action (selected null) keeps Role.Button.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuItem
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/GlassMenu.kt#SelectableDropdownMenuItem
 * not ported: supportingText, trailingContent, enabled, shapes, colors, contentPadding (platform: the glass group draws its
 * own row), the container colour (in ui/component/GlassMenu.kt#DropdownMenuItemContent), SelectableDropdownMenuItem's
 * count badge (platform: menu rows carry no count)
 */
@Composable
private fun PillRow(item: PillItem, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val play = remember { PillPlay(scope) }
    val motionScheme = MaterialTheme.motionScheme
    val selected = item.selected
    val isSelected = selected == true
    val textColor = when {
        item.danger -> MaterialTheme.colorScheme.error
        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val ink = textColor
    val interactionSource = remember { MutableInteractionSource() }
    val onItemClick = {
        haptics.tick()
        onClick()
        play.run(item.motion, motionScheme)
    }
    DropdownMenuItemContent(
        selected = isSelected,
        interaction = if (selected != null) {
            Modifier.selectable(selected = selected, interactionSource = interactionSource, indication = LocalIndication.current, role = Role.RadioButton, onClick = onItemClick)
        } else {
            Modifier.clickable(interactionSource = interactionSource, indication = LocalIndication.current, role = Role.Button, onClick = onItemClick)
        }
    ) {
        // The chosen row's selectedLeadingIcon, the check, in place of its own icon.
        Icon(
            if (isSelected) MenuIcons.Check else item.icon,
            contentDescription = null,
            tint = if (item.danger || isSelected) ink else item.tint ?: ink,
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
// Room inside the groups' scroll for their shadows, above the first and under the last.
private val PANE_SHADOW_ROOM = 6.dp

// ---- Beside its item: Trebuchet's ArrowPopup (LineageOS, Apache-2.0), the long press menu of a home screen.

/**
 * The popup's dimensions in pixels, as ArrowPopup's constructor reads them with getDimensionPixelSize from Trebuchet's res/values/dimens.xml:
 * popup_arrow_width 12dp, popup_arrow_height 10dp, popup_arrow_vertical_offset -1dp, popup_arrow_horizontal_center_offset 26dp less half the
 * arrow's width (mArrowOffsetHorizontal), popup_margin 2dp (mChildContainerMargin, as GlassMenu's GroupSpacing between two groups) and
 * popup_vertical_padding 4dp (getExtraVerticalOffset); options_menu_thumb_size 32dp, the square Launcher.getPopupTarget puts about a press.
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/res/values/dimens.xml
 */
internal class PopupDimens(
    val arrowWidth: Int,
    val arrowHeight: Int,
    val arrowOffsetVertical: Int,
    val arrowOffsetHorizontal: Int,
    val childContainerMargin: Int,
    val extraVerticalOffset: Int,
    val optionsMenuThumbSize: Float
) {
    companion object {
        fun from(density: Density): PopupDimens = with(density) {
            val arrowWidth = 12.dp.roundToPx()
            PopupDimens(
                arrowWidth = arrowWidth,
                arrowHeight = 10.dp.roundToPx(),
                arrowOffsetVertical = (-1).dp.roundToPx(),
                arrowOffsetHorizontal = 26.dp.roundToPx() - arrowWidth / 2,
                childContainerMargin = 2.dp.roundToPx(),
                extraVerticalOffset = 4.dp.roundToPx(),
                optionsMenuThumbSize = 32.dp.toPx()
            )
        }
    }
}

/**
 * Where the groups go beside their item, the item never moved: Trebuchet's ArrowPopup, its fields and steps kept. orientAboutObject puts the
 * container above the icon and aligned to its left (its right first in RTL), else to its other side, else below it, else centred vertically
 * beside it; onLayout centres it across when it is still off the screen; setPivotForOpenCloseAnimation gives the point it grows from. The drag
 * layer is the menu's own window, edge to edge, less the kit's margin ([dragLayer], from 0 to its width and height, placeBeside), its [insets]
 * the window's safeDrawing, which the
 * drag layer adds to the container's margins (InsettableFrameLayout.setFrameLayoutChildInsets) and setX does not: so x keeps the minus
 * insets.left of orientAboutObject. [targetRect] is getTargetObjectLocation's; [measuredHeight] is the container measured before
 * assignMarginsAndBackgrounds adds the margins between its [numVisibleChildren] children.
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#orientAboutObject
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#onLayout
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#setPivotForOpenCloseAnimation
 * not ported: addArrow, getArrowLeft, showArrow, updateArrowColor, shouldAddArrow and the arrow's layout params (no arrow is drawn: OptionsPopupView passes shouldAddArrow false and Material 3's menus have none; its height and offset still keep the gap to the icon), getOpenCloseAnimator, animateOpen, animateClose (the kit's springs grow the groups from the pivot)
 */
internal class ArrowPopup(
    private val targetRect: IntRect,
    private val measuredWidth: Int,
    private val measuredHeight: Int,
    private val numVisibleChildren: Int,
    private val dragLayer: IntRect,
    private val insets: IntRect,
    private val isRtl: Boolean,
    private val dimens: PopupDimens
) {
    var isLeftAligned = false
    var isAboveIcon = false
    var gravity = 0
    // The container's place in the drag layer: setX, and the top its layout params give, or setY.
    var x = 0
    var y = 0
    var pivotX = 0f
    var pivotY = 0f
    // mIsArrowRotated: set by no container of the kit.
    private val isArrowRotated = false
    // The container's FrameLayout.LayoutParams, as orientAboutObject sets them.
    private var lpGravity = Gravity.NO_GRAVITY
    private var topMargin = 0
    private var bottomMargin = 0

    /**
     * Orients this container above or below the given icon, aligning with the left or right. The preferred orientations, in order (RTL
     * prefers right-aligned over left): above and left-aligned, above and right-aligned, below and left-aligned, below and right-aligned.
     */
    fun orientAboutObject() {
        orientAboutObject(true /* allowAlignLeft */, true /* allowAlignRight */)
    }

    // allowAlignLeft false once aligning left was tried without room, allowAlignRight the same for the right.
    private fun orientAboutObject(allowAlignLeft: Boolean, allowAlignRight: Boolean) {
        val extraVerticalSpace = dimens.arrowHeight + dimens.arrowOffsetVertical + dimens.extraVerticalOffset
        // The margins are added after we call this method, so we need to account for them here.
        val childMargins = (numVisibleChildren - 1) * dimens.childContainerMargin
        var height = measuredHeight + extraVerticalSpace + childMargins
        // getMeasuredWidth() + getPaddingLeft() + getPaddingRight(): the groups have no padding across.
        val width = measuredWidth

        // Align left (right in RTL) if there is room.
        val leftAlignedX = targetRect.left
        val rightAlignedX = targetRect.right - width
        isLeftAligned = if (!isRtl) allowAlignLeft else !allowAlignRight
        var x = if (isLeftAligned) leftAlignedX else rightAlignedX

        // Offset x so that the arrow and shortcut icons are center-aligned with the original icon.
        val iconWidth = targetRect.width
        val xOffset = iconWidth / 2 - dimens.arrowOffsetHorizontal - dimens.arrowWidth / 2
        x += if (isLeftAligned) xOffset else -xOffset

        // Check whether we can still align as we originally wanted, now that we've calculated x.
        if (allowAlignLeft || allowAlignRight) {
            val canBeLeftAligned = x + width + insets.left < dragLayer.width - insets.right
            val canBeRightAligned = x > insets.left
            val alignmentStillValid = isLeftAligned && canBeLeftAligned || !isLeftAligned && canBeRightAligned
            if (!alignmentStillValid) {
                // Try again, but don't allow this alignment we already know won't work.
                orientAboutObject(allowAlignLeft && !isLeftAligned /* allowAlignLeft */, allowAlignRight && isLeftAligned /* allowAlignRight */)
                return
            }
        }
        // Else both ways were tried and neither fits: onLayout() will set the gravity to CENTER_HORIZONTAL, y is still updated below.

        // Open above icon if there is room.
        val iconHeight = targetRect.height
        var y = targetRect.top - height
        isAboveIcon = y > dragLayer.top + insets.top
        if (!isAboveIcon) {
            y = targetRect.top + iconHeight + extraVerticalSpace
            height -= extraVerticalSpace
        }

        // Insets are added later, so subtract them now.
        x -= insets.left
        y -= insets.top

        gravity = 0
        if (insets.top + y + height > dragLayer.bottom - insets.bottom) {
            // The container is opening off the screen, so just center it in the drag layer instead.
            gravity = Gravity.CENTER_VERTICAL
            // Put the container next to the icon, preferring the right side in ltr (left in rtl).
            val rightSide = leftAlignedX + iconWidth - insets.left
            val leftSide = rightAlignedX - iconWidth - insets.left
            if (!isRtl) {
                if (rightSide + width < dragLayer.right) {
                    x = rightSide
                    isLeftAligned = true
                } else {
                    x = leftSide
                    isLeftAligned = false
                }
            } else {
                if (leftSide > dragLayer.left) {
                    x = leftSide
                    isLeftAligned = false
                } else {
                    x = rightSide
                    isLeftAligned = true
                }
            }
            isAboveIcon = true
        }

        this.x = x
        if (Gravity.isVertical(gravity)) {
            return
        }

        if (isAboveIcon) {
            lpGravity = Gravity.BOTTOM
            bottomMargin = dragLayer.height - y - measuredHeight - insets.top
        } else {
            lpGravity = Gravity.TOP
            topMargin = y + insets.top
        }
    }

    /**
     * The layout pass: FrameLayout places the container by the layout params orientAboutObject set (Gravity.BOTTOM above the icon, its bottom
     * margin; Gravity.TOP below, its top margin), measured again with its margins; setX has moved it across. Then onLayout keeps it on the
     * screen.
     */
    fun onLayout() {
        val height = getMeasuredHeight()
        y = if (lpGravity == Gravity.BOTTOM) dragLayer.height - bottomMargin - height else topMargin

        // enforce contained is within screen
        if (x < insets.left || x + measuredWidth > dragLayer.width - insets.right) {
            // If we are still off screen, center horizontally too.
            gravity = gravity or Gravity.CENTER_HORIZONTAL
        }

        if (Gravity.isHorizontal(gravity)) {
            x = dragLayer.width / 2 - measuredWidth / 2
        }
        if (Gravity.isVertical(gravity)) {
            y = dragLayer.height / 2 - height / 2
        }
    }

    /** Sets X and Y pivots for the view animation considering arrow position. */
    fun setPivotForOpenCloseAnimation() {
        val arrowCenter = dimens.arrowOffsetHorizontal + dimens.arrowWidth / 2
        if (isArrowRotated) {
            pivotX = if (isLeftAligned) 0f else measuredWidth.toFloat()
            pivotY = arrowCenter.toFloat()
        } else {
            pivotX = if (isLeftAligned) arrowCenter.toFloat() else (measuredWidth - arrowCenter).toFloat()
            pivotY = if (isAboveIcon) getMeasuredHeight().toFloat() else 0f
        }
    }

    // getMeasuredHeight() once assignMarginsAndBackgrounds has added the margins between the children.
    private fun getMeasuredHeight() = measuredHeight + (numVisibleChildren - 1) * dimens.childContainerMargin
}

/** The groups' place: [offset] their top left corner in the window, [pivot] the point they grow from in their own box. */
internal data class PillPlace(val offset: IntOffset, val pivot: Offset, val gravity: Int, val isLeftAligned: Boolean, val isAboveIcon: Boolean)

/**
 * The groups placed beside their item, rects and sizes in, the place and the pivot out (the menu's layout calls it, and its unit test): in
 * ArrowPopup.show's order, setupForDisplay's orientAboutObject, the layout pass's onLayout, then animateOpen's setPivotForOpenCloseAnimation.
 * Unlike Trebuchet, the drag layer ArrowPopup works in is the window less the kit's [margin] on each side (12 dp, the centred block's), its
 * [insets] the window's safeDrawing: so no group touches the screen's edge, where Trebuchet's insets alone let one end on it (its container is
 * bg_popup_item_width, 216 dp, the kit's grows to its longest label). The margin frames the drag layer and stays out of the insets:
 * orientAboutObject subtracts insets.left from x for the margins its drag layer adds to its children later, which the kit's margin is not, so
 * in the insets it would move every menu 12 dp off its icon. A margin of 0 is Trebuchet's own placing.
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/ArrowPopup.java#orientAboutObject
 */
internal fun placeBeside(
    targetRect: IntRect,
    measuredWidth: Int,
    measuredHeight: Int,
    numVisibleChildren: Int,
    dragLayer: IntRect,
    insets: IntRect,
    margin: Int,
    isRtl: Boolean,
    dimens: PopupDimens
): PillPlace {
    // The drag layer less the margin on each side, the target rect in its frame; the place back in the window.
    val insetDragLayer = IntRect(0, 0, dragLayer.width - 2 * margin, dragLayer.height - 2 * margin)
    val popup = ArrowPopup(targetRect.translate(-margin, -margin), measuredWidth, measuredHeight, numVisibleChildren, insetDragLayer, insets, isRtl, dimens)
    popup.orientAboutObject()
    popup.onLayout()
    popup.setPivotForOpenCloseAnimation()
    return PillPlace(IntOffset(popup.x + margin, popup.y + margin), Offset(popup.pivotX, popup.pivotY), popup.gravity, popup.isLeftAligned, popup.isAboveIcon)
}

/**
 * The rect the groups are placed about, in the window. An item's is PopupContainerWithArrow's: the item (mOriginalIcon) in the drag layer, from
 * its icon's top, less its padding across, the icon's height; the icon is the one the line marked ([icon]), else the item is its own. A press's
 * is OptionsPopupView's: its [targetRect] rounded out.
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/popup/PopupContainerWithArrow.java#getTargetObjectLocation
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/views/OptionsPopupView.java#getTargetObjectLocation
 */
internal fun getTargetObjectLocation(originalIcon: Rect, icon: Rect?, targetRect: Rect?): IntRect {
    if (targetRect != null) {
        // mTargetRect.roundOut(outPos)
        return IntRect(floor(targetRect.left).toInt(), floor(targetRect.top).toInt(), ceil(targetRect.right).toInt(), ceil(targetRect.bottom).toInt())
    }
    // getPopupContainer().getDescendantRectRelativeToSelf(mOriginalIcon, outPos)
    val outPos = originalIcon.roundToIntRect()
    val iconBounds = icon?.roundToIntRect()
    // outPos.top += mOriginalIcon.getPaddingTop(), outPos.left += getPaddingLeft(), outPos.right -= getPaddingRight(): the icon's place in it.
    val top = outPos.top + (iconBounds?.let { it.top - outPos.top } ?: 0)
    val left = outPos.left + (iconBounds?.let { it.left - outPos.left } ?: 0)
    val right = outPos.right - (iconBounds?.let { outPos.right - it.right } ?: 0)
    // outPos.bottom = outPos.top + (getIcon() != null ? getIcon().getBounds().height() : mOriginalIcon.getHeight())
    val bottom = top + (iconBounds?.height ?: outPos.height)
    return IntRect(left, top, right, bottom)
}

/**
 * Returns target rectangle for anchoring a popup menu, as Launcher.getPopupTarget: a square options_menu_thumb_size wide about the press at
 * [x], [y] in the drag layer; a press with no place (x or y below 0) takes the drag layer's middle.
 * https://raw.githubusercontent.com/LineageOS/android_packages_apps_Trebuchet/lineage-22.2/src/com/android/launcher3/Launcher.java#getPopupTarget
 */
internal fun getPopupTarget(x: Float, y: Float, dragLayer: IntRect, dimens: PopupDimens): Rect {
    val halfSize = dimens.optionsMenuThumbSize / 2
    var pressX = x
    var pressY = y
    if (x < 0 || y < 0) {
        pressX = (dragLayer.width / 2).toFloat()
        pressY = (dragLayer.height / 2).toFloat()
    }
    return Rect(pressX - halfSize, pressY - halfSize, pressX + halfSize, pressY + halfSize)
}
