package com.yaz.store.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.yaz.store.ui.glass.LocalGlass
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Settings as tiles, the one look of every app (SMS's, 2026-10-28; Dialer's iconTint). Each app lists its
// SettingsSection values, its tiles, and puts them in FloatingFrame with SettingsListDetail on a wide window
// and SettingsFoldedSections on a phone. Ported from SMS's and Dialer's SettingsScreen.kt (our own apps), which
// follow Android Quick Settings' tile, AOSP SystemUI QSTileViewImpl:
// https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileViewImpl.kt

/**
 * A group of settings: folded one under another on a phone, a list and the open one's page on a wide window.
 * [id] is what an app saves across a turn of the screen.
 */
class SettingsSection(val id: String, val title: String, val icon: ImageVector)

/** What a tile of Settings shows: an icon, a short name, and under it its state or value (Quick Settings' tile). */
sealed interface SettingsTile {
    val id: String
    val name: String
    val title: String
    val icon: ImageVector
    val summary: String
}

/**
 * A setting that is only a switch, shown as a tile. [name] is the short name on the tile, [title] the full
 * one (TalkBack), [summary] its one line (the tile shows its state, never the summary). A tap or a long press
 * toggles it. A tile that [enabled] is false depends on another setting that is off: it is not drawn at all
 * (isVisible), as iOS's Settings hides what another setting turns off.
 */
class SettingsSwitchTile(
    override val id: String,
    override val name: String,
    override val title: String,
    override val icon: ImageVector,
    override val summary: String,
    val checked: Boolean,
    val enabled: Boolean = true,
    // The second line in place of On / Off (QSTileViewImpl's secondaryLabel, the tile state's text); null keeps On / Off.
    val stateText: String? = null,
    val onChange: (Boolean) -> Unit
) : SettingsTile

/**
 * A setting that opens a choice, a page or a link, shown as a tile: [value] is its current value, the second
 * line (Quick Settings' secondary label, AOSP SystemUI QSTileViewImpl). A tap or a long press runs [onClick].
 * Without [onClick] (the version, Thanks) it is no tile: [title] and, under it, [summary] are drawn as text on the
 * page after the section's tiles (SettingsTileText), no zone, no tap. [iconTint] colours the icon (Dialer's
 * SIM protection level).
 */
class SettingsActionTile(
    override val id: String,
    override val name: String,
    override val title: String,
    override val icon: ImageVector,
    val value: String,
    override val summary: String,
    val iconTint: Color? = null,
    val onClick: (() -> Unit)? = null
) : SettingsTile

/**
 * The room the floating header takes. It shrinks as the large title collapses, so it is read when the
 * spacer is laid out: reading it in composition would redo the whole page on every frame of the scroll.
 */
@Composable
fun SettingsHeaderSpacer(padding: PaddingValues) {
    Spacer(Modifier.layout { _, constraints -> layout(constraints.minWidth, padding.calculateTopPadding().roundToPx()) {} })
}

/**
 * List-detail on a wide window: the sections as a list on the left, the chosen one's page on the right,
 * each pane scrolling on its own. The pattern of Android's large-screen canonical layout "list-detail" as the
 * Reply sample draws it (ReplyInboxScreen: a TwoPane of the list and the opened item when the content type is
 * DUAL_PANE, one page otherwise),
 * https://github.com/android/compose-samples/blob/main/Reply/app/src/main/java/com/example/reply/ui/ReplyListContent.kt
 * and androidx's ListDetailPaneScaffold
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/material3/adaptive/adaptive-layout/src/commonMain/kotlin/androidx/compose/material3/adaptive/layout/ListDetailPaneScaffold.kt)
 * for the roles, a library this build does not carry. The list takes a third (Reply splits in halves; a list of
 * four names needs less).
 */
@Composable
fun SettingsListDetail(
    padding: PaddingValues,
    sections: List<SettingsSection>,
    section: SettingsSection,
    onSection: (SettingsSection) -> Unit,
    detailScroll: ScrollState,
    detail: @Composable ColumnScope.() -> Unit
) {
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 8.dp)
        ) {
            SettingsHeaderSpacer(padding)
            Spacer(Modifier.height(24.dp))
            // The sections as a segmented list: SegmentedGap between the rows (see SectionListRow).
            Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
                sections.forEachIndexed { index, it ->
                    SectionListRow(it, index, sections.size, selected = it == section) { onSection(it) }
                }
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
        // The page starts at the top again for each section.
        key(section.id) {
            Column(
                Modifier
                    .weight(2f)
                    .fillMaxHeight()
                    .verticalScroll(detailScroll)
            ) {
                SettingsHeaderSpacer(padding)
                detail()
                Spacer(Modifier.height(24.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

/**
 * A section in the list of a wide window: its icon and name, the chosen one washed with the accent.
 * On a phone the same row heads a folded section: [expanded] says whether its tiles are open under it,
 * and TalkBack reads it as a button that is expanded or collapsed (a state description, as Compose's
 * accessibility guide gives a toggling control:
 * https://developer.android.com/develop/ui/compose/accessibility/semantics).
 * The rows form a segmented list: row [index] of [count] has its own tile, large outer corners on the first and
 * the last, small inner ones; the caller spaces the rows by SegmentedGap. segmentedShape and SegmentedGap are the
 * base kit's port of androidx material3's ListItemDefaults.segmentedShapes and ListTokens.SegmentedGap
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/ListItemDefaults.kt).
 */
@Composable
private fun SectionListRow(section: SettingsSection, index: Int, count: Int, selected: Boolean, expanded: Boolean? = null, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    ZoneSurface(
        // A tile of a segmented list (SegmentedShapes.kt, the base kit's port of androidx material3's
        // ListItemDefaults.segmentedShapes, source above).
        shape = segmentedShape(index, count),
        accent = selected,
        onClick = {
            haptics.tick()
            onClick()
        },
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                if (expanded == null) this.selected = selected
                else {
                    role = Role.Button
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
            }
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(section.icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(section.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp))
        }
    }
}

/**
 * A phone's Settings: the sections as the wide window's list shows them, all folded; a tap unfolds that
 * section's tiles right under its row (the others fold, so one is open at a time; a second tap folds it).
 * The tiles slide open with AnimatedVisibility's expandVertically + fadeIn, Compose's recipe for content that
 * appears under a header
 * (https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimatedVisibility.kt,
 * https://developer.android.com/develop/ui/compose/animation/composables-modifiers#animatedvisibility).
 * The fold and the unfold read the theme's motion scheme (MotionScheme.expressive() in every app's theme): the height on its
 * defaultSpatialSpec, the fade on its defaultEffectsSpec, so a section folding while another unfolds move on one spring.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
 * not ported: MotionScheme's standard(), fast and slow specs (the theme is expressive; the tiles' block is neither a small part nor slow)
 *
 * A section opened under an open one: the one above folds, so the tapped heading rides up, out from under the
 * finger. Once the unfold has finished (its MutableTransitionState's targetState and isIdle, the sample's signal for
 * an animation that follows an enter), the opened heading and its first tiles are brought back into the page's view
 * through Compose's own door: a BringIntoViewRequester on the section and bringIntoView with a Rect, the page's
 * verticalScroll scrolling the least it can, following the fold while it still moves. The Rect starts [padding]'s top
 * above the heading, so the heading lands under the floating header, never behind it, and is no taller than the window
 * less that room twice, so it always fits.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/relocation/BringIntoViewRequester.kt#BringIntoViewRequester
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/samples/src/main/java/androidx/compose/foundation/samples/BringIntoViewSamples.kt#BringPartOfComposableIntoViewSample
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedVisibilitySamples.kt#AnimateMainContent
 * not ported: bringIntoView, BringIntoViewRequesterImpl, BringIntoViewRequesterElement, BringIntoViewRequesterNode (platform: used from Compose foundation itself)
 * not ported: BringPartOfComposableIntoViewSample, AnimateMainContent (in ui/component/SettingsTiles.kt#SettingsFoldedSections)
 */
@Composable
fun SettingsFoldedSections(
    sections: List<SettingsSection>,
    open: SettingsSection?,
    onOpen: (SettingsSection?) -> Unit,
    padding: PaddingValues = PaddingValues(),
    tilesOf: @Composable (SettingsSection) -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    Column {
        sections.forEachIndexed { index, which ->
            val expanded = which == open
            val bringIntoViewRequester = remember { BringIntoViewRequester() }
            val mainContentVisible = remember { MutableTransitionState(expanded) }.apply { targetState = expanded }
            var size by remember { mutableStateOf(IntSize.Zero) }
            Column(Modifier.bringIntoViewRequester(bringIntoViewRequester).onSizeChanged { size = it }) {
                // The rows are a segmented list: SegmentedGap above every row but the first (SegmentedShapes.kt).
                Box(Modifier.padding(start = 16.dp, end = 16.dp, top = if (index > 0) SegmentedGap else 0.dp)) {
                    SectionListRow(which, index, sections.size, selected = expanded, expanded = expanded) {
                        onOpen(if (expanded) null else which)
                        if (!expanded) coroutineScope.launch {
                            // Once the section is open and no animation is pending.
                            snapshotFlow { mainContentVisible.targetState && mainContentVisible.isIdle }.first { it }
                            with(density) {
                                val room = padding.calculateTopPadding().toPx()
                                val rect = Rect(0f, -room, size.width.toFloat(), minOf(size.height.toFloat(), windowHeight - 2 * room))
                                bringIntoViewRequester.bringIntoView(rect)
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visibleState = mainContentVisible,
                    enter = expandVertically(motionScheme.defaultSpatialSpec<IntSize>()) + fadeIn(motionScheme.defaultEffectsSpec<Float>()),
                    exit = shrinkVertically(motionScheme.defaultSpatialSpec<IntSize>()) + fadeOut(motionScheme.defaultEffectsSpec<Float>())
                ) {
                    // Room around the grid so the tiles' soft shadows are not cut while it slides.
                    Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) { tilesOf(which) }
                }
            }
        }
    }
}

/** A section's name, centred, on the page: it does nothing, so it has no zone. */
@Composable
fun SettingsSectionTitle(title: String) {
    // Centred and at title size: a heading names what lies below.
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 10.dp)
    )
}

/**
 * Whether a tile is drawn, androidx Preference's isVisible: a preference that depends on another follows it
 * (onDependencyChanged sets mDependencyMet from the other's shouldDisableDependents, so isEnabled turns false). The
 * preference library keeps it dimmed; iOS's Settings hides it, and so does this grid (the user, 2026-12-02): a switch
 * tile whose dependency is not met ([SettingsSwitchTile.enabled] false) is visible false, left out of the grid as
 * setVisible(false) leaves a preference out of the adapter, so the rows are laid out without it.
 * https://github.com/androidx/androidx/blob/androidx-main/preference/preference/src/main/java/androidx/preference/Preference.java#onDependencyChanged
 * https://github.com/androidx/androidx/blob/androidx-main/preference/preference/src/main/java/androidx/preference/Preference.java#setVisible
 * not ported: onDependencyChanged's notifyDependencyChange and notifyChanged (the app gives every tile its state at each
 * composition, so nothing is told: the grid is drawn again), setVisible's mListener (the same)
 */
internal fun SettingsTile.isVisible(): Boolean = this !is SettingsSwitchTile || enabled

/**
 * The tiles of a section, in equal cells, 2 columns on a phone upright, 3 then 4 as the
 * room grows (a cell is at least 160 dp, and at least the widest word of the names plus the tile's
 * padding, measured at the current font scale and language, so a 200 % font or a long German word
 * makes fewer columns, down to one, instead of a cut name). The cells of Android's Quick Settings: AOSP
 * SystemUI's TileLayout (equal cells, the column count from the window's size class),
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/TileLayout.java
 * The word is measured with TextMeasurer
 * (https://developer.android.com/develop/ui/compose/text/measure-text-layout).
 * A last row that is not full is centred, so no side is left empty.
 * Only the visible tiles take a cell (isVisible: a tile another setting turns off is not there, the rows balanced
 * without it), and only those that act (isSelectable); a tile with nothing to open follows the grid as the page's
 * text (SettingsTileText). A tap or a long press does what the tile does.
 */
@Composable
fun SettingsTileGrid(tiles: List<SettingsTile>) {
    val shown = tiles.filter { it.isVisible() }
    val cells = shown.filter { it.isSelectable() }
    Column(Modifier.fillMaxWidth()) {
        if (cells.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val style = MaterialTheme.typography.labelLarge
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            // The widest word measured at the floor the names may shrink to (ReadableMinSize at the current font scale): the
            // columns never count on a size under it, so a word that does not fit there gets fewer columns, never a cut.
            val wordPx = remember(cells.map { it.name }, style, density) {
                cells.maxOfOrNull { tile ->
                    tile.name.split(' ').filter { it.isNotEmpty() }
                        .maxOfOrNull { measurer.measure(it, style.copy(fontSize = ReadableMinSize), softWrap = false, maxLines = 1).size.width } ?: 0
                } ?: 0
            }
            // The tile's own padding is 12 dp each side.
            val wordNeed = with(density) { wordPx.toDp() } + 24.dp
            val cellMin = maxOf(160.dp, wordNeed)
            // GridCells.Adaptive's count (androidx LazyGridDsl.kt#Adaptive): (available + spacing) / (minSize + spacing).
            val fit = ((maxWidth + 12.dp) / (cellMin + 12.dp)).toInt()
            // Two columns whenever the widest word fits in half the width, as before; fewer only when it does not.
            val most = (if (fit < 2 && (maxWidth - 12.dp) / 2 >= wordNeed) 2 else fit).coerceIn(1, 4)
            // The rows balanced as BalancedFlow.kt's perRowFor (lines the fit needs, tiles shared evenly); one line keeps its cell.
            val lines = ((cells.size + most - 1) / most).coerceAtLeast(1)
            val columns = if (lines > 1) ((cells.size + lines - 1) / lines).coerceIn(1, most) else most
            // The cell is a column's share of the width, whatever the row holds.
            val cell = (maxWidth - 12.dp * (columns - 1)) / columns
            // One size for the names of the whole section, from the cell's text width (the tile's padding is 12 dp
            // each side): rememberGroupLabelSize, the ladder of TextAutoSize.StepBased asked of the section at once.
            val nameSize = rememberGroupLabelSize(cells.map { it.name }, style, cell - 24.dp)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                cells.chunked(columns).forEach { row ->
                    // The tiles of a row are as tall as the tallest (a value on two lines).
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                    ) {
                        row.forEach { tile ->
                            val tileModifier = Modifier.width(cell).fillMaxHeight()
                            when (tile) {
                                is SettingsSwitchTile -> SwitchTileView(tile, nameSize, tileModifier)
                                is SettingsActionTile -> ActionTileView(tile, nameSize, tileModifier)
                            }
                        }
                    }
                }
            }
        }
        shown.filterIsInstance<SettingsActionTile>().filterNot { it.isSelectable() }.forEach { SettingsTileText(it) }
    }
}

/**
 * One switch as a tile of glass, as a Quick Settings tile: the icon over the name, the state under it.
 * Android's QSTileViewImpl (icon, label, secondary label; TalkBack reads a Switch, checked or not, with its
 * state description),
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileViewImpl.kt
 * A tap toggles and a long press toggles the same way (the user, 2026-12-02: a plain switch, no dialog), as
 * QSTileImpl.click hands a tap to the tile's handleClick and handleSecondaryClick defaults to that same click
 * (TileFace runs the long press). A tile another setting turns off is not drawn (isVisible), so every tile shown
 * toggles.
 * https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileImpl.java#click
 * not ported: click's metrics, UI event and QS logs and its falsing check (a tap in an app's own page), its message
 * to the tile's handler (the toggle runs at once)
 * Active tiles are washed with the accent (ZoneSurface accent). The tap target is the transparent
 * inner area, as Modules' glass note asks; TalkBack gets a switch with its full name and its state.
 */
@Composable
private fun SwitchTileView(tile: SettingsSwitchTile, nameSize: TextUnit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val on = tile.checked
    val state = tile.stateText ?: if (on) "On" else "Off"
    TileFace(
        nameSize = nameSize,
        icon = tile.icon,
        name = tile.name,
        state = state,
        on = on,
        modifier = modifier,
        onClick = {
            haptics.toggle(!on)
            tile.onChange(!on)
        },
        semantics = {
            contentDescription = tile.title
            role = Role.Switch
            toggleableState = ToggleableState(on)
            stateDescription = state
        }
    )
}

/**
 * One setting that opens something, as a tile of the same look: the icon, the name, its current value as the
 * second line (QSTileViewImpl's secondary label), never "On" and never in the accent: only a switch that is on
 * is. A tap or a long press does what the row's tap did ([SettingsActionTile.onClick]; the grid gives this view
 * only a tile that has one, isSelectable). TalkBack gets a button with the full name and the value as its state.
 */
@Composable
private fun ActionTileView(tile: SettingsActionTile, nameSize: TextUnit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    TileFace(
        nameSize = nameSize,
        icon = tile.icon,
        iconTint = tile.iconTint,
        name = tile.name,
        state = tile.value,
        on = false,
        modifier = modifier,
        onClick = {
            haptics.tick()
            tile.onClick?.invoke()
        },
        semantics = {
            contentDescription = tile.title
            role = Role.Button
            stateDescription = tile.value
        }
    )
}

/**
 * The look of a tile, a Quick Settings tile: the icon over the name, the state or value under it on one or
 * two lines. Android's QSTileViewImpl (icon, label, secondary label),
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileViewImpl.kt
 * Active tiles ([on]) are washed with the accent (ZoneSurface accent). The tap target is the transparent
 * inner area, as Modules' glass note asks. [iconTint] colours the icon (Dialer's SIM protection level).
 * [stateColor] colours the second line (SetupTiles: an error), [below] draws under it (SetupTiles: a check, a progress);
 * both are SetupTiles', every other tile leaves them out.
 * A long press runs [onClick] too: QSTileImpl.longClick hands the tile to handleLongClick, which opens the setting
 * itself (getLongClickIntent), never a pane about it; here the setting itself is what the tap does. TalkBack names
 * the long press in its own words (no label).
 * https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileImpl.java#longClick
 * not ported: longClick's metrics, UI event and QS logs and its falsing check (a press in an app's own page), its
 * message to the tile's handler (the action runs at once)
 */
@Composable
internal fun TileFace(
    icon: ImageVector,
    name: String,
    state: String,
    on: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    semantics: SemanticsPropertyReceiver.() -> Unit,
    nameSize: TextUnit,
    iconTint: Color? = null,
    stateColor: Color? = null,
    below: (@Composable () -> Unit)? = null
) {
    // SystemUI's own sizes (res/values/dimens.xml: qs_tile_height 80dp, qs_corner_radius 28dp): a tile is
    // as tall as its content needs, not square, so a section fits on one screen; our icon stands over the
    // name instead of beside it, hence 96 dp at least.
    val shape = RoundedCornerShape(28.dp)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    ZoneSurface(shape = shape, accent = on, modifier = modifier.heightIn(min = 96.dp)) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .combinedClickable(
                    onLongClickLabel = null,
                    onLongClick = onClick,
                    onClick = onClick
                )
                .semantics(mergeDescendants = true, properties = semantics)
                .padding(12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = iconTint ?: if (on) LocalContentColor.current else quiet
            )
            // The name wraps between words, whatever the language or font, at the one size the section's
            // tiles share ([nameSize], rememberGroupLabelSize: the ladder of TextAutoSize.StepBased,
            // https://developer.android.com/develop/ui/compose/text/autosize, asked of the whole section).
            val nameStyle = MaterialTheme.typography.labelLarge
            BasicText(
                name,
                style = nameStyle.copy(color = LocalContentColor.current, textAlign = TextAlign.Center, fontSize = nameSize),
                modifier = Modifier.padding(top = 6.dp)
            )
            // The state in the name's style and size (labelLarge), told apart by colour only,
            // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Typography.kt#Typography
            BasicText(
                state,
                style = nameStyle.copy(
                    color = stateColor ?: quiet,
                    textAlign = TextAlign.Center,
                    fontSize = nameSize
                ),
                // Point 50: never ellipsised, the state wraps whole at 200 %.
                modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {}
            )
            below?.invoke()
        }
    }
}

/**
 * Whether a tile acts, androidx Preference's isSelectable: onBindViewHolder makes the item clickable only when it is
 * (setClickable(selectable)), as ComposePreference's BasicPreference adds clickable only when there is an onClick. A
 * switch tile always toggles; an action tile acts only with its [SettingsActionTile.onClick].
 * https://github.com/androidx/androidx/blob/androidx-main/preference/preference/src/main/java/androidx/preference/Preference.java#isSelectable
 * https://github.com/zhanghai/ComposePreference/blob/master/preference/src/commonMain/kotlin/BasicPreference.kt#L58-L72
 */
internal fun SettingsTile.isSelectable(): Boolean = this !is SettingsActionTile || onClick != null

/**
 * A tile with nothing to open (the version, Thanks) is no tile (the user, 2026-12-02: no pane that only shows text):
 * after the section's tiles, its title and its summary are text on the page, no zone, no tap, centred, PageGutter at
 * the sides. ComposePreference's Preference draws its text so (its textContainer): a Column of the title in the
 * title's style, then, when there is one, the summary in the summary's colour and style; its preferenceTheme's roles
 * become titleMedium, bodyMedium and onSurfaceVariant. An empty summary draws nothing.
 * Copyright 2023 Google LLC, Apache License 2.0, translated from
 * https://github.com/zhanghai/ComposePreference/blob/master/preference/src/commonMain/kotlin/Preference.kt#L68-L98
 * https://github.com/zhanghai/ComposePreference/blob/master/preference/src/commonMain/kotlin/PreferenceTheme.kt#preferenceTheme
 * not ported: preferenceTheme's category, icon, spacing and divider roles (the page's text has no icon, widget or
 * divider), the icon and widgetContainer paddings and disabledOpacity (it never depends on another setting),
 * LocalPreferenceTheme (MaterialTheme's roles at once)
 */
@Composable
private fun SettingsTileText(tile: SettingsActionTile) {
    val titleTextStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center)
    val summaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    val summaryTextStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PageGutter, end = PageGutter, top = 16.dp)
            // TalkBack reads the title and its line as one.
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ProvideTextStyle(value = titleTextStyle) { Text(tile.title) }
        if (tile.summary.isNotEmpty()) {
            CompositionLocalProvider(LocalContentColor provides summaryColor) {
                ProvideTextStyle(value = summaryTextStyle) { Text(tile.summary) }
            }
        }
    }
}

// not ported: SwitchDialog, InfoDialog, SettingsTileDialogs (a pane of a title, a line and Done, gone on 2026-12-02: a
// tile's tap or long press does what the tile does, a tile another setting turns off is not drawn, and a tile with
// nothing to open is the page's text)
