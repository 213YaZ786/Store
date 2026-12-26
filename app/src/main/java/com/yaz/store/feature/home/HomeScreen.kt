package com.yaz.store.feature.home

// Home: the Updates zone when some app waits, then Installed and Available. Sources:
// - the frame and its floating glass panes are Files' (YAZ/Files at HEAD, feature/browse/BrowseScreen.kt): FloatingFrame with FloatingTop,
//   the content running under them; the pull to refresh is the readers' PullRevealBox (ui/component/PullIndicator.kt), on the list and
//   on the empty and failed states; Settings is a round action at the top line's end, as on Dialer's tabs;
// - a failure is one message per state, as Frontr's ErrorPanel on EmptyZone (a title, Try again): no list, the title centred with
//   Try again; a cached list, the same title as one centred line above it with a round Try again; no banner item, no second sentence;
// - the lists: GrapheneOS' App Store (MIT, https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/ui/MainScreen.kt)
//   lists every app with one state button; Google Play's updates zone sits on top (HomeUpdates.kt); two columns side by side from the
//   expanded width class (this app's navigation/WindowWidth.kt, Material's window size classes,
//   https://developer.android.com/develop/adaptive/large-screens/support-different-screen-sizes), one scroll under the other below it;
// - the state is hoisted so a test draws HomeContent with fixed data (https://developer.android.com/develop/ui/compose/state-hoisting);
// - the notification permission is asked at the first Install or Update tap with Compose's permission launcher
//   (https://developer.android.com/training/permissions/requesting, ActivityResultContracts.RequestPermission) on Android 13 and later;
// - Android's confirmation screen, when it asks (an app Store does not hold yet), is started by the screen that is in front, as AOSP's ApiDemos
//   InstallApkSessionApi starts EXTRA_INTENT from its activity
//   (https://android.googlesource.com/platform/development/+/refs/heads/main/samples/ApiDemos/src/com/example/android/apis/content/InstallApkSessionApi.java).
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.yaz.store.R
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.IconStore
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.JobStep
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.feature.app.appDetailsIntent
import com.yaz.store.feature.eggs.StoreEgg
import com.yaz.store.navigation.WidthClass
import com.yaz.store.ui.component.BoldIconButton
import com.yaz.store.ui.component.EmptyZone
import com.yaz.store.ui.component.FloatingAction
import com.yaz.store.ui.component.FloatingFrame
import com.yaz.store.ui.component.FloatingTop
import com.yaz.store.ui.component.LoadingMark
import com.yaz.store.ui.component.PageGutter
import com.yaz.store.ui.component.PullRevealBox
import com.yaz.store.ui.component.navigationBarBottom
import com.yaz.store.ui.component.rememberRefreshHaptics
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.icon.AppIcons
import org.koin.compose.koinInject

@Composable
fun HomeScreen(model: HomeViewModel, onOpenSettings: () -> Unit, onPage: (String) -> Unit) {
    val settings: SettingsStore = koinInject()
    val icons: IconStore = koinInject()
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    val afterTap = notificationAsker(context, settings)
    ConfirmWhileInFront(state.jobs)

    val opening by icons.generation.collectAsStateWithLifecycle()
    WithIcons(remember { PhoneIcons(context, icons) }, opening) {
        HomeContent(
            state,
            onRetry = model::load,
            onInstall = { if (model.install(it)) afterTap() },
            onUpdateAll = { if (model.updateAll() > 0) afterTap() },
            onCancel = model::cancel,
            onCancelAll = model::cancelAll,
            onOpen = { openApp(context, it) },
            onPage = { onPage(it.entry.packageName) },
            onOpenSettings = onOpenSettings,
            seen = model.popped
        )
    }
}

/**
 * The first Install or Update tap asks for the notification permission, once; the install goes on whatever the answer. The function it
 * returns is called after the tap.
 */
@Composable
fun notificationAsker(context: Context, settings: SettingsStore): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !settings.current.notificationsAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            settings.update { it.copy(notificationsAsked = true) }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Android's confirmation screen, once per entry, while this screen is in front. */
@Composable
fun ConfirmWhileInFront(jobs: List<InstallJob>) {
    val context = LocalContext.current
    val resumed by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = remember { mutableSetOf<Long>() }
    LaunchedEffect(jobs, resumed) {
        if (!resumed.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        jobs.filter { it.step == JobStep.CONFIRM && it.confirm != null && started.add(it.serial) }
            .forEach { job -> runCatching { context.startActivity(job.confirm) } }
    }
}

/**
 * Starts the app's launcher activity (PackageManager.getLaunchIntentForPackage,
 * https://developer.android.com/reference/android/content/pm/PackageManager#getLaunchIntentForPackage(java.lang.String)). An app with no
 * launcher entry (Keyboard hides its icon by default) opens as Android's Settings opens a keyboard: its InputMethodInfo's settings
 * activity with ACTION_MAIN (AOSP SettingsLib InputMethodPreference,
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SettingsLib/src/com/android/settingslib/inputmethod/InputMethodPreference.java);
 * anything else, its App info page (Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
 * https://developer.android.com/reference/android/provider/Settings#ACTION_APPLICATION_DETAILS_SETTINGS).
 */
fun openApp(context: Context, status: AppStatus) {
    val name = status.entry.packageName
    val keyboard = context.getSystemService(InputMethodManager::class.java)?.inputMethodList
        ?.firstOrNull { it.packageName == name && !it.settingsActivity.isNullOrEmpty() }
        ?.let { Intent(Intent.ACTION_MAIN).setClassName(name, it.settingsActivity) }
    val intent = context.packageManager.getLaunchIntentForPackage(name)
        ?: keyboard
        ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", name, null))
    runCatching { context.startActivity(intent) }
}

/** The screen for a state: stateless, so a test can draw it with fixed data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeState,
    onRetry: () -> Unit,
    onInstall: (AppStatus) -> Unit = {},
    onUpdateAll: () -> Unit = {},
    onCancel: (String) -> Unit = {},
    onCancelAll: () -> Unit = {},
    onOpen: (AppStatus) -> Unit = {},
    onPage: (AppStatus) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    seen: MutableSet<String> = remember { mutableSetOf() }
) {
    val context = LocalContext.current
    var egg by remember { mutableStateOf<Offset?>(null) }
    val askedRefresh = rememberRefreshHaptics(state.loading, state.error != null)
    val pull = rememberPullToRefreshState()
    val actions = remember(onInstall, onOpen, onPage, onCancel) { CardActions(onInstall, onOpen, onPage, onCancel, onInfo = { runCatching { context.startActivity(appDetailsIntent(it.entry.packageName)) } }) }
    // An entry of the queue whose app is not in the list read from GitHub (the list changed under it) keeps its row until it ends.
    val orphans = state.jobs.filter { job -> state.apps.none { it.entry.packageName == job.entry.packageName } }
    val empty = state.apps.isEmpty() && orphans.isEmpty()
    val error = state.error

    val homeList = androidx.compose.foundation.lazy.rememberLazyListState()
    // The width class is read from the window, as the top line's title depends on it (two columns or not): Compose's
    // LocalWindowInfo.containerDpSize (androidx compose/ui/platform/WindowInfo.kt), the window Home fills, with no
    // BoxWithConstraints (SubcomposeLayout) around the whole screen.
    val wide = WidthClass.of(LocalWindowInfo.current.containerDpSize.width) == WidthClass.EXPANDED
    val first = firstSection(state.apps, wide)
    val firstTitle = when (first) {
        HomeSection.UPDATES -> stringResource(R.string.updates_title)
        HomeSection.INSTALLED -> stringResource(R.string.installed_title)
        HomeSection.AVAILABLE -> stringResource(R.string.available_title)
        HomeSection.NONE -> null
    }
    FloatingFrame(
        // Nothing floats at the bottom: the list's end clears the navigation bar alone.
        bottom = navigationBarBottom(),
        scroll = homeList,
        top = {
            // Home's top line is the shared FloatingTop (ui/component/FloatingPane.kt, Files' BrowseScreen.kt frame): the first
            // section's title centred, the way to Settings in the trailing slot as on Dialer's tabs, in every state of the page.
            // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/feature/main/TabFrame.kt#TabFrame
            // No "Store" above the title and no state mark: the iOS App Store's account page leads with "Updates", Google Play's
            // "Manage apps & device" opens on its updates, GrapheneOS' AppStore has a plain toolbar title. The title is HomeTitle
            // (the easter egg's taps).
            FloatingTop(
                title = null,
                trailing = { FloatingAction(AppIcons.Settings, stringResource(R.string.settings), onOpenSettings) },
                center = firstTitle?.let { text -> { HomeTitle(text) { point -> egg = point } } }
            )
        },
        overlay = { egg?.let { StoreEgg(it) { egg = null } } }
    ) { padding ->
        when {
            empty && !state.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingMark(size = 72.dp) }
            // Pull works here too, so an empty or failed list is no dead end (Frontr's TimelineScreen, its failed state in a
            // PullRevealBox): a list, because the pull gesture needs something scrollable.
            empty -> PullRevealBox(
                isRefreshing = state.loading,
                onRefresh = {
                    askedRefresh()
                    onRetry()
                },
                modifier = Modifier.fillMaxSize(),
                state = pull
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
                ) {
                    item(key = "nothing") {
                        Box(Modifier.fillParentMaxHeight().fillMaxWidth(), contentAlignment = Alignment.Center) {
                            // One message per state, as Frontr's ErrorPanel (EmptyZone, a title, no icon, Try again): the failure's title,
                            // or "No apps yet"; no second line.
                            EmptyZone(
                                title = if (error != null) errorTitle(context, error) else stringResource(R.string.empty_title),
                                message = "",
                                icon = null,
                                actionLabel = stringResource(R.string.retry),
                                onAction = onRetry
                            )
                        }
                    }
                }
            }
            // The list pulled down uncovers the mark under the status bar, over the list's start.
            else -> PullRevealBox(
                isRefreshing = state.loading,
                onRefresh = {
                    askedRefresh()
                    onRetry()
                },
                modifier = Modifier.fillMaxSize(),
                state = pull
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 1100.dp).fillMaxSize()) {
                        HomeList(state, orphans, padding, wide, first, actions, onUpdateAll, onCancelAll, onRetry, seen, homeList)
                    }
                }
            }
        }
    }
}

/** The section whose title sits on Home's top line, or none. */
internal enum class HomeSection { UPDATES, INSTALLED, AVAILABLE, NONE }

/**
 * The first section of the page: Updates when any waits, else Installed, else Available. On a tablet showing Installed and Available side
 * by side (and no update) there is none: each column keeps its own centred title, so both lists start at the same height.
 */
internal fun firstSection(apps: List<AppStatus>, wide: Boolean): HomeSection {
    val installed = HomeModel.installed(apps).isNotEmpty()
    val available = HomeModel.available(apps).isNotEmpty()
    return when {
        HomeModel.updates(apps).isNotEmpty() -> HomeSection.UPDATES
        installed && available && wide -> HomeSection.NONE
        installed -> HomeSection.INSTALLED
        available -> HomeSection.AVAILABLE
        else -> HomeSection.NONE
    }
}

@Composable
private fun HomeList(
    state: HomeState,
    orphans: List<InstallJob>,
    padding: PaddingValues,
    wide: Boolean,
    first: HomeSection,
    actions: CardActions,
    onUpdateAll: () -> Unit,
    onCancelAll: () -> Unit,
    onRetry: () -> Unit,
    seen: MutableSet<String>,
    scrollState: androidx.compose.foundation.lazy.LazyListState
) {
    val context = LocalContext.current
    val error = state.error
    val updates = HomeModel.updates(state.apps)
    val installed = HomeModel.installed(state.apps)
    val available = HomeModel.available(state.apps)
    // One side inset down the whole page, the kit's PageGutter.
    val side = Modifier.padding(horizontal = PageGutter)
    val retry = stringResource(R.string.retry)
    LazyColumn(
        state = scrollState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Each item moves on LazyColumn's own placement animation when another comes or goes (LazyItemScope.animateItem), so nothing jumps.
        if (error != null) {
            item("error") {
                // A failure over a cached list: the list stays, and above it ONE centred line, the title Frontr's ErrorPanel shows, with a
                // round Try again (the kit's BoldIconButton); no second sentence, no time, no banner.
                Row(
                    side.animateItem().fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        errorTitle(context, error),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    BoldIconButton(onClick = onRetry) { Icon(AppIcons.Refresh, contentDescription = retry) }
                }
            }
        }
        items(orphans, key = { "job-${it.serial}" }) { OrphanRow(it, actions.onCancel, side.animateItem()) }
        if (updates.isNotEmpty()) {
            item("updates") {
                UpdatesZone(updates, state.jobs, state.details, actions, onUpdateAll, onCancelAll, seen, side.animateItem(), showTitle = first != HomeSection.UPDATES)
            }
        }
        item("lists") {
            val both = installed.isNotEmpty() && available.isNotEmpty()
            if (wide && both) {
                Row(side.animateItem().fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Both columns have their title, centred, so both lists start at the same height.
                    AppList(R.string.installed_title, installed, state.jobs, actions, seen, state.details, Modifier.weight(1f))
                    AppList(R.string.available_title, available, state.jobs, actions, seen, state.details, Modifier.weight(1f))
                }
            } else {
                Column(side.animateItem().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (installed.isNotEmpty()) {
                        AppList(R.string.installed_title, installed, state.jobs, actions, seen, state.details, showTitle = first != HomeSection.INSTALLED)
                    }
                    if (available.isNotEmpty()) {
                        AppList(R.string.available_title, available, state.jobs, actions, seen, state.details, showTitle = first != HomeSection.AVAILABLE)
                    }
                }
            }
        }
    }
}

// The row of a queue entry with no app in the list, drawn as a row of the list on no zone (it opens nothing): its name, its step,
// the progress and Cancel while it runs; no package name. Its content starts on the rows' own inset (RowSide, RowVertical, HomeCards.kt).
@Composable
private fun OrphanRow(job: InstallJob, onCancel: (String) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = RowSide, vertical = RowVertical), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(job.entry.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        // The step in words; the bar line under it (Progress) says the figure, so the words never say it a second time.
        Text(
            if (job.step == JobStep.DOWNLOADING && job.bytesTotal <= 0) stringResource(R.string.job_downloading_step)
            else jobText(LocalContext.current, job),
            style = MaterialTheme.typography.bodyMedium,
            color = if (job.step == JobStep.FAILED) LocalGlass.current?.errorTint ?: MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (job.step.active) {
            Progress(job)
            CancelButton(job.entry.packageName, onCancel, Modifier.align(Alignment.End))
        }
    }
}
