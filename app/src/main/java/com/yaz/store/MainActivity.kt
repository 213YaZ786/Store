package com.yaz.store

// Ported from Files (YAZ/Files at HEAD, MainActivity.kt), itself from Calculator (its MainActivity.kt).
// Left out of Files' version: the APK and folder intents, the recents setting, and the FragmentActivity (its biometric prompt).
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.navigation.StoreApp
import com.yaz.store.ui.theme.AppSurface

// https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/MainActivity.kt#MainActivity
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/ui/MainActivity.kt#MainActivity
// Android's "App details" (ACTION_SHOW_APP_INFO with EXTRA_PACKAGE_NAME, sent to the app's installer): GrapheneOS opens the package's
// details screen, popping up to the main screen, only when its repository knows the package, else the main screen stays; Accrescent
// reads the same extra and hands it to its content. An intent from outside only shows a page, it never installs.
// Changes: the activity is singleTask, so a request arriving while Store runs comes through onNewIntent too; the list is read at each
// opening, so StoreApp opens the page once the list holds the package, and stays on Home when the loaded list does not.
// not ported: internalName, maybeAddPendingActionFromIntent (no pending action rides on an intent: ConfirmNotices keeps them in the process)
// not ported: onResume (StoreApp's ON_START reads the list), maybeAskForNotificationPermission, requestPermissionLauncher (asked at the
// first Install or Update tap and in the guide)
object AppInfoIntent {
    /** The package of an "App details" [intent], or null for any other intent or a missing or blank extra. */
    fun pkgOf(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SHOW_APP_INFO) return null
        return intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)?.takeIf { it.isNotBlank() }
    }

    /** GrapheneOS' maybeGetPackageState: [pkg] when it is one of [apps], else null. */
    fun pkgState(pkg: String, apps: List<AppStatus>): String? = apps.firstOrNull { it.entry.packageName == pkg }?.entry?.packageName
}

/** Store, the app's one window. */
class MainActivity : ComponentActivity() {

    // The package an "App details" request asks for, until StoreApp has shown it or found it is not ours.
    private val appId = mutableStateOf<String?>(null)

    // Files' MainActivity.onCreate.
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) appId.value = AppInfoIntent.pkgOf(intent)
        setContent { AppSurface { StoreApp(showApp = appId.value, onShown = { appId.value = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppInfoIntent.pkgOf(intent)?.let { appId.value = it }
    }
}
