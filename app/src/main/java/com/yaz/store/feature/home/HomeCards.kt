package com.yaz.store.feature.home

// The rows of Home's two lists and the one state button of each. Sources:
// - the iOS App Store's lists (Apple's Apps and Updates tabs, seen for real): one compact row per app, the icon on the left, the name, a
//   one-line subtitle, the action button on the right, no line between rows here (ours: gaps only); Google Play's "Manage apps &
//   device" has the same compact rows;
// - GrapheneOS' App Store (MIT, https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/ui/PackageListAdapter.kt):
//   every app listed once with a single state button (Install, Update, Open) on its row, the whole row opening the app's page;
// - komi-store (Apache-2.0, https://github.com/komi-store/komi-store, feature/apps/presentation/.../components/AppItemCard.kt):
//   the icon, the name, a short description and an install button, whose body opens the details page;
// - Material 3's list anatomy (https://m3.material.io/components/lists/specs: leading image, headline, supporting text, trailing element)
//   as segmented tiles (https://m3.material.io/components/lists/guidelines, "use gaps for contained lists"; ui/component/SegmentedShapes.kt);
//   the wavy LinearWavyProgress for the download (Material 3 Expressive, https://m3.material.io/components/progress-indicators/overview);
// - the update card while a job runs: Google Play's download row (Cancel in the Install button's place) and GrapheneOS' App Store details
//   screen (progress and Cancel); the progress says itself once, the bar and its figure, no ring around the icon; the buttons are Material 3
//   Expressive's Medium size (androidx
//   compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ButtonMediumTokens.kt: ContainerHeight 56 dp,
//   LeadingSpace and TrailingSpace 24 dp, which is ButtonDefaults.ContentPadding's horizontal padding), their label titleMedium; the bar is
//   Modules' LinearWavyProgress with the thick strokes of androidx's LinearThickWavyProgressIndicatorSample
//   (compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/ProgressIndicatorSamples.kt: 8 dp strokes, Round caps,
//   Modifier.height(14.dp)).
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import java.text.NumberFormat
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.OwnUpdate
import com.yaz.store.data.catalog.ReleaseDetails
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.store.R
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.JobStep
import com.yaz.store.ui.component.BoldButton
import com.yaz.store.ui.component.LinearWavyProgress
import com.yaz.store.ui.component.LocalGroupLabelLines
import com.yaz.store.ui.component.QuietButton
import com.yaz.store.ui.component.CARD_CONTENT_END
import com.yaz.store.ui.component.CARD_CONTENT_START
import com.yaz.store.ui.component.SegmentedGap
import com.yaz.store.ui.component.ZoneSurface
import com.yaz.store.ui.component.cardPadding
import com.yaz.store.ui.component.entrancePop
import com.yaz.store.ui.component.rememberHaptics
import com.yaz.store.ui.glass.LocalGlass

/** What a row does with a tap, kept together so the screen passes one object down. */
class CardActions(
    val onPrimary: (AppStatus) -> Unit,
    val onOpen: (AppStatus) -> Unit,
    val onPage: (AppStatus) -> Unit,
    val onCancel: (String) -> Unit,
    /** The app's App info page in Android's settings: Enable of a disabled app, App info on its page. */
    val onInfo: (AppStatus) -> Unit = {}
)

/**
 * A list's heading, always shown, centred on the page (no zone: a title does nothing), then its apps, alphabetical, each on its own
 * card with the corner and the paddings of every app's list capsule (the kit's ListCapsule), SegmentedGap between them, no lines. In
 * two columns both lists have a title, so both start at the same height.
 */
@Composable
internal fun AppList(
    title: Int,
    apps: List<AppStatus>,
    jobs: List<InstallJob>,
    actions: CardActions,
    seen: MutableSet<String>,
    details: Map<String, ReleaseDetails> = emptyMap(),
    modifier: Modifier = Modifier,
    showTitle: Boolean = true
) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The first section's title sits on Home's top line instead (showTitle = false), see HomeContent.
        if (showTitle) SectionTitle(title)
        val sorted = HomeModel.sorted(apps)
        Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
            sorted.forEachIndexed { index, status ->
                AppRow(
                    status,
                    HomeModel.jobOf(status, jobs),
                    actions,
                    subtitle = status.entry.description,
                    // No version numbers (the user, 2026-10-30): the size of the download, only when an update waits.
                    size = if (status.state == AppState.UPDATE) HomeModel.sizeOf(status, details)?.let { Formatter.formatShortFileSize(context, it) } else null,
                    shape = MaterialTheme.shapes.extraLarge,
                    seen = seen,
                    popKey = "row/$title/${status.entry.packageName}",
                    popIndex = index
                )
            }
        }
    }
}

/**
 * A section's title on the page: centred, titleLarge, in the accent, a heading for TalkBack
 * (https://developer.android.com/develop/ui/compose/accessibility/semantics, heading()); Modules' SettingsSectionTitle centres its
 * titles the same way.
 */
@Composable
internal fun SectionTitle(title: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleLarge,
        // Bold as the kit's titles (FloatingTop, ui/component/FloatingPane.kt).
        fontWeight = FontWeight.Bold,
        color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = 6.dp).semantics { heading() }
    )
}

// The inset of a row's content inside its tile, shared with the orphan row of the queue (HomeScreen.kt) so both start on one line.
// The list capsule's own start and its room above and below (the kit's ListCapsule).
internal val RowSide = CARD_CONTENT_START
internal val RowVertical = CARD_CONTENT_END

// Where the text of a row starts: the row's side inset, the 56 dp icon and a 12 dp gap.
private val TextStart = RowSide + 56.dp + 12.dp

/**
 * One app as a tile: icon, name, its words, the update's size when given, the state button on the right; the whole tile is the tap that
 * opens the app's page, so it is its own zone, of [shape]. Its entrance pop ([seen], [popKey], [popIndex]) and its press
 * ripple follow that shape (ZoneSurface's clickable Surface clips to it). [below] sits under the row, aligned with the text;
 * [beforeButton] sits just before the button.
 */
@Composable
internal fun AppRow(
    status: AppStatus,
    job: InstallJob?,
    actions: CardActions,
    subtitle: String,
    size: String?,
    shape: Shape,
    seen: MutableSet<String>,
    popKey: String,
    popIndex: Int,
    below: (@Composable ColumnScope.() -> Unit)? = null,
    beforeButton: (@Composable () -> Unit)? = null
) {
    val active = job != null && job.step.active
    val haptics = rememberHaptics()
    val context = LocalContext.current
    ZoneSurface(
        shape = shape,
        onClick = {
            haptics.tick()
            actions.onPage(status)
        },
        modifier = Modifier.fillMaxWidth().entrancePop(seen, popKey, popIndex)
    ) {
    // Nothing jumps: the row's height follows what it holds (the progress line, the failed line) on the motion scheme's spatial spring,
    // androidx's animateContentSize, as Frontr's rows do (Frontr points 13, 49).
    // https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimationModifier.kt#animateContentSize
    Column(
        Modifier
            .fillMaxWidth()
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
            .padding(cardPadding()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // The icon and texts, then the state button, in androidx's FlowRow with two items at most on a line: the first is weighted, so
        // FlowRow breaks the line on its min intrinsic width (measureAndCache: "For weighted items, we continue to use their intrinsic
        // widths"), the icon slot, the gap and the longest word of the name or its words at the current size; when the line cannot hold
        // that and the button's own width, the button goes under the texts, at the end (horizontalArrangement's Alignment.End), and the
        // texts take the whole line. A word is then never cut.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/FlowLayout.kt#FlowRow
        // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/FlowLayout.kt#L1520-L1547
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            maxItemsInEachRow = 2
        ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // The icon keeps its 56 dp while a job runs, so nothing beside it moves; the progress is the line under the row alone (Progress).
            Box(Modifier.size(IconSlot), contentAlignment = Alignment.Center) {
                AppIcon(status, IconSlot)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                // The name and its words wrap between words, never cut (containers with text are adaptive, 2026-10-30).
                Text(
                    status.entry.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (size != null) {
                    Text(size, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
            if (active) {
                CancelButton(status.entry.packageName, actions.onCancel)
            } else if (beforeButton != null) {
                // The link and the button stay close, so the line of words keeps the room.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    beforeButton()
                    ActionButton(status, actions)
                }
            } else {
                ActionButton(status, actions)
            }
        }
        // The progress line starts at the card's content start, under the icon, and ends level with the button's end edge.
        if (job != null && active) Progress(job)
        val failed = job != null && job.step == JobStep.FAILED
        if (failed || below != null) {
            Column(Modifier.padding(start = TextStart - RowSide), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (job != null && failed) {
                    // The plain line in the error colour, no prefix; Copy details copies the technical text at once (GrapheneOS' App Store's
                    // ErrorDialog Copy, feature/home/ErrorDetails.kt), no pane opens.
                    Text(jobText(context, job), style = MaterialTheme.typography.bodyMedium, color = LocalGlass.current?.errorTint ?: MaterialTheme.colorScheme.error)
                    CopyDetailsButton(job)
                }
                below?.invoke(this)
            }
        }
    }
    }
}

// The 56 dp icon slot of a row, and Material 3 Expressive's Medium button height (ButtonMediumTokens.ContainerHeight, androidx
// compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ButtonMediumTokens.kt): the height is a minimum
// on the modifier given to BoldButton, whose GlassTarget passes it to the button, so the glass, the ripple and UpdateButton's glint share
// the same 56 dp bounds, and a label that wraps still grows the button. The 24 dp sides (LeadingSpace, TrailingSpace) are
// ButtonDefaults.ContentPadding's own. Update all and Cancel all (HomeUpdates.kt) and the app page's actions take the same two, as
// FlorisBoard's SetupPager puts heightIn(min = ButtonDefaults.MediumContainerHeight) on its buttons.
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Button.kt#ButtonDefaults
// (MediumContainerHeight = ButtonMediumTokens.ContainerHeight)
private val IconSlot = 56.dp
internal val MediumHeight = 56.dp

/**
 * The label of a Medium button: titleMedium (16 sp), wrapping between words; in a group, at the group's one size ([fontSize]) and
 * as many lines as the group's tallest label (the kit's LocalGroupLabelLines, BasicText's minLines), so the page's buttons have one
 * height in every row.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/BasicText.kt#BasicText
 * not ported: the rest of BasicText (selection, autoSize, the AnnotatedString form): Material's Text passes minLines to it.
 */
@Composable
internal fun MediumLabel(text: String, fontSize: TextUnit = TextUnit.Unspecified) {
    val minLines = if (fontSize.isSpecified) LocalGroupLabelLines.current else 1
    if (minLines > 1) {
        // minLines pads below the text: a silent, clear copy holds the group's height, the label is centred over it (the kit's TileLabel).
        Box(contentAlignment = Alignment.Center) {
            Text(text, Modifier.clearAndSetSemantics {}, color = Color.Transparent, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, fontSize = fontSize, minLines = minLines)
            Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, fontSize = fontSize)
        }
    } else {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, fontSize = fontSize)
    }
}

// The failed row's details button, moved out of AppRow so the app page has the same one:
// https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/feature/home/HomeCards.kt#L232-L250
// (its ErrorTemplate built from the job; the button copies at once through copyError, ErrorDetails.kt, where the pushed version opened
// GrapheneOS' ErrorDialog).
// not ported: the rest of that file (AppRow and the others stay where they are, edited in place)
@Composable
internal fun CopyDetailsButton(job: InstallJob, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    QuietButton(onClick = {
        copyError(
            context,
            ErrorTemplate(
                title = { ctx -> ctx.getString(R.string.error_not_installed, job.entry.label) },
                message = { ctx -> job.why ?: ctx.getString(R.string.job_failed_default) },
                details = { job.detail }
            )
        )
    }, modifier = modifier) { Text(stringResource(R.string.copy_details)) }
}

/** Cancel in the place of the state button while a job runs: BoldButton, not filled, at the Medium size, the kit's pill. */
@Composable
internal fun CancelButton(packageName: String, onCancel: (String) -> Unit, modifier: Modifier = Modifier) {
    BoldButton(
        onClick = { onCancel(packageName) },
        modifier = modifier.heightIn(min = MediumHeight)
    ) { MediumLabel(stringResource(R.string.cancel)) }
}

/** The button of an app's state at its natural width (a row's), or as [modifier] sets it (the app page's full width). */
@Composable
internal fun ActionButton(status: AppStatus, actions: CardActions, modifier: Modifier = Modifier, statusAlign: TextAlign = TextAlign.End) {
    val medium = modifier.heightIn(min = MediumHeight)
    when (val action = HomeModel.action(status)) {
        // Store's own row, up to date: no Open (it would only reopen Store), as GrapheneOS' App Store hides it for itself
        // (https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/ui/DetailsScreen.kt, UP_TO_DATE: pkgName != selfPkgName).
        // Every button the kit's default pill (ButtonDefaults' shapes), 56 dp at least.
        HomeModel.Action.Open -> if (!OwnUpdate.isOwn(status.entry.packageName)) {
            BoldButton(onClick = { actions.onOpen(status) }, modifier = medium) { MediumLabel(stringResource(R.string.action_open)) }
        }
        HomeModel.Action.Update -> UpdateButton(
            onClick = { actions.onPrimary(status) },
            label = stringResource(R.string.action_update),
            modifier = medium,
            labelStyle = MaterialTheme.typography.titleMedium
        )
        HomeModel.Action.Install -> BoldButton(onClick = { actions.onPrimary(status) }, modifier = medium, filled = true) { MediumLabel(stringResource(R.string.action_install)) }
        HomeModel.Action.HandOver -> BoldButton(onClick = { actions.onPrimary(status) }, modifier = medium) { MediumLabel(stringResource(R.string.action_hand_over)) }
        // A disabled app: Enable opens its App info page, as GrapheneOS' DetailsScreen does (DISABLED: btn_enable_package, appDetailsIntent).
        HomeModel.Action.Enable -> BoldButton(onClick = { actions.onInfo(status) }, modifier = medium, filled = true) { MediumLabel(stringResource(R.string.action_enable)) }
        // A status the person cannot act on is plain text at the row's end, no button (ui-rules 4: a zone means a tap), wrapping whole.
        is HomeModel.Action.Disabled -> Text(
            if (action.sdk > 0) stringResource(action.reason, HomeModel.androidName(LocalContext.current, action.sdk)) else stringResource(action.reason),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = statusAlign,
            modifier = modifier
        )
    }
}

/**
 * The one button of an app on its page: Open, Update, Install, Hand over, or the reason it cannot be had, full width at the Medium size.
 * While the queue works on the app it shows the progress line above a full-width Cancel; a failed try shows its reason above the button,
 * which is offered again.
 */
@Composable
internal fun StateButton(status: AppStatus, job: InstallJob?, actions: CardActions, modifier: Modifier = Modifier) {
    if (job != null && job.step.active) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Progress(job)
            CancelButton(status.entry.packageName, actions.onCancel, Modifier.fillMaxWidth())
        }
        return
    }
    // Centred as every text of the page; a failure's line has Home's Copy details under it.
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (job != null && job.step == JobStep.FAILED) {
            Text(
                jobText(LocalContext.current, job),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalGlass.current?.errorTint ?: MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            CopyDetailsButton(job)
        }
        ActionButton(status, actions, Modifier.fillMaxWidth(), statusAlign = TextAlign.Center)
    }
}

/** A round-capped stroke of [width], as LinearThickWavyProgressIndicatorSample builds its thick one (androidx material3 samples, ProgressIndicatorSamples.kt). */
@Composable
internal fun rememberRoundStroke(width: Dp): Stroke {
    val px = with(LocalDensity.current) { width.toPx() }
    return remember(px) { Stroke(width = px, cap = StrokeCap.Round) }
}

/**
 * The progress line of a running job: the percentage in a box as wide as the icon slot, so it sits centred under the icon, then the row's
 * 12 dp gap and Material 3 Expressive's thick wavy bar (Modules' LinearWavyProgress, from androidx material3's LinearWavyProgressIndicator,
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/WavyProgressIndicator.kt;
 * thick as LinearThickWavyProgressIndicatorSample: 8 dp strokes, Modifier.height(14.dp)) filling the rest of the width. Determinate with
 * the percentage while it downloads; indeterminate, the percentage slot empty, for the other active steps. TalkBack reads the step.
 */
@Composable
internal fun Progress(job: InstallJob, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val description = jobText(context, job)
    val thick = rememberRoundStroke(8.dp)
    // The figure in the screen's first locale, the configuration's as the composition has it, so it takes the digits of the words around
    // it (java.text.NumberFormat.getPercentInstance(Locale)); never the JVM's default.
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val downloading = job.step == JobStep.DOWNLOADING
        // fixed size: the slot is exactly the icon's width, so the figure sits centred under the icon; the figure may spill past it, never cut.
        Box(Modifier.width(IconSlot), contentAlignment = Alignment.Center) {
            if (downloading) {
                Text(
                    percent.format(job.progress.coerceIn(0f, 1f).toDouble()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(unbounded = true)
                )
            } else {
                // The empty slot keeps one line of the figure's style, as BasicText's minLines = 1 measures it
                // (androidx BasicText.kt#BasicText: "minimum number of visible lines"), so the row is as high in every active step;
                // nothing for TalkBack.
                Text(
                    "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    minLines = 1,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
        if (downloading) {
            LinearWavyProgress(
                progress = { job.progress.coerceIn(0f, 1f) },
                modifier = Modifier.weight(1f).height(14.dp),
                color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                stroke = thick,
                trackStroke = thick
            )
        } else {
            LinearWavyProgress(
                modifier = Modifier.weight(1f).height(14.dp),
                color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                stroke = thick,
                trackStroke = thick
            )
        }
    }
}
