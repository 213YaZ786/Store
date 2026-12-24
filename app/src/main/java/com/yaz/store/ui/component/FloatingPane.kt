package com.yaz.store.ui.component

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.yaz.store.navigation.LocalReadableInset
import com.yaz.store.ui.glass.glassSource
import com.yaz.store.ui.glass.rememberGlassBackdrop
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import com.yaz.store.ui.glass.ContrastColorUtil
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.LocalGlassBackdrop
import com.yaz.store.ui.glass.glassFloating
import com.yaz.store.ui.glass.ElevationTokens

/**
 * A pane of glass floating over the list, as the dock does: what scrolls
 * under it shows through, bent near its edges. Needs the list recorded as
 * LocalGlassBackdrop (TabFrame does it); without it, or with glass off, it
 * is an ordinary zone. [accent] washes it with the accent, for a chosen pill.
 * [shadowElevation] is Material's resting elevation for the pane's role, glass
 * or not: ElevationTokens.Level3 a FAB, MenuDefaults.ShadowElevation a menu,
 * Level0 (the default) everything else; no other edge or shadow (Suite U19).
 */
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ElevationTokens.kt#Level3
// ElevationTokens itself is ported in ui/glass/GlassBackdrop.kt (the base kit's floating panes need it too).
@Composable
fun FloatingPane(
    shape: Shape,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
    shadowElevation: Dp = ElevationTokens.Level0,
    content: @Composable () -> Unit
) {
    val look = LocalGlass.current
    val backdrop = LocalGlassBackdrop.current
    if (look == null || backdrop == null) {
        ZoneSurface(shape = shape, modifier = modifier, accent = accent, onClick = onClick, shadowElevation = shadowElevation, content = content)
        return
    }
    // On the accent wash, ZoneSurface's accent text, the same formula: read on the wash over the halo it reads worst on
    // (point 169), always on the words' side of the page, so it reads beside the halo too.
    val scheme = MaterialTheme.colorScheme
    val color = if (!accent) scheme.onSurface else remember(look, scheme) {
        val background = washedGround(look.haloGround ?: look.ground, look.accentTint)
        val words = if (look.dark) scheme.onSurface else groundSide(scheme.onSurface, scheme.onPrimaryContainer, true)
        Color(ContrastColorUtil.ensureTextContrast(words.toArgb(), background.toArgb(), look.dark))
    }
    CompositionLocalProvider(LocalContentColor provides color) {
        Box(
            modifier
                // Frosted like a zone, so the text it carries stays readable
                // over what scrolls under it; the lens still bends the edges.
                // Before the clip, so the clip never cuts the pane's shadow (Surface's order).
                // Quiet, the pane keeps the floating tint (its blur shows through); a zone on the page takes the card's tone.
                .glassFloating(backdrop, shape, look, tint = if (accent) look.accentTint else if (look.quiet) look.floatTint else look.zoneTint, lens = 1.2f, shadowElevation = shadowElevation)
                .clip(shape)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        ) { content() }
    }
}

/**
 * The top of a screen whose content fills the whole window: no bar, only
 * standalone panes of glass floating over it, a round action at each end.
 * The screen's name does nothing, so it has no pane: plain text on the page,
 * centred between the two actions (the user, 2026-10-28: "text must be
 * centered"; iOS 26's inline title, centred without a background). What
 * scrolls under it fades out first, see [FloatingFrame]. A [center] slot
 * (clickable pills) is centred the same way.
 * Left-handed ([LocalLeftHanded]), [trailing] is laid at the start and [leading] at the end, so the screen's main
 * action comes to the thumb's side, as FlorisBoard's ImeUi lays its panel before or after the keyboard by OneHandedMode.
 * https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
 * not ported: ImeUi's keyboard, IME window and OneHandedPanel's sizes (only its rule: an element laid before or after
 * the others of its row by OneHandedMode START or END)
 */
@Composable
fun FloatingTop(
    title: String?,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    center: @Composable (() -> Unit)? = null
) {
    val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
    val startAction = if (oneHandedMode == OneHandedMode.START) trailing else leading
    val endAction = if (oneHandedMode == OneHandedMode.START) leading else trailing
    // Under a large title (FloatingFrame's [largeTitle]) the small one fades in as the large one
    // leaves: Material 3's LargeTopAppBar cross-fades its two titles on collapsedFraction,
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#LargeTopAppBar
    // The large title is the screen's heading for TalkBack, so the small one is hidden from it.
    val collapse = LocalTitleCollapse.current
    Row(
        modifier.fillMaxWidth().heightIn(min = TopActionSize + 16.dp).padding(horizontal = PageGutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Both action slots keep their room, so the name or the centre slot stays centred.
        Box(Modifier.size(TopActionSize), contentAlignment = Alignment.Center) { startAction?.invoke() }
        // A gap on each side; a long name wraps on as many lines as it needs (the row grows, it has a
        // minimum height only, and FloatingFrame gives the content the header's real height), and a word
        // too wide for the room shrinks as the last resort, never under ReadableMinSize, then breaks:
        // WholeText (GroupLabelSize.kt). Never cut, never an ellipsis.
        Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            when {
                center != null -> center()
                title != null -> WholeText(
                    title,
                    // Every title in the accent (the user, 2026-10-31), as SettingsTiles' SettingsSectionTitle.
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = if (collapse == null) Modifier.semantics { heading() }
                    else Modifier
                        .graphicsLayer { alpha = ((collapse() - 0.5f) * 2f).coerceIn(0f, 1f) }
                        .clearAndSetSemantics {}
                )
            }
        }
        Box(Modifier.size(TopActionSize), contentAlignment = Alignment.Center) { endAction?.invoke() }
    }
}

/** A name on a small pill of glass, for a name that is also a tap target. FloatingTop no longer uses it. */
@Composable
fun TitlePill(title: String) {
    FloatingPane(shape = CircleShape) {
        // Wraps on the lines it needs, a word too wide shrinks last (WholeText), never cut.
        WholeText(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }
}

/** A round pane of glass on its own, for a screen's action at the top. */
@Composable
fun FloatingAction(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = Color.Unspecified) {
    val haptics = rememberHaptics()
    FloatingPane(
        shape = CircleShape,
        onClick = {
            haptics.tick()
            onClick()
        },
        // A FAB's resting elevation, FabPrimaryContainerTokens.ContainerElevation.
        shadowElevation = ElevationTokens.Level3,
        modifier = Modifier.size(TopActionSize).semantics { contentDescription = label }
    ) {
        Box(Modifier.size(TopActionSize), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint.takeOrElse { MaterialTheme.colorScheme.primary }, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * A screen drawn on the whole window, top to bottom, with [top] floating
 * over it in glass: the content is recorded so the panes bend it. [content]
 * gets the padding that keeps its first and last lines clear of the panes
 * and of the bottom by [bottom] when scrolled to either end. [overlay]
 * floats over the content too, bending it. What the content has scrolled under
 * the header (the status bar and [top]) fades to transparent, as iOS 26's soft
 * scroll edge, so text never runs under the title: nothing fades at rest, the
 * fade grows with the scroll over the header's height (ScrollView's fading edge
 * strength); the glass panes still bend it whole.
 * A header that holds nothing under the status bar (`top = {}`) fades nothing, as ScrollView's edge strength is 0
 * when there is nothing to fade (https://raw.githubusercontent.com/LineageOS/android_frameworks_base/lineage-23.0/core/java/android/widget/ScrollView.java#getTopFadingEdgeStrength).
 * Every list inside bounces at its ends, see [ProvideBounce].
 *
 * With a [largeTitle] (off by default) the header gains a large centred title under the
 * top row, and a one-line status under it; the content's scroll collapses it into the top
 * row's small title (see [LargeTitle]). [content]'s padding then follows the header as it
 * shrinks: read it where it is laid out (a Spacer with Modifier.layout, a lazy list's
 * contentPadding), not in composition, or the whole content recomposes on every frame.
 *
 * Every pixel of the screen scrolls the content (the user, 2026-10-29: "jamais de zone morte"): given the
 * content's [scroll] state, a vertical drag that starts on a pane of the header (a round action, a pill)
 * scrolls and flings the content, and collapses the large title, as a drag on the content does; a tap still
 * reaches the pane. This is AppBarLayout's behaviour, where a drag that starts on the app bar, past the touch
 * slop, scrolls with the content and flings with a VelocityTracker (Material Components'
 * https://github.com/material-components/material-components-android/blob/master/lib/java/com/google/android/material/appbar/HeaderBehavior.java#onTouchEvent),
 * done the Compose way: Modifier.scrollable on the header drives the content's own ScrollableState
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/gestures/Scrollable.kt#scrollable).
 * [reverseLayout] is the content list's own (a thread laid out from the bottom), so a drag goes the same way
 * as on the list (ScrollableDefaults.reverseDirection). [softEdge] off draws the content whole under the header,
 * for a list that must show every line up to the window's top (SMS's conversation), as
 * View.setVerticalFadingEdgeEnabled(false) (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/View.java#setVerticalFadingEdgeEnabled). Floating pieces over the content (the [overlay], a
 * [FloatingDock] inside it) take the same drag from [LocalFrameScroll]. Without [scroll] nothing changes.
 *
 * Laid out as Material 3's Scaffold lays out its top bar and body: the header is subcomposed and measured first, the
 * content's padding is set from its height, and only then is the content subcomposed and measured, all in one layout
 * pass, so no frame ever draws the content's first rows under the header, the first one included, and a header that
 * grows later (a title that wraps, a field appearing) moves the content in the same pass. The overlay is subcomposed
 * last and drawn over both. The header and the body are lambdas made in composition and handed to subcompose, as
 * ScaffoldLayout hands its topBar.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Scaffold.kt#ScaffoldLayout
 * not ported: ScaffoldLayout (its steps are FloatingFrame's layout below)
 * not ported: snackbar, fab, FabPlacement, FabSpacing, bottomBar, contentWindowInsets (ScaffoldLayout's; the dock and
 * every other floating piece are the [overlay], [bottom] is the room the caller gives, the header holds the status bar)
 * not ported: onInterceptTouchEvent, onTouchEvent, canDragView, ensureVelocityTracker, fling, onFlingFinished (HeaderBehavior's View touch handling; Modifier.scrollable on the header does the drag and the fling)
 * not ported: scroll, scrollRangeForDragFling, maxDragOffset, headerTopBottomOffset, topBottomOffsetForScrollingSibling (HeaderBehavior's View offsets; Compose scrolls the content's own state)
 * not ported: scrollable (Compose's own modifier, called as it is)
 * not ported: ExitUntilCollapsedScrollBehavior, onPreScroll, onPostFling (Material's own, used through TopAppBarDefaults.exitUntilCollapsedScrollBehavior; only its onPostScroll's sum is taken)
 * not ported: LargeTopAppBar (only its cross-fade of the two titles, see FloatingTop)
 * not ported: FadedEdgeBox (its gradient is softTopEdge's), getTopFadingEdgeStrength (its ratio is edgeStrength)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatingFrame(
    bottom: Dp,
    top: @Composable ColumnScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit = {},
    largeTitle: LargeTitle? = null,
    scroll: ScrollableState? = null,
    reverseLayout: Boolean = false,
    softEdge: Boolean = true,
    content: @Composable (PaddingValues) -> Unit
) {
    val density = LocalDensity.current
    val look = LocalGlass.current
    val backdrop = rememberGlassBackdrop()
    // The header's own height; with a large title, only the part above it (status bar and top row). Written while
    // the header is measured, before the content is, read when drawing and by the content's padding.
    val headerState = remember { mutableStateOf(0.dp) }
    val collapse = if (largeTitle != null) rememberTitleCollapse(scroll) else null
    // The header now: the part above the large title, plus the large title as far as it is open.
    val headerNow: () -> Dp = {
        headerState.value + if (collapse == null) 0.dp else with(density) { collapse.heightPx().toDp() }
    }
    // How far the content has scrolled from its top, in px; read only when drawing.
    val scrolled = remember { mutableFloatStateOf(0f) }
    // Taken from Material 3's ExitUntilCollapsedScrollBehavior nestedScrollConnection (onPostScroll
    // reading what the content consumed), keeping only the sum:
    // https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#ExitUntilCollapsedScrollBehavior
    val scrolledConnection = remember(scrolled) {
        object : NestedScrollConnection {
            // consumed is what the content itself scrolled (a fling's frames arrive here too, as
            // SideEffect scrolls): up is negative. This node sits inside the large title's, so
            // its post scroll sees the content's consumption only, not the title's collapse.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                scrolled.floatValue = (scrolled.floatValue - consumed.y).coerceAtLeast(0f)
                return Offset.Zero
            }
        }
    }
    val statusBarTop = WindowInsets.statusBars.getTop(density)
    val edgeStrength: () -> Float = {
        val fade = with(density) { headerNow().toPx() }
        if (fade.roundToInt() <= statusBarTop) 0f else (scrolled.floatValue / fade).coerceIn(0f, 1f)
    }
    // A drag on the header or on a floating piece drives the content's own state, as a drag on the
    // content does (see the doc above). Scrollable.kt's ScrollableDefaults.reverseDirection and flingBehavior.
    val dragScroll: Modifier = if (scroll != null) {
        val fling = ScrollableDefaults.flingBehavior()
        Modifier.scrollable(
            state = scroll,
            orientation = Orientation.Vertical,
            overscrollEffect = null,
            bringIntoViewSpec = PinnedHeaderSpec,
            reverseDirection = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Vertical, reverseLayout),
            flingBehavior = fling
        )
    } else Modifier
    // Create the backing value for the content padding. These values will be updated during measurement, but before
    // subcomposing the body content. Remembering and updating a single PaddingValues avoids needing to recompose when
    // the values change (ScaffoldLayout's own words). With a large title the padding follows the title as it
    // collapses instead (HeaderPadding, read where the content is laid out).
    val contentPadding = remember {
        object : PaddingValues {
            var paddingHolder by mutableStateOf(PaddingValues(0.dp))

            override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
                paddingHolder.calculateLeftPadding(layoutDirection)

            override fun calculateTopPadding(): Dp = paddingHolder.calculateTopPadding()

            override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
                paddingHolder.calculateRightPadding(layoutDirection)

            override fun calculateBottomPadding(): Dp = paddingHolder.calculateBottomPadding()
        }
    }
    val readableInset = LocalReadableInset.current
    val glassBackdrop = backdrop.takeIf { look != null }

    val topBar: @Composable () -> Unit = {
        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = readableInset)
                    .then(dragScroll)
            ) {
                Column {
                    // The content runs under the status bar, the panes start below it.
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    CompositionLocalProvider(LocalTitleCollapse provides collapse?.fraction) { top() }
                }
                if (collapse != null && largeTitle != null) LargeTitleBlock(largeTitle, collapse)
            }
        }
    }
    val body: @Composable () -> Unit = {
        // The fade is outside glassSource: the backdrop records the content whole. At rest the fade erases
        // nothing (edgeStrength is 0 until the content scrolls), so it is on from the first frame.
        Box(
            Modifier.fillMaxSize()
                .then(if (softEdge) Modifier.softTopEdge(headerNow, edgeStrength) else Modifier)
                .then(if (look != null) Modifier.glassSource(backdrop, look) else Modifier)
        ) {
            ProvideBounce {
                if (collapse == null) {
                    content(contentPadding)
                } else {
                    content(remember(collapse, bottom) { HeaderPadding(headerNow, bottom) })
                }
            }
        }
    }
    // What else floats over the content in glass, a message being written; in a box of the frame's size, so
    // its pieces align in it as they did in the frame's own Box.
    val floating: @Composable () -> Unit = {
        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop, LocalFrameScroll provides dragScroll) {
            Box(Modifier.fillMaxSize()) { overlay() }
        }
    }

    SubcomposeLayout(
        Modifier.fillMaxSize()
            // Material 3's exitUntilCollapsed: the scroll first collapses the large title, and opens
            // it again only once the content is back at its top. On the frame, not the content, so a
            // drag on the header does it too and drives the soft top edge below.
            .then(if (collapse != null) Modifier.nestedScroll(collapse.behavior.nestedScrollConnection) else Modifier)
            .nestedScroll(scrolledConnection)
    ) { constraints ->
        val layoutWidth = constraints.maxWidth
        val layoutHeight = constraints.maxHeight
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val topBarPlaceables = subcompose(FloatingFrameContent.TopBar, topBar).map { it.measure(looseConstraints) }
        val topBarHeight = topBarPlaceables.maxOfOrNull { it.height } ?: 0

        // Update the backing state for the content padding before subcomposing the body. With a large title the
        // header's height is the part above it: the large title's own height now is taken off.
        val aboveTitle = if (collapse == null) topBarHeight else topBarHeight - collapse.heightPx().roundToInt()
        headerState.value = aboveTitle.coerceAtLeast(0).toDp()
        contentPadding.paddingHolder = PaddingValues(top = topBarHeight.toDp(), bottom = bottom)

        val bodyContentPlaceables = subcompose(FloatingFrameContent.MainContent, body).map { it.measure(looseConstraints) }
        val overlayPlaceables = subcompose(FloatingFrameContent.Overlay, floating).map { it.measure(looseConstraints) }

        layout(layoutWidth, layoutHeight) {
            // Placing to have correct keyboard focus order and setting zIndex to control drawing order: the content
            // under the header, the overlay over both, as the frame's Box drew them.
            topBarPlaceables.forEach { it.place(0, 0, zIndex = TopBarZIndex) }
            bodyContentPlaceables.forEach { it.place(0, 0, zIndex = ContentZIndex) }
            overlayPlaceables.forEach { it.place(0, 0, zIndex = OverlayZIndex) }
        }
    }
}

// Z-indices for the different parts of the frame, as ScaffoldLayout's.
private const val ContentZIndex = 0f
private const val TopBarZIndex = 1f
private const val OverlayZIndex = 2f

private enum class FloatingFrameContent {
    TopBar,
    MainContent,
    Overlay,
}

/**
 * The vertical drag of the enclosing [FloatingFrame] (its content's scroll), empty where the frame was
 * given no state. A floating piece over the content (FloatingDock, an overlay's pane) applies it with
 * `.then(LocalFrameScroll.current)` so a drag that starts on it scrolls the content; a piece with drags
 * of its own (a slider, the dialpad) does not.
 */
val LocalFrameScroll = staticCompositionLocalOf<Modifier> { Modifier }

/**
 * A large title centred at the top of a screen, with an optional one-line [status] under it:
 * plain text on the page, no bar and no zone (it does nothing when tapped). Given to
 * [FloatingFrame]; as the content scrolls it shrinks and fades into [FloatingTop]'s small title.
 * Samsung One UI's and iOS's large titles, Material 3's LargeTopAppBar for the mechanics.
 */
@Immutable
class LargeTitle(val title: String, val status: String? = null)

/**
 * How far the large title has collapsed, 0 at rest to 1 once it is the small title; FloatingTop
 * reads it to fade its own title in. Null where the frame has no large title.
 */
val LocalTitleCollapse = staticCompositionLocalOf<(() -> Float)?> { null }

/**
 * Material 3's collapsing large top app bar, without its container: [behavior] is
 * TopAppBarDefaults.exitUntilCollapsedScrollBehavior (its nestedScrollConnection collapses the
 * bar before the content scrolls and opens it again only at the content's top, and settles it
 * half-way on release), [TopAppBarScrollBehavior.state]'s heightOffset runs from 0 (open) to
 * -[expandedPx] (collapsed), collapsedFraction is that over the limit. Source:
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#ExitUntilCollapsedScrollBehavior
 * (ExitUntilCollapsedScrollBehavior, TopAppBarState.collapsedFraction, LargeTopAppBar).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
private class TitleCollapse(val behavior: TopAppBarScrollBehavior, val expandedPx: Float) {
    val fraction: () -> Float = { behavior.state.collapsedFraction }

    /** The large title's height now. */
    fun heightPx(): Float = (expandedPx + behavior.state.heightOffset).coerceIn(0f, expandedPx)
}

/**
 * The canScroll of Material 3's exitUntilCollapsedScrollBehavior (its connection ignores a scroll when
 * this answers false): a page that fits keeps its large title on a drag, as Apple's Settings does; a page
 * that scrolls folds it. [state] is whether the content can scroll either way, null where the frame has no
 * scroll state: the title then folds as before.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#exitUntilCollapsedScrollBehavior
 */
internal fun canScroll(state: Boolean?): Boolean = state != false

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberTitleCollapse(scroll: ScrollableState?): TitleCollapse {
    val expandedPx = with(LocalDensity.current) { largeTitleHeight().toPx() }
    val state = rememberTopAppBarState(initialHeightOffsetLimit = -expandedPx)
    // Read at each drag, from the content's live state, not captured at composition.
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state,
        canScroll = { canScroll(scroll?.let { it.canScrollForward || it.canScrollBackward }) }
    )
    // LargeTopAppBar sets the limit from its own height, in its layout; a turn of the screen changes it here.
    SideEffect { if (state.heightOffsetLimit != -expandedPx) state.heightOffsetLimit = -expandedPx }
    return remember(behavior, expandedPx) { TitleCollapse(behavior, expandedPx) }
}

/**
 * The large title's height at rest: the title and its status line with a little room, never more
 * (the user, 2026-10-28: a quarter of the window left an empty band above the content on a phone).
 */
@Composable
private fun largeTitleHeight(): Dp {
    val window = LocalConfiguration.current
    return if (window.screenHeightDp < 480) 72.dp else 96.dp
}

/**
 * The large title and its status, centred in a block that shrinks with the scroll. The block keeps its
 * content's size and slides up as it shrinks; the title scales down and fades out over the first half of
 * the collapse while the small title fades in over the second (LargeTopAppBar's cross-fade).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LargeTitleBlock(spec: LargeTitle, collapse: TitleCollapse) {
    Column(
        Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val full = collapse.expandedPx.roundToInt()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, full))
                val height = collapse.heightPx().roundToInt()
                layout(placeable.width, height) { placeable.place(0, height - full) }
            }
            .graphicsLayer {
                val fraction = collapse.fraction()
                alpha = (1f - fraction * 2f).coerceIn(0f, 1f)
                scaleX = 1f - 0.3f * fraction
                scaleY = scaleX
            }
            .padding(horizontal = 24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            spec.title,
            style = MaterialTheme.typography.displaySmall,
            color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )
        if (spec.status != null) {
            Text(
                spec.status,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/**
 * The padding a frame with a large title gives its content: the top follows the header as it collapses,
 * as Material 3's Scaffold gives its content the top bar's current height.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Scaffold.kt#ScaffoldLayout
 */
private class HeaderPadding(private val top: () -> Dp, private val bottom: Dp) : PaddingValues {
    override fun calculateTopPadding(): Dp = top()
    override fun calculateBottomPadding(): Dp = bottom
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp
}

/**
 * What has scrolled under the first [height] of this element stays faded down to [height] and is
 * whole again [SoftEdgeLength] below it on an eased ramp (Haze's easedVerticalGradient): a gradient erased with BlendMode.DstOut
 * at the strength over an offscreen layer (FadedEdgeBox's layer, Haze's brush). Android's own recipe, FadedEdgeBox:
 * https://github.com/android/snippets/blob/main/compose/snippets/src/main/java/com/example/compose/snippets/graphics/GraphicsModifiersSnippets.kt#FadedEdgeBox
 * (region android_compose_graphics_faded_edge_example), with the gradient
 * placed at [height] instead of spanning the whole element ([height] is read when drawing,
 * so a header that collapses redraws without recomposing).
 *
 * The fade grows with the scroll as ScrollView.getTopFadingEdgeStrength does: 0 at rest, the
 * scroll offset over the fade length while under it, then 1
 * (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/widget/ScrollView.java#getTopFadingEdgeStrength).
 * [strength], 0 to 1, is read when drawing; at 0 nothing is erased, so a glow a page draws from
 * its top (HeroGlow) stays whole at rest. Shared: every list that scrolls under a header or a
 * panel's top edge fades with it, never a hard clip (the user, 2026-11-01).
 */
internal fun Modifier.softTopEdge(height: () -> Dp, strength: () -> Float): Modifier =
    this
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val s = strength()
            if (s <= 0f) return@drawWithContent
            // Faded down to the header's bottom, so every round button is covered whole (the row
            // has 8 dp of padding below them), whole again SoftEdgeLength below it (the user, 2026-10-31:
            // it stopped halfway down the buttons). Haze's brush runs alpha 1 at the header's bottom to 0
            // SoftEdgeLength below; erased with DstOut at [s] the mask is 1 - s at the bottom, 1 at the end.
            val end = height().toPx()
            drawRect(
                brush = Brush.easedVerticalGradient(
                    easing = EaseInOut,
                    startY = end,
                    endY = end + SoftEdgeLength.toPx()
                ),
                alpha = s,
                blendMode = BlendMode.DstOut
            )
        }

/**
 * The header's children are pinned, never the list's content: a focus inside the header must not scroll the list
 * through the header's dragScroll (ContentInViewNode#bringChildIntoView asks this spec).
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/gestures/BringIntoViewSpec.kt#BringIntoViewSpec
 * not ported: scrollAnimationSpec (platform: deprecated by androidx, no longer supported)
 * not ported: defaultCalculateScrollDistance, DefaultBringIntoViewSpec (platform: internal to androidx, ours asks no scroll)
 */
private val PinnedHeaderSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * softTopEdge mirrored: what lies beyond the last [height] above this element's bottom edge fades down to that
 * edge, whole again [SoftEdgeLength] above it on the same eased ramp ([height] 0 dp: the element's own bottom edge). A list cut by a zone fades at
 * that edge too, never a hard clip (the user, 2026-12-18, point 170). [strength], 0 to 1, is read when drawing:
 * 0 when nothing more lies beyond (the list cannot scroll that way), 1 when rows do, as FadedEdgeBox's bottom
 * gradient is drawn only while canScrollForward.
 * https://raw.githubusercontent.com/android/snippets/main/compose/snippets/src/main/java/com/example/compose/snippets/graphics/GraphicsModifiersSnippets.kt#FadedEdgeBox
 * not ported: FadingLazyComments, ListCommentItem (platform: the snippet's preview content only)
 */
internal fun Modifier.softBottomEdge(height: () -> Dp, strength: () -> Float): Modifier =
    this
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val s = strength()
            if (s <= 0f) return@drawWithContent
            val end = size.height - height().toPx()
            drawRect(
                brush = Brush.easedVerticalGradient(
                    easing = EaseInOut,
                    startY = end,
                    endY = end - SoftEdgeLength.toPx()
                ),
                alpha = s,
                blendMode = BlendMode.DstOut
            )
        }

/** The round actions at the top of a screen. */
val TopActionSize = 48.dp

/** The soft edges' ramp, the kit's round action (48 dp): two lines of body text, so a row under a title fades instead of reading cut (point 97). */
internal val SoftEdgeLength = TopActionSize

/*
 * Haze's eased gradient, as it is (Apache-2.0, Copyright 2024 Christopher Banes and the Haze project contributors):
 * https://raw.githubusercontent.com/chrisbanes/haze/main/sample/shared/src/commonMain/kotlin/dev/chrisbanes/haze/sample/Gradient.kt#easedVerticalGradient
 * Alpha runs from 1 at the start to 0 at the end along [easing].
 */
internal fun Brush.Companion.easedGradient(
    easing: Easing,
    start: Offset = Offset.Zero,
    end: Offset = Offset.Infinite,
    numStops: Int = 16,
): Brush {
    val colors = List(numStops) { i ->
        val x = i * 1f / (numStops - 1)
        Color.Black.copy(alpha = 1f - easing.transform(x))
    }

    return linearGradient(colors = colors, start = start, end = end)
}

internal fun Brush.Companion.easedVerticalGradient(
    easing: Easing,
    startY: Float = 0.0f,
    endY: Float = Float.POSITIVE_INFINITY,
    numStops: Int = 16,
): Brush = easedGradient(
    easing = easing,
    numStops = numStops,
    start = Offset(x = 0f, y = startY),
    end = Offset(x = 0f, y = endY),
)
