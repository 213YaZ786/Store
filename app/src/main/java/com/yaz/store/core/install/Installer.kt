package com.yaz.store.core.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.Checksum
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// An install through PackageInstaller's public session API, written after AOSP's ApiDemos InstallApkSessionApi
// (createSession with SessionParams MODE_FULL_INSTALL, openWrite, a commit with an IntentSender, the status handled
// with STATUS_PENDING_USER_ACTION starting EXTRA_INTENT):
// https://android.googlesource.com/platform/development/+/refs/heads/main/samples/ApiDemos/src/com/example/android/apis/content/InstallApkSessionApi.java
// and App Manager's PackageInstallerCompat (GPL-3.0-or-later): setInstallReason(USER), setPackageSource, the session
// recorded in its registry, each split written with fsync, the session abandoned on any failure:
// https://github.com/MuntashirAkon/AppManager/blob/master/app/src/main/java/io/github/muntashirakon/AppManager/apk/installer/PackageInstallerCompat.java
// The commit's PendingIntent is explicit and mutable (the system fills in the status), as Android requires for a
// session result: https://developer.android.com/reference/android/content/pm/PackageInstaller.Session#commit(android.content.IntentSender)
// The confirmation screen is started only when it resolves to a system app, against intent redirection:
// https://developer.android.com/privacy-and-security/risks/intent-redirection
// The choices of a store's session (SessionChoices): GrapheneOS' App Store, InstallTask.makeSessionParams,
// setRequireUserAction(USER_ACTION_NOT_REQUIRED), setPackageSource(PACKAGE_SOURCE_STORE) from API 33 and
// setRequestUpdateOwnership(true) from API 34 (there, only when the package is not installed yet):
// https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt
// and the platform's documentation of each call:
// https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams

/** Where the files come from, which Android records as the package source (API 33 and later). */
enum class InstallOrigin { LOCAL_FILE, STORE }

/**
 * The APKs to install: the base and the chosen splits, written to the session in this order.
 * [silent]: ask Android for no question (it keeps asking unless the installer may skip it, see SessionChoices).
 * [claimOwnership]: ask to become the update owner, which counts on a first install only.
 * [gentle]: commit with Android's gentle update constraints (API 34, the app not in use), answered later to the receiver.
 * [unarchiveId]: the id of Android's unarchive request this install answers (API 35), null for any other install.
 * [sha512]: the SHA-512 of a file, by its name, which the caller checked before; handed to Android with the session (SessionChecksums).
 */
class InstallRequest(
    val packageName: String,
    val files: List<File>,
    val source: InstallOrigin = InstallOrigin.LOCAL_FILE,
    val silent: Boolean = false,
    val claimOwnership: Boolean = false,
    val gentle: Boolean = false,
    val unarchiveId: Int? = null,
    val sha512: Map<String, ByteArray> = emptyMap()
)

// https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/Checksum.java#Checksum
// https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/PackageInstaller.java#L1830-L1872
// (Session.setChecksums.) The installer's checksums of a session: Checksum(TYPE_WHOLE_SHA512, value) for each file written,
// given by Session.setChecksums(name, checksums, signature) before the commit (API 31), so Android keeps the installer's checksum
// with the app (PackageManager.requestChecksums answers it). The value is 64 bytes, a SHA-512's, Checksum's MAX_CHECKSUM_SIZE_BYTES.
// The platform marks both deprecated as not platform enforced: the caller's own check before the install is the one enforced.
// not ported: Checksum (Android's own class, used as it is), getType, getValue, writeToStream, readFromStream, writeToParcel
// not ported: describeContents, newArray, createFromParcel, parcelFieldName, unparcelFieldName, __metadata (the same)
// not ported: Checksum's other types (TYPE_WHOLE_MERKLE_ROOT_4K_SHA256 is computed by the platform itself; TYPE_WHOLE_MD5,
// TYPE_WHOLE_SHA1, TYPE_WHOLE_SHA256 weaker; TYPE_PARTIAL_MERKLE_ROOT_1M_SHA256 and _SHA512 cover a range, not the file)
// not ported: setChecksums' signature (null: no PKCS#7 signature over the checksums, no key of ours to sign them on the phone);
// PackageInstaller's other methods (the session is written by Installer.install)
data class SessionChecksums(val checksums: Map<String, List<Checksum>>) {

    /** Hands each file's checksums to [session]; its files are written already. */
    @Suppress("DEPRECATION")
    fun applyTo(session: PackageInstaller.Session) {
        val signature: ByteArray? = null
        for ((name, checksums) in checksums) session.setChecksums(name, checksums, signature)
    }

    companion object {
        /** The checksums of [request] on a phone at [sdk]: only for a file of the request, only a whole SHA-512, from API 31. */
        @Suppress("DEPRECATION")
        fun of(request: InstallRequest, sdk: Int): SessionChecksums {
            val checksums = LinkedHashMap<String, List<Checksum>>()
            if (sdk < Build.VERSION_CODES.S) return SessionChecksums(checksums)
            for (file in request.files) {
                val name = file.name
                val value = request.sha512[name] ?: continue
                // Checksum.MAX_CHECKSUM_SIZE_BYTES, hidden from apps: "sizeof(SHA512) == 64 bytes".
                if (value.size != 64) continue
                checksums[name] = listOf(Checksum(Checksum.TYPE_WHOLE_SHA512, value))
            }
            return SessionChecksums(checksums)
        }
    }
}

/** What a request asks of the session's parameters at one Android level; a plain value so a test can read it. */
data class SessionChoices(val packageSource: Int?, val noUserAction: Boolean, val requestOwnership: Boolean) {

    /** Sets these choices on [params], each call only where the platform has it. */
    fun applyTo(params: PackageInstaller.SessionParams) {
        // The same API levels as of() below, on the call's own branch where lint reads them (App Manager's PackageInstallerCompat checks them inline).
        if (packageSource != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) params.setPackageSource(packageSource)
        if (noUserAction) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        if (requestOwnership && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) params.setRequestUpdateOwnership(true)
    }

    companion object {
        /**
         * The choices for [request] on a phone at [sdk]; [installed]: the package is on the phone already. The package source is
         * recorded from API 33, no user action from API 31, the update ownership from API 34 and for a first install only.
         */
        fun of(request: InstallRequest, sdk: Int, installed: Boolean): SessionChoices = SessionChoices(
            packageSource = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                when (request.source) {
                    InstallOrigin.LOCAL_FILE -> PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE
                    InstallOrigin.STORE -> PackageInstaller.PACKAGE_SOURCE_STORE
                }
            } else null,
            noUserAction = request.silent && sdk >= Build.VERSION_CODES.S,
            requestOwnership = request.claimOwnership && !installed && sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
    }
}

// https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt#makeSessionParams
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#createSessionParams
// What a store's session sets beyond SessionChoices: GrapheneOS' install scenario (INSTALL_SCENARIO_BULK for an update, FAST for an
// install), setApplicationEnabledSettingPersistent from API 34 (both models: an app turned off stays off after its update) and
// Accrescent's setUnarchiveId from API 35. Only for a store's install: a file the person opens keeps the platform's defaults.
// not ported: makeSessionParams, createSessionParams (their names: SessionExtras.of with applyTo is their port; setAppPackageName,
// setSize, setRequireUserAction, setPackageSource and setRequestUpdateOwnership are set by Installer.install and SessionChoices)
// not ported: setAppLabel (the label of a release is not checked before the APK is read; Android takes the APK's own)
data class SessionExtras(val installScenario: Int?, val applicationEnabledSettingPersistent: Boolean, val unarchiveId: Int?) {

    /** Sets these on [sessionParams], each call only where the platform has it. */
    fun applyTo(sessionParams: PackageInstaller.SessionParams) {
        if (installScenario != null) sessionParams.setInstallScenario(installScenario)
        if (applicationEnabledSettingPersistent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sessionParams.setApplicationEnabledSettingPersistent()
        }
        if (unarchiveId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) sessionParams.setUnarchiveId(unarchiveId)
    }

    companion object {
        /** The extras for [request] on a phone at [sdk]; [isUpdate]: the package is installed already (GrapheneOS' params.isUpdate). */
        fun of(request: InstallRequest, sdk: Int, isUpdate: Boolean): SessionExtras {
            if (request.source != InstallOrigin.STORE) return SessionExtras(null, false, null)
            return SessionExtras(
                installScenario = if (isUpdate) PackageManager.INSTALL_SCENARIO_BULK else PackageManager.INSTALL_SCENARIO_FAST,
                applicationEnabledSettingPersistent = sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                unarchiveId = request.unarchiveId?.takeIf { sdk >= Build.VERSION_CODES.VANILLA_ICE_CREAM }
            )
        }
    }
}

sealed interface InstallState {
    data object Idle : InstallState
    data class Writing(val written: Long, val total: Long) : InstallState
    /** Committed; Android is working, or showing its own screen. */
    data object Working : InstallState
    /** Android wants the person's yes in its screen; [intent] opens it. */
    data class Confirm(val intent: Intent) : InstallState
    data class Done(val packageName: String) : InstallState
    data class Failed(val failure: InstallFailure) : InstallState
    // https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#downloadAndInstall
    /** Committed with commitSessionAfterInstallConstraintsAreMet: Android installs it once the app is not in use, and answers the receiver then. */
    data class Waiting(val packageName: String) : InstallState
}

class Installer(private val context: Context, private val registry: SessionRegistry) {

    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

    @Volatile private var sessionId = -1
    @Volatile private var packageName = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch { InstallEvents.events.collect(::onEvent) }
    }

    /** Writes [request] into a new session and commits it. Cancelling the caller abandons the session. */
    suspend fun install(request: InstallRequest) {
        packageName = request.packageName
        val total = request.files.sumOf { it.length() }
        _state.value = InstallState.Writing(0, total)
        withContext(Dispatchers.IO) {
            val installer = context.packageManager.packageInstaller
            var committed = false
            try {
                val isUpdate = isInstalled(request.packageName)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(request.packageName)
                    setSize(total)
                    setInstallReason(PackageManager.INSTALL_REASON_USER)
                    SessionChoices.of(request, Build.VERSION.SDK_INT, isUpdate).applyTo(this)
                    SessionExtras.of(request, Build.VERSION.SDK_INT, isUpdate).applyTo(this)
                }
                // Created and recorded under the registry's lock, so the start-up sweep never sees it unrecorded.
                val id = try {
                    registry.createSession { installer.createSession(params) }
                } catch (e: Exception) {
                    fail(InstallMessages.SESSION_CREATE)
                    return@withContext
                }
                sessionId = id
                installer.openSession(id).use { session ->
                    var written = 0L
                    var shown = 0L
                    for (file in request.files) {
                        file.inputStream().use { input ->
                            session.openWrite(file.name, 0, file.length()).use { out ->
                                val buffer = ByteArray(BUFFER)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    written += n
                                    if (written - shown >= SHOWN_STEP) {
                                        shown = written
                                        _state.value = InstallState.Writing(written, total)
                                    }
                                }
                                session.fsync(out)
                            }
                        }
                    }
                    _state.value = InstallState.Writing(total, total)
                    // A record for Android, not the check (the caller's ran before): a platform that refuses setChecksums
                    // (IllegalStateException, SecurityException, any other RuntimeException, or the IOException it declares) never
                    // stops the install. applyTo does not suspend, so no cancellation passes through here.
                    try {
                        SessionChecksums.of(request, Build.VERSION.SDK_INT).applyTo(session)
                    } catch (e: Exception) {
                        // Goes on to the commit without the checksum.
                    }
                    val pendingIntent = PendingIntent.getBroadcast(
                        context,
                        id,
                        Intent(context, InstallResultReceiver::class.java)
                            .setAction(InstallResultReceiver.ACTION)
                            .setPackage(context.packageName),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    // Before the commit: Android may answer before commit returns.
                    _state.value = InstallState.Working
                    committed = true
                    // https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#downloadAndInstall
                    // The gentle path of Accrescent's downloadAndInstall: an update committed after Android's install constraints are met
                    // (GENTLE_UPDATE: the app not in the foreground, no call), at most 3 days, from API 34; a SecurityException (no longer the
                    // installer of record) falls back to committing the usual way. Its result reaches the receiver later, maybe in another
                    // process: the session leaves this installer and is recorded as waiting, so the start-up sweep keeps it.
                    // not ported: downloadAndInstall's download, checks and verifyPackageInfo (the app's own queue does them before)
                    if (request.gentle && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        sessionId = -1
                        registry.waiting(id, request.packageName, System.currentTimeMillis())
                        _state.value = InstallState.Waiting(request.packageName)
                        try {
                            context
                                .packageManager
                                .packageInstaller
                                .commitSessionAfterInstallConstraintsAreMet(
                                    id,
                                    pendingIntent.intentSender,
                                    PackageInstaller.InstallConstraints.GENTLE_UPDATE,
                                    GENTLE_UPDATE_CONSTRAINT_TIMEOUT_MILLIS,
                                )
                        } catch (e: SecurityException) {
                            registry.forget(id)
                            registry.record(id)
                            sessionId = id
                            _state.value = InstallState.Working
                            session.commit(pendingIntent.intentSender)
                        }
                    } else {
                        session.commit(pendingIntent.intentSender)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                fail(InstallMessages.SESSION_WRITE)
            } catch (e: Exception) {
                fail(if (committed) InstallMessages.SESSION_COMMIT else InstallMessages.SESSION_WRITE)
            } finally {
                // A session never committed is not left staged.
                if (!committed) abandonActive()
            }
        }
    }

    // Whether the package is on the phone and visible to the app: PackageManager.getPackageInfo throws NameNotFoundException otherwise
    // (https://developer.android.com/reference/android/content/pm/PackageManager#getPackageInfo(java.lang.String,%20int)).
    private fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** The person cancelled: the session, if any, is abandoned. */
    fun cancel() {
        abandonActive()
        _state.value = InstallState.Idle
    }

    /** Back to nothing, once a result has been shown. */
    fun reset() {
        if (_state.value is InstallState.Done || _state.value is InstallState.Failed) _state.value = InstallState.Idle
    }

    private fun abandonActive() {
        val id = sessionId
        sessionId = -1
        if (id < 0) return
        runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        registry.forget(id)
    }

    private fun fail(status: Int) {
        abandonActive()
        _state.value = InstallState.Failed(InstallMessages.failure(status, null))
    }

    private fun onEvent(event: InstallEvent) {
        if (event.sessionId < 0 || event.sessionId != sessionId) return
        when (event.status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = event.confirm?.let { checked(it) }
                if (confirm == null) {
                    abandonActive()
                    _state.value = InstallState.Failed(
                        InstallFailure(
                            "Android asked for a confirmation that Store could not check, so the installation was stopped.",
                            status = event.status
                        )
                    )
                } else {
                    _state.value = InstallState.Confirm(confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                registry.forget(event.sessionId)
                sessionId = -1
                _state.value = InstallState.Done(event.packageName ?: packageName)
            }
            else -> {
                registry.forget(event.sessionId)
                sessionId = -1
                _state.value = InstallState.Failed(InstallMessages.failure(event.status, event.message, event.otherPackage))
            }
        }
    }

    /** [intent] if it opens an activity of a system app, stripped of any grant of access to our data; else null. */
    private fun checked(intent: Intent): Intent? {
        val target = intent.resolveActivityInfo(context.packageManager, 0) ?: return null
        if (!isSystem(target.applicationInfo?.flags ?: 0)) return null
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        return Intent(intent).apply { flags = flags and grants.inv() }
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private const val SHOWN_STEP = 256 * 1024L

        /** Accrescent's GENTLE_UPDATE_CONSTRAINT_TIMEOUT_MILLIS: 3 days. */
        const val GENTLE_UPDATE_CONSTRAINT_TIMEOUT_MILLIS = 259200000L

        /** An app of the system image, or an update of one. */
        fun isSystem(flags: Int): Boolean =
            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
}
