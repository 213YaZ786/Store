package com.yaz.store.data.install

// Android 15's unarchive: an app of ours that Android archived (its data kept, its code gone) is brought back by its installer of record
// when the person taps its icon. Android sends Store, as that installer, ACTION_UNARCHIVE_PACKAGE; Store answers with
// PackageInstaller.reportUnarchivalState and installs the app again in a session carrying the unarchive id (the install kit's
// SessionExtras, setUnarchiveId).
// Sources:
// https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/install/UnarchiveWorker.kt#UnarchiveWorker
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/receivers/UnarchiveRequestBroadcastReceiver.kt#UnarchiveRequestBroadcastReceiver
// F-Droid's UnarchiveWorker: the package name and the unarchive id read from the request, the suggested version of that package found
// in the repository, nothing installed when there is none, else the app installed. Accrescent's UnarchiveRequestBroadcastReceiver: the
// action checked, EXTRA_UNARCHIVE_PACKAGE_NAME and EXTRA_UNARCHIVE_ID required, the Ok state reported, a NameNotFoundException (no
// such unarchive) ending it, then the install queued with its unarchive id.
// Changes: the work runs in the receiver (goAsync, bounded) and through Store's own queue, not WorkManager; before the Ok, only an app
// of ours is taken (the archived package signed by keys Store pins, OurKeys, and listed by the catalogue), and the plain failures are
// reported as the platform names them: no network, installs not allowed to Store (a user action), anything else a generic error.
// not ported: the logs (no personal data in logs), allUsers (EXTRA_UNARCHIVE_ALL_USERS: Store installs for its own user only),
// the Hilt and WorkManager plumbing (Koin and the queue), appMetadata, repo, iconModel, canAskPreApprovalNow (the queue's entry holds them)
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import com.yaz.store.data.catalog.Catalog
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.catalog.CatalogResult
import com.yaz.store.data.catalog.Installed
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.trust.OurKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val UNARCHIVE_ID_UNSET = -999

/** What Store reports to Android for an unarchive request. */
enum class UnarchivalState { OK, NO_CONNECTIVITY, USER_ACTION_REQUIRED, GENERIC_ERROR }

/** F-Droid's UnarchiveWorker, with the phone's facts given so a test runs it on the JVM. */
class UnarchiveWorker(
    /** The signers of the archived package, null when Android knows no such package. */
    private val signers: (String) -> Set<String>?,
    /** The catalogue as read now (its entries, or the error that kept it). */
    private val db: suspend () -> CatalogResult,
    /** Android lets Store install (PackageManager.canRequestPackageInstalls). */
    private val canRequestPackageInstalls: () -> Boolean,
    /** Queues the install of a version with its unarchive id. */
    private val appInstallManager: (StoreEntry, Int) -> Boolean
) {

    /** One request: [reportUnarchivalState] is told once, the Ok right before the install is queued. */
    suspend fun doWork(packageName: String, unarchiveId: Int, reportUnarchivalState: (UnarchivalState) -> Unit): UnarchivalState {
        val unarchivalState = suggestedVersion(packageName)
        if (unarchivalState.second != null && canRequestPackageInstalls()) {
            reportUnarchivalState(UnarchivalState.OK)
            updateNow(unarchivalState.second!!, unarchiveId)
            return UnarchivalState.OK
        }
        val failure = if (unarchivalState.second != null) UnarchivalState.USER_ACTION_REQUIRED else unarchivalState.first
        reportUnarchivalState(failure)
        return failure
    }

    // find suggested version for that app: only one of ours (its signers pinned in Store), in the list, with an APK for this phone
    private suspend fun suggestedVersion(packageName: String): Pair<UnarchivalState, StoreEntry?> {
        val preferredSigner = signers(packageName)
        if (preferredSigner.isNullOrEmpty() || !OurKeys.allOurs(preferredSigner)) return UnarchivalState.GENERIC_ERROR to null
        val repo = db()
        val version = repo.entries.firstOrNull { it.packageName == packageName && it.apkName != null }
        if (version != null) return UnarchivalState.OK to version
        return (if (repo.error == CatalogError.Offline) UnarchivalState.NO_CONNECTIVITY else UnarchivalState.GENERIC_ERROR) to null
    }

    // F-Droid's updateNow queues the work; here the install itself goes to the queue (a refusal: the same app is queued already).
    private fun updateNow(version: StoreEntry, unarchiveId: Int) {
        appInstallManager(version, unarchiveId)
    }
}

// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/receivers/UnarchiveRequestBroadcastReceiver.kt#onReceive
// Accrescent's report: the platform's state created for the unarchive id and given to reportUnarchivalState, a NameNotFoundException
// meaning no unarchival with this id exists. Accrescent reports only the Ok state; the failures are the other factories of
// PackageInstaller.UnarchivalState, the user action opening Android's "Install unknown apps" screen for Store.
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
object UnarchiveReport {
    fun reportUnarchivalState(context: Context, unarchiveId: Int, unarchivalState: UnarchivalState) {
        val state = when (unarchivalState) {
            UnarchivalState.OK -> PackageInstaller.UnarchivalState.createOkState(unarchiveId)
            UnarchivalState.NO_CONNECTIVITY -> PackageInstaller.UnarchivalState.createNoConnectivityState(unarchiveId)
            UnarchivalState.GENERIC_ERROR -> PackageInstaller.UnarchivalState.createGenericErrorState(unarchiveId)
            UnarchivalState.USER_ACTION_REQUIRED -> PackageInstaller.UnarchivalState.createUserActionRequiredState(
                unarchiveId,
                PendingIntent.getActivity(
                    context, unarchiveId,
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        try {
            context.packageManager.packageInstaller.reportUnarchivalState(state)
        } catch (e: PackageManager.NameNotFoundException) {
            // no unarchival with this id exists
        }
    }
}

class UnarchiveRequestBroadcastReceiver : BroadcastReceiver(), KoinComponent {
    private val catalog: Catalog by inject()
    private val installWorkRepository: InstallQueue by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        if (intent.action != Intent.ACTION_UNARCHIVE_PACKAGE) return
        val packageName = intent.getStringExtra(PackageInstaller.EXTRA_UNARCHIVE_PACKAGE_NAME) ?: return
        val unarchiveId = intent.getIntExtra(PackageInstaller.EXTRA_UNARCHIVE_ID, UNARCHIVE_ID_UNSET)
        if (unarchiveId == UNARCHIVE_ID_UNSET) return
        val appContext = context.applicationContext
        val pending = goAsync()
        scope.launch {
            var reported = false
            try {
                // A broadcast has about ten seconds: the list from memory, else read once within that time.
                withTimeoutOrNull(BUDGET_MS) {
                    UnarchiveWorker(
                        signers = { Installed.read(appContext, it, archived = true)?.signers },
                        db = { catalog.lastKnown?.let { CatalogResult(it, null) } ?: catalog.load() },
                        canRequestPackageInstalls = { appContext.packageManager.canRequestPackageInstalls() },
                        appInstallManager = { version, id -> installWorkRepository.enqueue(version, background = true, unarchiveId = id) }
                    ).doWork(packageName, unarchiveId) { unarchivalState ->
                        reported = true
                        UnarchiveReport.reportUnarchivalState(appContext, unarchiveId, unarchivalState)
                    }
                }
            } finally {
                if (!reported) UnarchiveReport.reportUnarchivalState(appContext, unarchiveId, UnarchivalState.GENERIC_ERROR)
                pending.finish()
            }
        }
    }

    private companion object {
        const val BUDGET_MS = 8_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
