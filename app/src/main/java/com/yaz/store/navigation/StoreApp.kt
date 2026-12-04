package com.yaz.store.navigation

// Ported from Files (YAZ/Files at HEAD, navigation/FilesApp.kt), itself from Calculator (https://github.com/213YaZ786/Calculator, navigation/CalculatorApp.kt):
// the NavHost (its predictive pop on: the base kit's PlainBack is not called). Store's routes: Home, an app's page, Settings; the guide is no route, it is drawn over them
// (as Frontr's welcome, below). The ViewModel of Home belongs to the activity (androidx.lifecycle.viewmodel.compose.viewModel with the activity as owner,
// https://developer.android.com/topic/libraries/architecture/viewmodel/viewmodel-factories), so the list and the queue are read once for every
// screen. A route with an argument is Navigation Compose's own recipe (https://developer.android.com/guide/navigation/design#compose).
import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yaz.store.AppInfoIntent
import com.yaz.store.R
import com.yaz.store.data.catalog.Catalog
import com.yaz.store.data.catalog.Openings
import com.yaz.store.data.catalog.PackageChanges
import com.yaz.store.data.install.ConfirmNotices
import com.yaz.store.data.install.InstallQueue
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.feature.app.AppPageScreen
import com.yaz.store.feature.home.HomeModel
import com.yaz.store.feature.home.HomeScreen
import com.yaz.store.feature.home.HomeViewModel
import com.yaz.store.feature.settings.SettingsScreen
import com.yaz.store.feature.setup.SetupScreen
import com.yaz.store.ui.component.DockClearance
import com.yaz.store.ui.component.DockItem
import com.yaz.store.ui.component.FloatingDock
import com.yaz.store.ui.component.LocalDockPadding
import com.yaz.store.ui.component.SideDockClearance
import com.yaz.store.ui.component.StartRevealOverlay
import com.yaz.store.ui.component.StartRevealState
import com.yaz.store.ui.component.rememberHaptics
import com.yaz.store.ui.component.startRevealHole
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.LocalGlassBackdrop
import com.yaz.store.ui.glass.glassGround
import com.yaz.store.ui.glass.glassSource
import com.yaz.store.ui.glass.rememberGlassBackdrop
import com.yaz.store.ui.icon.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** The dock's places: Apps (Home) and Settings. */
private const val TABS = 2

object Routes {
    const val HOME = "home"
    const val APP = "app/{package}"
    fun app(packageName: String) = "app/" + android.net.Uri.encode(packageName)
}

/**
 * Store's frame: the NavHost, and the guide over it while it is open, as Frontr's FrontrApp draws its welcome over the tabs.
 * The guide opens by itself until it was once closed (setupDone), and again from Settings' Guide. Start (Done) closes it
 * and the app opens from the button outward: StartReveal's hole in the guide, its ripple above.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#FrontrApp
 * Its tabs, pager and dock come over as Store's two places (Apps, Settings), its NavHost's scale and fade too.
 * not ported: FrontrApp's update prompt, link sheet, Subreddits' landing, shared transitions and lastTab (Frontr's own screens and
 * settings), the predictive back's shrink of the tabs (Store's back on the tabs is Settings to Apps, then the system's; the
 * NavHost's own predictive pop follows the gesture from the app's page), clearsPill (Store has no reading column: on the side the
 * pages always clear the dock), Readable (Frontr's reading width: the guide keeps its own 720 dp)
 */
@Composable
fun StoreApp(showApp: String? = null, onShown: () -> Unit = {}) {
    val nav = rememberNavController()
    val store: SettingsStore = koinInject()
    val context = LocalContext.current
    val catalog: Catalog = koinInject()
    val queue: InstallQueue = koinInject()
    val openings: Openings = koinInject()
    val changes: PackageChanges = koinInject()
    val model: HomeViewModel = viewModel(context as ComponentActivity) { HomeViewModel(context.applicationContext as Application, catalog, queue, openings, changes) }
    // Each time the app comes to the front: the account and the phone are read again (an unchanged answer comes from the ETag cache); not forced,
    // a load that ended well less than 5 s ago stands (GrapheneOS' requestRepoUpdate throttle). A pull or Retry forces.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { model.load(force = false) }

    // FrontrApp's welcome over the app, its showWelcome, startReveal, revealing and closeWelcome:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#FrontrApp
    // not ported: FrontrApp (its name: StoreApp is its port here)
    // not ported: show (Frontr's opening of a Reddit link, no link opens in Store)
    // The guide opens by itself until it was once closed. Saveable, so turning the device keeps it open.
    var showWelcome by rememberSaveable { mutableStateOf(!store.current.setupDone) }

    // The guide stays drawn while the app opens from the Start button outward. Not saved: a turn of the screen ends it.
    val startReveal = remember { StartRevealState() }
    var revealing by remember { mutableStateOf(false) }
    LaunchedEffect(revealing) {
        if (revealing) startReveal.startRipple { revealing = false }
    }

    // [origin] is the Start button's centre, null when the guide closes any other way (back).
    fun closeWelcome(origin: Offset? = null) {
        showWelcome = false
        if (!store.current.setupDone) store.update { it.copy(setupDone = true) }
        if (origin != null && origin != Offset.Unspecified) {
            startReveal.origin = origin
            startReveal.currentPlayTime = 0f
            revealing = true
        }
    }

    // Home and Settings are the two places of the kit's FloatingDock, as Frontr's tabs: a pager under the dock, both kept alive so each
    // keeps its scroll. Hoisted here so a notice's tap (EXTRA_HOME) and the guide reopened from Settings can bring Apps back.
    val pager = rememberPagerState { TABS }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val state by model.state.collectAsStateWithLifecycle()

    // A failure notice's tap brings Home to the front (InstallNotices' EXTRA_HOME), the page or Settings closed: the activity is
    // singleTask, so the tap arrives as a new intent (ComponentActivity.addOnNewIntentListener).
    DisposableEffect(context) {
        val activity: ComponentActivity = context
        val listener = Consumer<Intent> { intent ->
            if (intent.getBooleanExtra(ConfirmNotices.EXTRA_HOME, false)) {
                nav.popBackStack(Routes.HOME, inclusive = false)
                scope.launch { pager.scrollToPage(0) }
            }
        }
        activity.addOnNewIntentListener(listener)
        onDispose { activity.removeOnNewIntentListener(listener) }
    }

    // Android's "App details" (MainActivity, GrapheneOS' MainActivity): the package's page over Home, popping up to Home, once the list
    // holds it; a loaded list without it leaves Home as it is.
    LaunchedEffect(showApp, state.loaded, state.apps) {
        val pkg = showApp ?: return@LaunchedEffect
        val pkgState = AppInfoIntent.pkgState(pkg, state.apps)
        if (pkgState != null) {
            nav.navigate(Routes.app(pkgState)) { popUpTo(Routes.HOME) }
            scope.launch { pager.scrollToPage(0) }
            onShown()
        } else if (state.loaded && !state.loading) {
            onShown()
        }
    }

    // The pages' scale reads the theme's default spatial spring, their fades its default effects spring, as Frontr's NavHost.
    val motionScheme = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            // Opening scales up from slightly small, going back scales down (Frontr's FrontrApp, its NavHost's four transitions).
            enterTransition = {
                scaleIn(initialScale = 0.94f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
            },
            exitTransition = { fadeOut(animationSpec = motionScheme.defaultEffectsSpec()) },
            popEnterTransition = { fadeIn(animationSpec = motionScheme.defaultEffectsSpec()) },
            popExitTransition = {
                scaleOut(targetScale = 0.94f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
            },
            modifier = Modifier.fillMaxSize()
        ) {
            composable(Routes.HOME) {
                // Frontr's tabs and dock (FrontrApp: pages, go, the side dock, LocalDockPadding), Store's two places: Apps and Settings.
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val side = WidthClass.of(maxWidth).usesSideDock

                    // FrontrApp's go: https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#FrontrApp
                    // not ported: FrontrApp (its name: StoreApp is its port), show (Frontr's opening of a Reddit link, no link opens in Store)
                    fun go(index: Int) {
                        // Firm: moving to another place is taking the whole screen somewhere else.
                        if (index != pager.currentPage) haptics.firm()
                        scope.launch {
                            // On the side, places switch in place, like a navigation rail; at the bottom they slide.
                            if (side) pager.scrollToPage(index) else pager.animateScrollToPage(index)
                        }
                    }
                    // Back on Settings goes to Apps first, as Frontr's back goes to its first tab.
                    BackHandler(enabled = pager.currentPage != 0) { go(0) }

                    // The screens draw under the navigation bar, so what sits at their bottom clears it on top of the dock.
                    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    // In glass, the places are recorded as they are drawn, for the dock floating over them to bend them.
                    val look = LocalGlass.current
                    val tabsBackdrop = rememberGlassBackdrop()
                    val tabsSource = if (look != null) Modifier.glassSource(tabsBackdrop, look) else Modifier
                    val dockBackdrop = tabsBackdrop.takeIf { look != null }
                    // One Box and one pager on both widths, only their modifiers and the dock's side change.
                    Box(Modifier.fillMaxSize()) {
                        // On the side there is no dock at the bottom, only the navigation bar to clear.
                        CompositionLocalProvider(LocalDockPadding provides if (side) navigationBar else DockClearance + navigationBar) {
                            HorizontalPager(
                                state = pager,
                                // Both stay alive, so switching never reloads or loses the scroll position.
                                beyondViewportPageCount = TABS - 1,
                                // With the side dock a sideways swipe would only fight the wide content.
                                userScrollEnabled = !side,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(tabsSource)
                                    .padding(start = if (side) SideDockClearance else 0.dp)
                            ) { page ->
                                when (page) {
                                    0 -> HomeScreen(model, onPage = { nav.navigate(Routes.app(it)) })
                                    // The guide again from About, over Apps, so it opens onto Home as on the first launch.
                                    else -> SettingsScreen(onGuide = {
                                        scope.launch { pager.scrollToPage(0) }
                                        showWelcome = true
                                    })
                                }
                            }
                        }
                        CompositionLocalProvider(LocalGlassBackdrop provides dockBackdrop) {
                            FloatingDock(
                                items = listOf(
                                    // A dot on Apps while updates wait.
                                    DockItem(ImageVector.vectorResource(R.drawable.ic_stat_store), stringResource(R.string.apps), dot = HomeModel.updates(state.apps).isNotEmpty()),
                                    DockItem(AppIcons.Settings, stringResource(R.string.settings))
                                ),
                                position = pager.currentPage + pager.currentPageOffsetFraction,
                                onSelect = ::go,
                                vertical = side,
                                modifier = if (side) {
                                    Modifier.align(Alignment.CenterStart).padding(start = 16.dp)
                                } else {
                                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp)
                                }
                            )
                        }
                    }
                }
            }
            // The app's page opens above both places, without the dock.
            composable(Routes.APP, arguments = listOf(navArgument("package") { type = NavType.StringType })) { entry ->
                AppPageScreen(model, entry.arguments?.getString("package").orEmpty(), onBack = { nav.popBackStack() })
            }
        }
        // Predictive back is on: the NavHost's own handler follows the thumb from the app's page back to Home with its pop transitions
        // (NavHost's rememberNavHostEventHandler, enabled while its back stack holds more than Home, seeks popExitTransition and
        // popEnterTransition with the gesture's progress):
        // https://github.com/androidx/androidx/blob/androidx-main/navigation/navigation-compose/src/commonMain/kotlin/androidx/navigation/compose/NavHost.kt#NavHost
        // On Home no handler of the NavHost is enabled; Settings' BackHandler brings Apps back, then the system takes the gesture.
        // Declared after the NavHost's, so back closes the guide first.
        PredictiveBackHandler(enabled = showWelcome) { events ->
            try {
                events.collect { }
                closeWelcome()
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }

        // Above the NavHost. A Surface also stops touches from reaching the screen underneath.
        if (showWelcome || revealing) {
            // Opaque over the app, with the page's ground and its ambient light. While the reveal runs, a hole opens in it.
            Surface(
                Modifier
                    .fillMaxSize()
                    .then(if (revealing) Modifier.startRevealHole(startReveal) else Modifier)
                    .glassGround(LocalGlass.current, MaterialTheme.colorScheme.background),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                SetupScreen(onStart = { origin -> closeWelcome(origin) })
            }
        }
        // The sparkle ripple over the guide and the app, gone with the reveal.
        if (revealing) StartRevealOverlay(startReveal)
    }
}
