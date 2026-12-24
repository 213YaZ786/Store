package com.yaz.store.ui.component

import kotlin.math.sin
import kotlin.math.floor
import kotlin.math.PI
import androidx.compose.ui.graphics.Color
import com.yaz.store.ui.glass.glassFloating
import com.yaz.store.ui.glass.LocalGlassBackdrop
import com.yaz.store.ui.glass.LocalGlass
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ripple
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Space the floating dock covers at the bottom of the screen. Scrolling
 * screens add it to their bottom padding so their last item is not hidden.
 */
val LocalDockPadding = staticCompositionLocalOf { 0.dp }

/** The ring of the dock around its tabs; each tab's touch target takes its share of it. */
private val DockPadding: Dp = 8.dp

/** Height of the dock plus the gap under it, for [LocalDockPadding]. */
val DockClearance: Dp = 96.dp

/**
 * Width the vertical dock takes on the left of a wide window: the 16 dp gap
 * to the edge, the 64 dp pill, and 16 dp of air before the content.
 */
val SideDockClearance: Dp = 96.dp

/** A tab of the dock; [dot] marks something new on it, in [dotColor] when given (the accent otherwise). */
data class DockItem(val icon: ImageVector, val label: String, val dot: Boolean = false, val dotColor: Color = Color.Unspecified)

/**
 * A floating pill with one icon per tab. The highlight follows the finger
 * while swiping between tabs, so the dock and the pages always agree.
 *
 * [position] is the current page plus how far the swipe has moved toward the
 * next one, from 0 to the last index.
 *
 * [vertical] stacks the same pill upright, for the left edge of a tablet or
 * a phone on its side. Same shape, colours and icons, so both read as one app.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloatingDock(
    items: List<DockItem>,
    position: Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = false
) {
    // Each item is long along the dock and short across it, in both directions.
    val alongDock = 64.dp
    val acrossDock = 48.dp
    val itemWidth = if (vertical) acrossDock else alongDock
    val itemHeight = if (vertical) alongDock else acrossDock
    val stepPx = with(LocalDensity.current) { alongDock.toPx() }
    // No extra animation here: the pager already animates taps, and while
    // swiping the highlight must stay exactly under the finger.
    val animated = position

    val haptics = rememberHaptics()

    // In glass, the dock bends the tabs under it, with no edge (Suite U19),
    // and the chosen tab is a drop of glass in the accent that stretches as
    // it slides from one tab to the next. Its shadow is a floating toolbar's,
    // glass or not: FloatingToolbarDefaults.ContainerExpandedElevation.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingToolbar.kt#FloatingToolbarDefaults
    // Glass off, the dock is Material's floating toolbar: its standard colours, shape and elevation.
    // Its container was the zone tint, the very tone of the cards under it, so the list seemed to run
    // through the icons; the toolbar's own surfaceContainer sets it apart as Material does.
    // not ported: FloatingToolbarDefaults' sizes, ContentPadding, ScreenOffset, animationSpec,
    // exitAlwaysScrollBehavior, the enter and exit transitions, the FAB colours and buttons (the dock
    // keeps its own 64 by 48 tabs, the pager's motion and has no FAB)
    val look = LocalGlass.current
    val backdrop = LocalGlassBackdrop.current
    val glass = look != null && backdrop != null
    val dockElevation = FloatingToolbarDefaults.ContainerExpandedElevation
    val toolbarColors = FloatingToolbarDefaults.standardFloatingToolbarColors()
    // The drop: the wash of a chosen zone (ZoneSurface's chosenWash: the accent tint while it is seen, else the accent),
    // the chosen icon by its ratio against it (readableOver, point 169).
    val scheme = MaterialTheme.colorScheme
    val dropTint = if (!glass) null else chosenWash(look!!, scheme)
    val chosenTint = if (!glass) {
        scheme.onSecondaryContainer
    } else {
        readableOver(washedGround(look!!.ground, dropTint!!), if (look.dark) scheme.onSurface else scheme.onSecondaryContainer, scheme.onSurface, SIGN_CONTRAST)
    }
    Surface(
        shape = if (glass) CircleShape else FloatingToolbarDefaults.ContainerShape,
        // No border: in glass the blur is the container, else the toolbar's opaque one.
        color = if (glass) Color.Transparent else toolbarColors.toolbarContainerColor,
        contentColor = if (glass) LocalContentColor.current else toolbarColors.toolbarContentColor,
        shadowElevation = if (glass) 0.dp else dockElevation,
        // A drag that starts on the dock scrolls the screen's content (FloatingFrame's LocalFrameScroll,
        // after Material Components' HeaderBehavior): no dead zone at the bottom.
        modifier = (if (glass) modifier.glassFloating(backdrop!!, CircleShape, look!!, shadowElevation = dockElevation) else modifier).then(LocalFrameScroll.current)
    ) {
        Box {
            // Half way between two tabs the drop is at its longest.
            val stretch = if (glass) sin(PI.toFloat() * (animated - floor(animated))) * 0.35f else 0f
            val along = if (vertical) itemHeight else itemWidth
            val extraPx = with(LocalDensity.current) { (along * stretch).toPx() }
            Box(
                Modifier
                    .padding(DockPadding)
                    .offset {
                        val step = (animated * stepPx - extraPx / 2f).roundToInt()
                        if (vertical) IntOffset(0, step) else IntOffset(step, 0)
                    }
                    .size(
                        if (vertical) itemWidth else itemWidth * (1f + stretch),
                        if (vertical) itemHeight * (1f + stretch) else itemHeight
                    )
                    .then(
                        if (glass) {
                            // The wash chosen above (dropTint): the icon on it is read by readableOver.
                            Modifier.glassFloating(backdrop!!, CircleShape, look!!, tint = dropTint!!, lens = 1.6f)
                        } else {
                            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer)
                        }
                    )
            )
            val buttons: @Composable () -> Unit = {
                items.forEachIndexed { index, item ->
                    val closeness = (1f - abs(animated - index)).coerceIn(0f, 1f)
                    val tint = lerp(
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        // On the dark wash of the night the chosen one is light, as the night's text.
                        chosenTint,
                        closeness
                    )
                    // NavigationBarItem: the entire item is selectable (Role.Tab, its own interactionSource, no
                    // indication of its own) and reaches the bar's edge, while only the indicator pill shows the
                    // ripple. Here the item takes the dock's padding on its outer sides: across the dock on both
                    // sides, along it before the first tab and after the last (the tabs touch, so no gap is left
                    // between neighbours); the 64 by 48 dp pill inside it is drawn as before.
                    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/NavigationBar.kt#NavigationBarItem
                    // The dock's own sliding drop and the tint's closeness stand for the item's animated colours and
                    // indicator.
                    // not ported: styledIcon, styledLabel, alphaAnimationProgress, sizeAnimationProgress (in FloatingDock.kt#FloatingDock)
                    // not ported: NavigationBarItemLayout (platform: one icon, no label slot)
                    // not ported: MappedInteractionSource (platform: internal to Material three)
                    // not ported: weight, defaultMinSize (platform: the dock keeps its tab size)
                    val interactionSource = remember { MutableInteractionSource() }
                    val first = index == 0
                    val last = index == items.lastIndex
                    val itemPadding = if (vertical) {
                        PaddingValues(start = DockPadding, end = DockPadding, top = if (first) DockPadding else 0.dp, bottom = if (last) DockPadding else 0.dp)
                    } else {
                        PaddingValues(start = if (first) DockPadding else 0.dp, end = if (last) DockPadding else 0.dp, top = DockPadding, bottom = DockPadding)
                    }
                    Box(
                        modifier = Modifier
                            .selectable(
                                selected = index == animated.roundToInt(),
                                onClick = {
                                    // Firm: moving to another tab is taking the
                                    // whole screen somewhere else, not pressing a
                                    // button on the one you are reading.
                                    haptics.firm()
                                    onSelect(index)
                                },
                                role = Role.Tab,
                                interactionSource = interactionSource,
                                indication = null
                            )
                            .padding(itemPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(itemWidth, itemHeight)
                                .clip(CircleShape)
                                .indication(interactionSource, ripple()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(item.icon, contentDescription = item.label, tint = tint)
                            // The badge's place as BadgedBox gives it: a box of the anchor's own layout, at its top end
                            // (placeRelative, mirrored right to left), the badge inside it; NewDot's own box sits inside
                            // its AnimatedVisibility, where an alignment never reaches the pill (point 163).
                            // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Badge.kt#BadgedBox
                            // not ported: BadgedBox's Layout, its anchor and badge measured apart, BadgeEndRuler and BadgeTopRuler, the offsets by content (platform: the pill already holds the anchor)
                            val badge = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = if (vertical) 6.dp else 14.dp)
                            if (item.dotColor == Color.Unspecified) Box(modifier = badge) { NewDot(item.dot) }
                            else if (item.dot) Box(modifier = badge.size(10.dp).background(item.dotColor, CircleShape))
                        }
                    }
                }
            }
            if (vertical) Column { buttons() } else Row { buttons() }
        }
    }
}
