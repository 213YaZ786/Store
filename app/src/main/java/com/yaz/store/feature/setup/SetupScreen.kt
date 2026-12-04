package com.yaz.store.feature.setup

// The setup guide at the first start, as tiles: only the choices that matter to the person, everything else already the best setting.
// Ported from Language's WelcomeScreen (our own app, itself after FlorisBoard's SetupScreen: every step is read from the system again each time the
// screen comes back, and turns done by itself), on Modules' SetupTiles:
// https://github.com/213YaZ786/Language/blob/main/app/src/main/java/com/yaz/language/feature/welcome/WelcomeScreen.kt#rememberSetupTiles
// https://github.com/213YaZ786/Language/blob/main/app/src/main/java/com/yaz/language/feature/welcome/WelcomeScreen.kt#WelcomeContent
// Store's steps: allowing installs (PackageManager.canRequestPackageInstalls and Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES with this package),
// notifications (POST_NOTIFICATIONS), and the check in the background, off until the person turns it on (the same code path as Settings: the setting and
// UpdateJobs.sync). The network updates use stays any network (GrapheneOS' pref_def_network_type_for_bg_update_job is 1) and has no tile. Handing an
// app over stays on its card and its page.
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yaz.store.R
import com.yaz.store.core.install.isAppInstallationAllowed
import com.yaz.store.data.install.AdvancedProtection
import com.yaz.store.data.install.installNotAllowedMessage
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.data.update.UpdateJobs
import com.yaz.store.ui.component.LoadingMark
import com.yaz.store.ui.component.SetupTile
import com.yaz.store.ui.component.SetupTileGrid
import com.yaz.store.ui.component.StartCookie
import com.yaz.store.ui.icon.AppIcons
import org.koin.compose.koinInject

// not ported: WelcomeContent (it is SetupContent below, under its own name: the layout split from the screen so a picture is taken with fixed state)
// not ported: isPhoneVoiceInput, isVoiceKeyboardEnabled, the microphone, the engine, the languages and Updates tiles (Language's steps, not Store's)
// not ported: requiredLeft and the "Still needed" line (a refused install permission is told by the tile's error state; Start never waits, as Frontr's)

/**
 * The few choices worth making as tiles, each read from the system again each time the screen comes back: allowing installs (required, in error
 * while refused), notifications, and the check in the background (on only when the person turns it on). The check is not counted among the steps left.
 */
// [blockedLine]: the words of installNotAllowedMessage (data/install/StoreBackend.kt) while the phone blocks installs, null otherwise. Blocked,
// the install tile shows them in the error colour and is no longer a required step; its tap still opens Android's screen.
@Composable
fun rememberSetupTiles(
    canInstall: Boolean,
    hasNotificationPermission: Boolean,
    backgroundCheck: Boolean,
    onAllowInstalls: () -> Unit,
    onAllowNotifications: () -> Unit,
    onBackground: () -> Unit,
    blockedLine: Int? = null
): List<SetupTile> {
    val installs = stringResource(R.string.setup_installs)
    val notifications = stringResource(R.string.setup_notifications)
    val background = stringResource(R.string.settings_background)
    val blocked = blockedLine != null
    return listOf(
        SetupTile(
            id = "installs", name = installs, title = installs, icon = AppIcons.Apps,
            state = stringResource(blockedLine ?: if (canInstall) R.string.setup_allowed else R.string.setup_not_allowed_yet),
            summary = stringResource(R.string.setup_installs_summary),
            done = canInstall && !blocked, required = !blocked, error = !canInstall || blocked,
            onClick = onAllowInstalls
        ),
        SetupTile(
            id = "notifications", name = notifications, title = notifications, icon = AppIcons.Notifications,
            state = stringResource(if (hasNotificationPermission) R.string.setup_on else R.string.setup_off),
            summary = stringResource(R.string.setup_notifications_summary),
            done = hasNotificationPermission, required = false,
            onClick = onAllowNotifications
        ),
        SetupTile(
            id = "background", name = background, title = background, icon = AppIcons.Update,
            state = stringResource(if (backgroundCheck) R.string.setup_on else R.string.setup_off),
            summary = stringResource(R.string.settings_background_summary),
            done = backgroundCheck, required = false,
            onClick = onBackground
        )
    )
}

/**
 * The guide. [onStart] gets Start's centre in the window, for the reveal; StoreApp closes the guide and records setupDone.
 * Reopened from Settings, Start reads Done: read once, as Frontr's welcomeSeen, so the button keeps its word while it leaves.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/welcome/WelcomeScreen.kt#WelcomeScreen
 */
@Composable
fun SetupScreen(onStart: (origin: Offset) -> Unit) {
    val settings: SettingsStore = koinInject()
    val context = LocalContext.current
    val current by settings.settings.collectAsState()
    val reopened = remember { settings.current.setupDone }
    var checks by remember { mutableIntStateOf(0) }
    // The permissions are granted on Android's own screens: read again when the app comes back.
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val canInstall = remember(checks) { context.packageManager.canRequestPackageInstalls() }
    // The phone's own block (the user restrictions) and its reason, Advanced Protection, followed while the guide is open.
    val installationAllowed = remember(checks) { isAppInstallationAllowed(context) }
    val advancedProtection by AdvancedProtection.enabled.collectAsState()
    val hasNotificationPermission = remember(checks) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val requestNotification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { checks++ }
    SetupContent(
        canInstall = canInstall,
        notifying = hasNotificationPermission,
        backgroundCheck = current.backgroundCheck,
        onAllowInstalls = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
            }
        },
        onAllowNotifications = { requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS) },
        // The code path of Settings' "Update in the background": the setting, the job, and the notification permission it needs.
        onBackground = {
            val on = !settings.current.backgroundCheck
            settings.update { it.copy(backgroundCheck = on) }
            UpdateJobs.sync(context, settings.current)
            if (on && !hasNotificationPermission) requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        reopened = reopened,
        onStart = onStart,
        blockedLine = installNotAllowedMessage(installationAllowed, advancedProtection)
    )
}

/**
 * What the guide draws from the state it is given, element by element as Frontr's WelcomeContent: the mark running, one line
 * saying what Store is, the tiles, the round Start (Done when reopened), the block centred in the window when shorter than it.
 * Stateless, so a test draws it with fixed data. No title, no "N left", no Skip: each tile shows its own state.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/welcome/WelcomeScreen.kt#WelcomeContent
 * not ported: WelcomeContent's "Reddit reader" (Store's own line, setup_what), its `steps = tiles` alias (the tiles are built here)
 */
@Composable
fun SetupContent(
    canInstall: Boolean,
    notifying: Boolean,
    backgroundCheck: Boolean = false,
    onAllowInstalls: () -> Unit = {},
    onAllowNotifications: () -> Unit = {},
    onBackground: () -> Unit = {},
    reopened: Boolean = false,
    onStart: (origin: Offset) -> Unit = {},
    blockedLine: Int? = null
) {
    val steps = rememberSetupTiles(canInstall, notifying, backgroundCheck, onAllowInstalls, onAllowNotifications, onBackground, blockedLine)
    // WhatsNewView's body as Frontr took it: the scrolling content is a block centred in the window when shorter than it (the
    // viewport is the block's minimum height). Drawn over the whole window, so it keeps clear of the system bars itself.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(max = 720.dp).fillMaxWidth().heightIn(min = screen)
                    .windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp)
            ) {
                LoadingMark(size = 160.dp)
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.setup_what),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(24.dp))
                // A tap or a long press runs the tile's action (Modules' SetupTileGrid, as QSTileImpl.longClick).
                SetupTileGrid(steps)
                Spacer(Modifier.height(40.dp))
                StartCookie(description = stringResource(if (reopened) R.string.setup_done else R.string.setup_start), onClick = onStart)
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}
