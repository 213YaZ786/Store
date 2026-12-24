package com.yaz.store.feature.app

// The page of one app. Sources:
// - Accrescent (Apache-2.0, https://github.com/accrescent/accrescent, app/src/main/java/app/accrescent/client/ui/screens/AppDetailsScreen.kt):
//   the centred header with the icon, the name and the short description;
// - GrapheneOS AppStore (MIT, https://github.com/GrapheneOS/AppStore, app/src/main/res/layout/details_screen.xml): the full width primary
//   action under the header, the available and the installed versions;
// - the Apple App Store's Information strip and Droid-ify's Version/Size strip (GPL-3.0, idea only): the facts strip;
// - Google Play's app page (Open and Uninstall side by side);
// - komi-store's details page (Apache-2.0, https://github.com/komi-store/komi-store, feature/details/presentation/.../DetailsRoot.kt):
//   the versions and sizes under the header;
// - the frame is Files' (YAZ/Files at HEAD, feature/settings/SettingsScreen.kt): FloatingFrame with FloatingTop, the app's name its title,
//   the content running under the panes;
// - Uninstall is Android's ACTION_DELETE with a package: URI, which needs REQUEST_DELETE_PACKAGES
//   (https://developer.android.com/reference/android/content/Intent#ACTION_DELETE,
//   https://developer.android.com/reference/android/Manifest.permission#REQUEST_DELETE_PACKAGES);
// - Source opens the repo page in the browser through ACTION_VIEW, only for an https address on github.com
//   (https://developer.android.com/reference/android/content/Intent#ACTION_VIEW).
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.BidiFormatter
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import android.content.pm.PackageManager
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import com.yaz.store.ui.component.QuietButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yaz.store.R
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.OwnUpdate
import com.yaz.store.data.catalog.ReleaseDetails
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.feature.home.AppIcon
import com.yaz.store.feature.home.CardActions
import com.yaz.store.feature.home.HomeModel
import com.yaz.store.feature.home.MediumHeight
import com.yaz.store.feature.home.MediumLabel
import com.yaz.store.data.install.JobStep
import com.yaz.store.feature.home.jobText
import com.yaz.store.feature.home.rememberRoundStroke
import com.yaz.store.ui.component.LinearWavyProgress
import androidx.compose.ui.semantics.contentDescription
import java.text.NumberFormat
import com.yaz.store.feature.home.StateButton
import androidx.compose.ui.text.style.TextAlign
import com.yaz.store.feature.home.detailsKey
import com.yaz.store.ui.component.BalancedFlow
import com.yaz.store.ui.component.BoldButton
import com.yaz.store.ui.component.LocalGroupLabelSize
import com.yaz.store.ui.component.FloatingFrame
import com.yaz.store.ui.component.FloatingTop
import com.yaz.store.ui.component.PageGutter
import com.yaz.store.ui.component.entrancePop
import com.yaz.store.ui.component.navigationBarBottom
import com.yaz.store.ui.glass.LocalGlass
import java.util.Date
import java.util.Locale

/** Stateless, so a test draws it with fixed data. */
@Composable
fun AppPageContent(
    status: AppStatus,
    job: InstallJob?,
    details: ReleaseDetails?,
    actions: CardActions,
    whatsNew: String? = null,
    /** The repo's full description at the release's tag (FullDescriptions), null when it has none. */
    description: String? = null,
    /** The labels of the permissions the waiting update asks and the installed app does not (newPermissions), empty for none. */
    newPermissions: List<String> = emptyList(),
    onUninstall: (AppStatus) -> Unit = {},
    onSource: (AppStatus) -> Unit = {},
    seen: MutableSet<String> = androidx.compose.runtime.remember { mutableSetOf() }
) {
    val context = LocalContext.current
    val entry = status.entry
    val busy = job != null && job.step.active
    val pageScroll = rememberScrollState()
    FloatingFrame(
        bottom = navigationBarBottom(),
        scroll = pageScroll,
        // The app's name is the page's one title, pinned on the top line as the kit draws a title (bare text, centred); no back
        // round action, the system back leaves the page; what scrolls under the top fades (FloatingFrame's softTopEdge).
        top = { FloatingTop(entry.label) }
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .verticalScroll(pageScroll)
                    .padding(horizontal = PageGutter),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Spacer(Modifier.height(padding.calculateTopPadding()))

                // The header does nothing, so no zone: a centred column, icon, short description (Accrescent's AppDetailsScreen); the
                // name is the pinned title above, never a second time here (ui-rules 25: one pinned title).
                Column(
                    Modifier.fillMaxWidth().entrancePop(seen, "page-head"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppIcon(status, 96.dp)
                    if (entry.description.isNotEmpty()) {
                        Text(entry.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }

                // The primary action full width under the header (GrapheneOS AppStore's details_screen.xml); only the buttons are taps.
                Column(Modifier.fillMaxWidth().entrancePop(seen, "page-actions", 1), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    val action = HomeModel.action(status)
                    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/DetailsScreen.kt#setupButtons
                    // The status of GrapheneOS' PackageState.Status that setupButtons reads (feature/app/AppPageScreen.kt).
                    val packageStatus = when {
                        busy -> Status.INSTALLING
                        status.installed == null || status.state == AppState.FOREIGN -> Status.NOT_INSTALLED
                        action == HomeModel.Action.Enable -> Status.DISABLED
                        status.state == AppState.UP_TO_DATE -> Status.UP_TO_DATE
                        else -> Status.OUT_OF_DATE
                    }
                    // Primary: StateButton (Install, Update, Hand over, the reason, Enable for a disabled app); while the queue works on the
                    // app, its progress line alone, Cancel going to the secondary group; an app that is up to date has Open instead, among the
                    // secondary buttons.
                    if (busy) PageProgress(job)
                    else if (packageStatus != Status.UP_TO_DATE) StateButton(status, job, actions, Modifier.fillMaxWidth())
                    // Under Update, one line naming what the update asks in more (F-Droid's and Play's new permissions on an update);
                    // nothing when it asks nothing new, while the queue works on the app, or when no update waits.
                    if (!busy && status.state == AppState.UPDATE && newPermissions.isNotEmpty()) {
                        Line(pluralStringResource(R.plurals.page_new_permissions, newPermissions.size, newPermissions.joinToString(", ")))
                    }
                    // Secondary: ONE flow, Open, App info, Uninstall, Source code and Cancel in the kit's BalancedFlow, measured and balanced,
                    // every one the kit's pill at the Medium size, one label size for the whole group (rememberGroupLabelSize) and one height
                    // (Frontr 59: a detail page's actions in one flow, one shape).
                    val secondary = (if (busy) listOf(R.string.cancel to { actions.onCancel(entry.packageName) }) else setupButtons(
                        packageStatus, OwnUpdate.isOwn(entry.packageName),
                        open = { actions.onOpen(status) },
                        appInfo = { actions.onInfo(status) },
                        uninstall = { onUninstall(status) }
                    )) + (R.string.page_source to { onSource(status) })
                    val labels = secondary.map { stringResource(it.first) }
                    BalancedFlow(
                        labels = labels,
                        style = MaterialTheme.typography.titleMedium,
                        floor = 96.dp,
                        gap = 8.dp,
                        side = 24.dp,
                        maxPerRow = 4,
                        fill = true
                    ) { index, tileModifier ->
                        BoldButton(onClick = secondary[index].second, modifier = tileModifier.heightIn(min = MediumHeight)) {
                            MediumLabel(labels[index], LocalGroupLabelSize.current)
                        }
                    }
                }

                // The facts, no zone: a value over its label, as the App Store's Information strip (Age, Category, Size...) and Droid-ify's
                // Version/Size strip (GPL-3.0, idea only), in androidx's FlowRow: three to a line while they fit, each weighted, and FlowRow
                // breaks a line on a weighted item's min intrinsic width (its longest word), so at 200 % they wrap instead of squeezing.
                // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/FlowLayout.kt#FlowRow
                // The offered version, or "installed → offered" when an update waits (GrapheneOS AppStore's details_screen.xml shows the
                // available and the installed versions), each version wrapped for the screen's first locale (versionChange below).
                val locale = LocalConfiguration.current.locales[0]
                val version = status.installed?.versionName.takeIf { status.state == AppState.UPDATE }
                    ?.let { versionChange(it, entry.versionName, locale) } ?: entry.versionName
                val facts = listOfNotNull(
                    R.string.page_version to version,
                    HomeModel.sizeOf(status, details?.let { mapOf(entry.detailsKey to it) }.orEmpty())?.let { R.string.page_size to Formatter.formatShortFileSize(context, it) },
                    details?.publishedAt?.let { R.string.page_released to DateFormat.getMediumDateFormat(context).format(Date(it.toEpochMilli())) }
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().entrancePop(seen, "page-facts", 2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    // The facts of a line sit on their bottoms, so their labels share one line whatever their values' heights
                    // (FlowRow's itemVerticalAlignment, "the cross axis/vertical alignment of an item").
                    itemVerticalAlignment = Alignment.Bottom,
                    maxItemsInEachRow = 3
                ) {
                    facts.forEach { (label, value) -> Fact(label, value, Modifier.weight(1f)) }
                }

                // What's new of the release, as F-Droid's UpdatableAppRow shows a version's notes; nothing when the repo has none.
                WhatsNew(whatsNew, Modifier.entrancePop(seen, "page-notes", 3))

                // The repo's full description, three lines then More (UpdatableAppRow's expanding text); nothing when the repo has none.
                FullDescription(description, Modifier.entrancePop(seen, "page-description", 4))

                // One plain line, no zone: who updates the app. No package name.
                installerWords(status)?.let { Line(stringResource(it)) }

                Spacer(Modifier.height(navigationBarBottom() + 16.dp))
            }
        }
    }
}

// Who updates the app, one line: Store, another installer, or someone else's signature. A foreign copy's state button already reads
// "Signed by someone else" (HomeModel.Action.Disabled), so the line is not drawn a second time (ui-rules 25: a heading per state).
internal fun installerWords(status: AppStatus): Int? = when {
    status.installed == null -> null
    status.state == AppState.FOREIGN -> null
    status.handOver -> R.string.installer_hand_over
    else -> R.string.installer_store
}

/**
 * A release's notes: the title "What's new" in titleMedium, then the text in bodyMedium, as F-Droid's UpdatableAppRow shows `whatsNew`
 * under an app; nothing at all when [whatsNew] is null. Centred, no zone (it does nothing).
 */
// https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/ui/apps/UpdatableAppRow.kt#UpdatableAppRow
// not ported: UpdatableAppRow's ListItem, BadgedBox, AsyncShimmerImage and VersionLine (the page has its own header and facts),
// the IconButton with ExpandIconArrow and VerticalAnimatedVisibility (500 characters at most are shown whole, nothing to expand),
// the Card (ui-rules 4 and 25: the text on the page, no zone)
// not ported: UpdatableAppRowPreview, UpdatableAppRowRtl (the previews: StoreScreenshotTest draws the page)
@Composable
private fun WhatsNew(whatsNew: String?, modifier: Modifier = Modifier) {
    if (whatsNew == null) return
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.page_whats_new),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = whatsNew,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

// https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/ui/apps/UpdatableAppRow.kt#UpdatableAppRow
// The repo's full description as UpdatableAppRow shows a version's notes: `isExpanded` remembered (saved, so a page left and opened again
// keeps it, ui-rules 24) and toggled by one button, the text in bodyMedium. Changes: the text is always there, folded to three lines while
// not expanded (Play's and the App Store's "more" on a description) instead of hidden; the IconButton with ExpandIconArrow becomes the kit's
// QuietButton saying More or Less, drawn only when three lines do not hold the text (TextLayoutResult.hasVisualOverflow); the
// VerticalAnimatedVisibility becomes animateContentSize on the motion scheme's spatial spring, so opening grows the text, nothing jumps.
// TalkBack reads the whole text folded too (a Text's semantics carry its whole string, whatever maxLines draws).
// not ported: UpdatableAppRow's ListItem, BadgedBox, BadgeIcon, AsyncShimmerImage and VersionLine (the page has its own header and facts),
// the Card and its padding (ui-rules 4 and 25: the text on the page, no zone), ListItemDefaults' selected colours (nothing is selected here)
// not ported: UpdatableAppRowPreview, UpdatableAppRowRtl (the previews: StoreScreenshotTest draws the page, Arabic included)
@Composable
private fun FullDescription(whatsNew: String?, modifier: Modifier = Modifier) {
    if (whatsNew == null) return
    var isExpanded by rememberSaveable(whatsNew) { mutableStateOf(false) }
    // Whether three lines cut the text, known from the folded layout and kept while expanded.
    var isCut by remember(whatsNew) { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            // Folded, the paragraphs' blank lines go so the three lines hold text, never a lone ellipsis; opened, the text as it is.
            text = if (isExpanded) whatsNew else whatsNew.replace(Regex("\n\n+"), "\n"),
            // Each paragraph read in its own script's direction (an English text on an Arabic phone keeps its full stops at the end).
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = if (isExpanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!isExpanded && it.hasVisualOverflow) isCut = true },
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(8.dp)
        )
        if (isCut) {
            QuietButton(onClick = { isExpanded = !isExpanded }, modifier = Modifier.heightIn(min = MediumHeight)) {
                MediumLabel(stringResource(if (isExpanded) R.string.page_less else R.string.page_more))
            }
        }
    }
}

// https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/install/SessionInstallManager.kt#SessionInstallManager
// canDoAutoUpdate weighs the version's packageManifest against what the phone says of the installed package: context.packageManager
// asked about packageName in a try, any failure (not installed, not visible) giving the safe answer. Here the permissions: the names the
// update's manifest asks that the installed package does not request (PackageInfo.requestedPermissions, GET_PERMISSIONS), in the
// manifest's order; every one when it requests none. Null when the package is not installed or the version's manifest was not read.
// not ported: isAutoUpdateSupported, isPreApprovalLikelyBroken, requestPreapproval, preapproval, install, requestUserConfirmation,
// getSessionParams, canDoAutoUpdate's targetSdk and installer checks, getInstallIntentSender, unregisterReceiver, safeSuspendCoroutine,
// installLegacy, SafeContinuation (Store's install path is the install kit's and data/install's; only the installed package is read here)
internal fun newPermissions(context: Context, packageName: String, packageManifest: List<String>?): List<String>? {
    val sourceInfo =
        try {
            context.packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            return null
        }
    val permissions = sourceInfo.requestedPermissions ?: return packageManifest
    return packageManifest?.filter { it !in permissions }
}

// https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/install/SessionInstallManager.kt#SessionInstallManager
// A permission as Android names it to people, asked of the package manager as canDoAutoUpdate asks it, in a try whose failure gives the
// fallback: the raw name's last part, for a permission Android does not know. [label] is the package manager's read (getPermissionInfo,
// then PermissionInfo.loadLabel), a canned one in a test.
internal fun permissionLabel(name: String, label: (String) -> CharSequence?): String {
    val info =
        try {
            label(name)?.toString()
        } catch (e: Exception) {
            null
        }
    return if (info.isNullOrBlank()) name.substringAfterLast('.') else info.trim()
}

// One column of the facts strip: a value over its label, both centred, wrapping between words (the App Store's Information strip,
// Droid-ify's Version/Size strip); read as one item by TalkBack (https://developer.android.com/develop/ui/compose/accessibility/merging-clearing).
@Composable
private fun Fact(label: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

// https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/text/BidiFormatter.java#unicodeWrap
// "installed → offered": each version wrapped by the platform's BidiFormatter for the locale (getInstance(Locale), unicodeWrap(String):
// the default heuristic, isolate true), so in a right-to-left context each stays one left-to-right run and the installed one comes first
// in the reading order; the arrow between them points the way of that reading order (U+2190 when the context is right-to-left,
// isRtlContext), as the glyph is not mirrored by the bidi algorithm.
// not ported: BidiFormatter's other methods (the platform's own class is called, not copied)
internal fun versionChange(installed: String, offered: String, locale: Locale): String {
    val formatter = BidiFormatter.getInstance(locale)
    val arrow = if (formatter.isRtlContext) "←" else "→"
    return formatter.unicodeWrap(installed) + " " + arrow + " " + formatter.unicodeWrap(offered)
}

// https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/feature/home/HomeCards.kt#Progress
// Home's progress line, laid out for the page as GrapheneOS App Store's details show a package's state under the header, on the details'
// own width (DetailsScreen.kt, bindViews: itemView.set(this, pkgState)). Progress's steps kept: the description from jobText for
// TalkBack on the merged block, the thick round stroke, the percentage in the screen's first locale, the wavy bar determinate while it
// downloads and indeterminate otherwise. Changes: a centred column instead of the row, the bar on the page's whole content width, and
// under it one line in bodyMedium, always there (the percentage while it downloads, the step's words otherwise), so the block keeps its
// height from step to step; no icon slot, as nothing stands above it on the page.
// not ported: Progress's icon-wide slot and its empty-line stand-in (replaced by the line under the bar); rememberRoundStroke is called,
// not copied
@Composable
internal fun PageProgress(job: InstallJob, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val description = jobText(context, job)
    val thick = rememberRoundStroke(8.dp)
    // The figure in the screen's first locale, as Progress formats it (java.text.NumberFormat.getPercentInstance(Locale)).
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    val downloading = job.step == JobStep.DOWNLOADING
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (downloading) {
            LinearWavyProgress(
                progress = { job.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(14.dp),
                color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                stroke = thick,
                trackStroke = thick
            )
        } else {
            LinearWavyProgress(
                modifier = Modifier.fillMaxWidth().height(14.dp),
                color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
                stroke = thick,
                trackStroke = thick
            )
        }
        Text(
            if (downloading) percent.format(job.progress.coerceIn(0f, 1f).toDouble()) else description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            minLines = 1
        )
    }
}

// A plain centred line under the facts.
@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

/** Uninstall: Android asks the person itself. */
fun uninstall(context: Context, status: AppStatus) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", status.entry.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** The repo page in the browser: an https address on github.com, nothing else. */
fun openSource(context: Context, status: AppStatus) {
    val uri = Uri.parse("https://github.com/${ReleaseNet.OWNER}/${status.entry.repo}")
    if (uri.scheme != "https" || uri.host != "github.com") return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
