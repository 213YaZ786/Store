package com.yaz.store.feature.settings

// Settings as tiles (SettingsSection, SettingsSwitchTile, SettingsActionTile, SettingsTileGrid, SettingsListDetail,
// SettingsFoldedSections), laid out as the suite's other Settings pages. They follow Android Quick Settings' tile, AOSP
// SystemUI QSTileViewImpl: a label and under it the value, a tap toggles or opens
// (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileViewImpl.kt).
// A long press does what the tap does, as LineageOS' QSTileImpl.longClick hands a tile without its own long press to handleLongClick,
// which runs the tile's own action; Modules' SettingsTileGrid carries it, so the page keeps no explain state:
// https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileImpl.java#longClick
// The version has no onClick: the grid draws it as plain text after the About tiles.
// The tiles are Modules' SettingsTiles (ui/component), the choices its ChoiceDialog.
// Store's own: "Update in the background" starts or cancels the once-a-day job (data/update, GrapheneOS' App Store AutoUpdatePrefs,
// https://github.com/GrapheneOS/AppStore) and asks for the notification permission when it is missing, with Compose's permission launcher
// (https://developer.android.com/training/permissions/requesting); "Download on" (Any network, Not when roaming, Wi-Fi only) is read by StoreBackend at each download and by the job.
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.yaz.store.BuildConfig
import com.yaz.store.R
import com.yaz.store.data.settings.NETWORK_ANY
import com.yaz.store.data.settings.NETWORK_NOT_ROAMING
import com.yaz.store.data.settings.NETWORK_UNMETERED
import com.yaz.store.data.settings.Settings
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.data.settings.ThemeMode
import com.yaz.store.data.settings.getAutoUpdateJobNetworkTypePref
import com.yaz.store.data.update.UpdateJobs
import com.yaz.store.navigation.LocalReadableInset
import com.yaz.store.navigation.WidthClass
import com.yaz.store.ui.component.ChoiceDialog
import com.yaz.store.ui.component.FloatingFrame
import com.yaz.store.ui.component.FloatingTop
import com.yaz.store.ui.component.LocalDockPadding
import com.yaz.store.ui.component.navigationBarBottom
import com.yaz.store.ui.component.SettingsActionTile
import com.yaz.store.ui.component.SettingsFoldedSections
import com.yaz.store.ui.component.SettingsHeaderSpacer
import com.yaz.store.ui.component.SettingsListDetail
import com.yaz.store.ui.component.SettingsSection
import com.yaz.store.ui.component.SettingsSectionTitle
import com.yaz.store.ui.component.SettingsSwitchTile
import com.yaz.store.ui.component.SettingsTile
import com.yaz.store.ui.component.SettingsTileGrid
import com.yaz.store.ui.icon.AppIcons
import com.yaz.store.ui.theme.TEXT_SCALES
import com.yaz.store.ui.theme.textScaleLabel
import org.koin.compose.koinInject

private enum class OpenDialog { NONE, THEME, TEXT_SIZE, NETWORK }

/** The groups of settings: folded one under another on a phone, a list and the open one's page on a wide window. */
private const val UPDATES = "updates"
private const val APPEARANCE = "appearance"
private const val ABOUT = "about"

@Composable
fun SettingsScreen(onGuide: () -> Unit = {}) {
    val store: SettingsStore = koinInject()
    val settings by store.settings.collectAsState()
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    SettingsContent(
        settings = settings,
        onTheme = { mode -> store.update { it.copy(themeMode = mode) } },
        onPureBlack = { on -> store.update { it.copy(pureBlack = on) } },
        onGlass = { on -> store.update { it.copy(glass = on) } },
        onTextScale = { scale -> store.update { it.copy(textScale = scale) } },
        onBackground = { on ->
            store.update { it.copy(backgroundCheck = on) }
            UpdateJobs.sync(context, store.current)
            // The check only tells by notification: asked here when it is missing, as the setup guide asks it.
            if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        // The job's network constraint follows the choice, as AutoUpdatePrefs' listener on pref_key_network_type_for_auto_update_job runs updateJobs.
        onNetwork = { network ->
            store.update { it.copy(network = network) }
            UpdateJobs.sync(context, store.current)
        },
        onGuide = onGuide
    )
}

/**
 * Stateless, so a test draws it with fixed data. A large title that folds as the page scrolls, every setting a tile with
 * its value, a tap or a long press toggles or opens, the sections side by side on a wide window and folded on a phone.
 */
@Composable
fun SettingsContent(
    settings: Settings,
    onTheme: (ThemeMode) -> Unit = {},
    onPureBlack: (Boolean) -> Unit = {},
    onGlass: (Boolean) -> Unit = {},
    onTextScale: (Float) -> Unit = {},
    onBackground: (Boolean) -> Unit = {},
    onNetwork: (Int) -> Unit = {},
    onGuide: () -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    var dialog by rememberSaveable { mutableStateOf(OpenDialog.NONE) }
    var sectionId by rememberSaveable { mutableStateOf(UPDATES) }
    // On a phone every section starts folded; the one open stays open across a turn of the screen.
    var openId by rememberSaveable { mutableStateOf("") }
    // The page's scroll, held here so a drag on the header drives it (FloatingFrame's `scroll`): the folded
    // list on a phone, the chosen section's page on a wide window (it starts at the top again for each section).
    val compactScroll = rememberScrollState()
    val detailScroll = rememberSaveable(sectionId, saver = ScrollState.Saver) { ScrollState(0) }

    val themeName = themeLabel(settings.themeMode)
    val textSizeName = textScaleLabel(settings.textScale)
    val settingsTitle = stringResource(R.string.settings)


    val background = stringResource(R.string.settings_background)
    val downloadOn = stringResource(R.string.settings_network)
    // GrapheneOS' ListPreference of the same name: Any network, Not when roaming, Wi-Fi only, the stored numbers 1, 3 and 2.
    val networkOptions = listOf(
        NETWORK_ANY to stringResource(R.string.settings_network_any),
        NETWORK_NOT_ROAMING to stringResource(R.string.settings_network_not_roaming),
        NETWORK_UNMETERED to stringResource(R.string.settings_network_unmetered)
    )
    val networkName = networkOptions.first { it.first == getAutoUpdateJobNetworkTypePref(settings) }.second
    val theme = stringResource(R.string.settings_theme)
    val pureBlack = stringResource(R.string.settings_pure_black)
    val glass = stringResource(R.string.settings_glass)
    val textSize = stringResource(R.string.settings_text_size)
    val version = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)
    val source = stringResource(R.string.settings_source_code)
    val thanks = stringResource(R.string.settings_thanks)

    val sections = listOf(
        SettingsSection(UPDATES, stringResource(R.string.settings_updates), AppIcons.Update),
        SettingsSection(APPEARANCE, stringResource(R.string.settings_appearance), AppIcons.Palette),
        SettingsSection(ABOUT, stringResource(R.string.settings_about), AppIcons.Info)
    )
    val titled = sections.first { it.id == sectionId }
    val openSection = sections.firstOrNull { it.id == openId }

    val tiles: Map<String, List<SettingsTile>> = mapOf(
        UPDATES to listOf(
            SettingsSwitchTile(
                id = "background", name = background, title = background, icon = AppIcons.Notifications,
                summary = stringResource(R.string.settings_background_summary),
                checked = settings.backgroundCheck, onChange = onBackground
            ),
            SettingsActionTile(
                id = "network", name = downloadOn, title = downloadOn, icon = AppIcons.Wifi,
                value = networkName, summary = networkName,
                onClick = { dialog = OpenDialog.NETWORK }
            )
        ),
        APPEARANCE to listOf(
            SettingsActionTile(
                id = "theme", name = theme, title = theme, icon = AppIcons.Brightness,
                value = themeName, summary = themeName,
                onClick = { dialog = OpenDialog.THEME }
            ),
            SettingsSwitchTile(
                id = "black", name = pureBlack, title = pureBlack, icon = AppIcons.Night,
                summary = stringResource(R.string.settings_pure_black_summary),
                checked = settings.pureBlack, onChange = onPureBlack
            ),
            SettingsSwitchTile(
                id = "glass", name = glass, title = glass, icon = AppIcons.AutoAwesome,
                summary = stringResource(R.string.settings_glass_summary),
                checked = settings.glass, onChange = onGlass
            ),
            SettingsActionTile(
                id = "textSize", name = textSize, title = textSize, icon = AppIcons.FormatSize,
                value = textSizeName, summary = stringResource(R.string.settings_text_size_summary, textSizeName),
                onClick = { dialog = OpenDialog.TEXT_SIZE }
            )
        ),
        // About as Frontr's (SettingsContent's ABOUT): Guide and Source code as tiles, then the version and Thanks as the page's plain
        // text (action tiles without onClick, drawn after the grid); no host and no licence word on a tile.
        ABOUT to listOf(
            // The welcome pages shown again, as Dialer's About offers (YAZ/Dialer, feature/settings/SettingsScreen.kt, "guide").
            SettingsActionTile(
                id = "guide", name = stringResource(R.string.settings_guide), title = stringResource(R.string.settings_guide), icon = AppIcons.Play,
                value = stringResource(R.string.settings_guide_value), summary = stringResource(R.string.settings_guide_summary),
                onClick = onGuide
            ),
            SettingsActionTile(
                id = "source", name = source, title = source, icon = AppIcons.Code,
                value = stringResource(R.string.action_open), summary = source,
                onClick = { uriHandler.openUri("https://github.com/213YaZ786/Store") }
            ),
            SettingsActionTile(
                id = "version", name = version, title = version, icon = AppIcons.Info,
                value = BuildConfig.VERSION_NAME, summary = stringResource(R.string.settings_version_summary)
            ),
            SettingsActionTile(
                id = "thanks", name = thanks, title = thanks, icon = AppIcons.Info,
                value = "", summary = stringResource(R.string.settings_thanks_summary)
            )
        )
    )

    // One section's page: its name, then its tiles.
    val page: @Composable ColumnScope.(SettingsSection) -> Unit = { which ->
        SettingsSectionTitle(which.title)
        val list = tiles[which.id].orEmpty()
        if (list.isNotEmpty()) SettingsTileGrid(list)
    }

    // The window decides: a list and a page side by side from Medium up, as a phone held upright
    // keeps folded sections. The panes take the whole width, so the readable inset is dropped.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#SettingsContent
    // not ported: SettingsContent's dockRoom (StoreApp pads the dock's places on the side already), its other sections and dialogs
    // (Frontr's own settings)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = WidthClass.of(maxWidth) != WidthClass.COMPACT
        val dockPadding = LocalDockPadding.current
        CompositionLocalProvider(LocalReadableInset provides if (wide) 0.dp else LocalReadableInset.current) {
            FloatingFrame(
                bottom = 0.dp,
                scroll = if (wide) detailScroll else compactScroll,
                // "Settings" pinned on the top line, bare and centred as the kit draws a title, no large title and no back round
                // action (the system back): the sections fade under it (softEdge), as Frontr's Settings.
                softEdge = true,
                top = { FloatingTop(settingsTitle) }
            ) { padding ->
                if (wide) {
                    SettingsListDetail(
                        // SettingsListDetail adds its own 24 dp: 8 dp less in the header gives the 16.
                        padding = PaddingValues(top = (padding.calculateTopPadding() - 8.dp).coerceAtLeast(0.dp)),
                        sections = sections,
                        section = titled,
                        onSection = { sectionId = it.id },
                        detailScroll = detailScroll,
                        detail = { page(titled) }
                    )
                } else {
                    // Scrolls at full width, rows pushed in by the readable inset, so the margins of a tablet scroll like the rest.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(compactScroll)
                            .padding(horizontal = LocalReadableInset.current)
                    ) {
                        SettingsHeaderSpacer(padding)
                        // The sections start 16 dp under the pinned title, as Frontr's.
                        Spacer(Modifier.height(16.dp))
                        SettingsFoldedSections(
                            sections, open = openSection,
                            onOpen = { openId = it?.id.orEmpty() }
                        ) { which ->
                            val list = tiles[which.id].orEmpty()
                            if (list.isNotEmpty()) SettingsTileGrid(list)
                        }
                        Spacer(Modifier.height(24.dp))
                        // The floating dock covers the bottom: the last section stays above it (the navigation bar alone without it).
                        Spacer(Modifier.height(maxOf(dockPadding, navigationBarBottom())))
                    }
                }
            }
        }
    }

    when (dialog) {
        OpenDialog.THEME -> ChoiceDialog(
            title = theme,
            options = ThemeMode.entries.map { it to themeLabel(it) },
            selected = settings.themeMode,
            onPick = onTheme,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.TEXT_SIZE -> ChoiceDialog(
            title = textSize,
            options = TEXT_SCALES.map { it to textScaleLabel(it) },
            selected = settings.textScale.coerceAtLeast(1f),
            onPick = onTextScale,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.NETWORK -> ChoiceDialog(
            title = downloadOn,
            options = networkOptions,
            selected = getAutoUpdateJobNetworkTypePref(settings),
            onPick = onNetwork,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.NONE -> Unit
    }
}

@Composable
private fun themeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }
)
