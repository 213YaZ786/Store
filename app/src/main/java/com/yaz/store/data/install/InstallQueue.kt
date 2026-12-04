package com.yaz.store.data.install

// The queue of installs and updates: every entry downloads and is checked at the same time, then the checked ones are handed to the
// install kit's Installer one at a time, the first ready being the first installed.
// Sources:
// - The shape (a StateFlow of the jobs not over, jobs run in the application's own scope, a cancel by coroutine, onQueued telling the
//   foreground service to start) is Files' FileJobs (YAZ/Files at HEAD, data/files/FileJobs.kt), itself Material Files'
//   filejob/FileJob.kt and FileJobService.kt (https://github.com/zhanghai/MaterialFiles); a cancel is the coroutine's
//   (https://kotlinlang.org/docs/cancellation-and-timeouts.html).
// - "Update all" starts every entry at once, each its own coroutine, with no cap on the downloads, and the entry of the app itself commits
//   last, after every other one has ended: GrapheneOS' App Store, MIT, app/src/main/java/app/grapheneos/apps/core/InstallStart.kt
//   (startPackageUpdate: `regularGroups.map { startInstallTaskInner(it, params) }`, each `CoroutineScope(Dispatchers.IO).async`, and the
//   self-update's callbackBeforeCommit = { jobs.awaitAll().awaitAll() }); GrapheneOS caps the downloads at three (core/Globals.kt,
//   httpDownloadSemaphore = Semaphore(3)), Store does not. GrapheneOS lets Android install in parallel; Store, as Google Play does
//   (downloads together, installs one by one), takes a fair kotlinx Mutex around the install: first come, first served
//   (https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.sync/-mutex/).
// - The order of the steps is the update kit's Updates.stage (Modules shared/update): the sum first, the APK opened only after it
//   matched, then GrapheneOS' certificate check before the session is committed (see StoreChecks).
// - A file is deleted after each try, whatever its end (the update kit's stage: `if (!done) file.delete()`, here always, as the session holds its own copy),
//   except after a network failure: the bytes read are kept and the next try asks for the rest (ReleaseNet.download, GrapheneOS' InstallTask.obtainAndWriteApk
//   reuses its partly downloaded file the same way, https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt).
//   Only the file of the same tag and APK is resumed, and the sum is checked on the whole file, so a wrong one is deleted and never resumed.
// - An update whose app vanished meanwhile is cancelled before its session (cancelIfPackageVanished below), and a phone that turned installs off
//   stops the entry (throwIfAppInstallationNotAllowed), both of GrapheneOS' InstallTask.run.
import android.content.Intent
import android.content.pm.PackageInstaller
import com.yaz.store.core.apk.ApkInfo
import com.yaz.store.core.install.InstallFailure
import com.yaz.store.core.install.InstallOrigin
import com.yaz.store.core.install.InstallRequest
import com.yaz.store.core.install.InstallState
import com.yaz.store.core.install.UserRestrictionException
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.catalog.SumsDigest
import com.yaz.store.data.net.NetError
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class JobStep(val active: Boolean) {
    /** Only until its coroutine starts; an entry that has downloaded and waits for its install turn shows CHECKING. */
    QUEUED(true), DOWNLOADING(true), CHECKING(true), INSTALLING(true),
    /** Android asks the person's yes in its own screen (an app Store does not hold yet). */
    CONFIRM(true),
    DONE(false), FAILED(false)
}

/** One entry of the queue and where it stands. [why] says in plain words what stopped a FAILED one. */
data class InstallJob(
    val entry: StoreEntry,
    val handOver: Boolean,
    /** Tells two queueings of the same app apart, so a cancelled entry still winding down never touches its successor. */
    val serial: Long = 0,
    val step: JobStep = JobStep.QUEUED,
    /** 0..1 while DOWNLOADING. */
    val progress: Float = 0f,
    val why: String? = null,
    /** Android's confirmation screen while CONFIRM; the screen starts it. */
    val confirm: Intent? = null,
    /** The bytes read and the size of the APK while DOWNLOADING; [bytesTotal] is 0 when the server does not say. */
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PkgInstallerStatusReceiver.kt#onReceive
    // The system's own text of a failed install (EXTRA_STATUS_MESSAGE, `message` of the source's PackageInstallerError), shown by the error dialog after [why]; null when there is none.
    val detail: String? = null,
    /** Queued out of sight (the daily job, Android's unarchive): an update is committed gently and its end is told by a notice. */
    val background: Boolean = false,
    /** The id of Android's unarchive request this entry answers, null otherwise. */
    val unarchiveId: Int? = null
)

/** What the queue needs from the phone and the network; the real one is StoreBackend, the tests give their own. */
interface InstallBackend {
    /** The Android level of this phone. */
    val sdk: Int

    /** SHA256SUMS.txt of the release [tag] of [repo]. Throws NetError. */
    fun sums(repo: String, tag: String): String

    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/catalog/Catalog.kt#L550-L556
    // The sums file of [digest] of the release [tag] of [repo], read as fromApk reads it; NetError NOT_FOUND when the release has none.
    // By default a release made before SHA512SUMS.txt: SHA256SUMS.txt alone.
    fun sums(repo: String, tag: String, digest: SumsDigest): String =
        if (digest == SumsDigest.SHA256) sums(repo, tag) else throw NetError(NetError.Kind.NOT_FOUND, message = digest.file)

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PackageStates.kt#L396-L436
    // A choice kept per app by its name across launches, as GrapheneOS keeps a release channel: here the strongest digest an APK of the
    // repo [name] was checked with (StoreBackend keeps it in its prefs). By default nothing is kept.
    // not ported: setPreferredChannelOverride, maybeGetReleaseChannelOverride (taken as setStrongestSums and maybeGetStrongestSums)
    fun setStrongestSums(name: String, ch: SumsDigest) = Unit

    fun maybeGetStrongestSums(name: String): SumsDigest? = null

    /** Downloads [apkName] of the release into [into]; [beforeRead] runs before each read and may throw to stop. Throws NetError. Called by several entries at once. */
    fun download(repo: String, tag: String, apkName: String, into: File, onProgress: (done: Long, total: Long) -> Unit, beforeRead: () -> Unit)

    /** The kit's isolated inspector on [file]; null when it could not read it. Called by several entries at once. */
    suspend fun inspect(file: File): ApkInfo?

    /** The signers (SHA-256, lower case) of the installed [packageName], null when it is not installed. */
    fun installedSigners(packageName: String): Set<String>?

    /** Installs through the kit; [onState] sees each state; returns Done, Failed, or Waiting for a gentle commit. A cancel abandons the session. Never called by two entries at once. */
    suspend fun install(request: InstallRequest, onState: (InstallState) -> Unit): InstallState

    /** Abandons the session in progress. */
    fun cancelInstall()

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/util/PackageManagerUtils.kt#throwIfAppInstallationNotAllowed
    /** Throws UserRestrictionException, with the words to show, when the phone does not let apps install (core/install/InstallAllowed). Nothing by default. */
    fun throwIfAppInstallationNotAllowed() = Unit
}

class InstallQueue(
    private val backend: InstallBackend,
    /** Where the downloads are kept until checked; emptied at each start of the app. */
    private val dir: File,
    private val scope: CoroutineScope,
    /** Store's own package: its entry is installed after every other one has ended. */
    private val ownPackage: String,
    /** Told after an entry is queued: the foreground service starts from it. */
    private val onQueued: () -> Unit = {},
    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PkgInstallerStatusReceiver.kt#onReceive
    // Its STATUS_SUCCESS branch: a request not user initiated tells "Updated apps"; told here when an entry has installed.
    private val onSuccess: (InstallJob) -> Unit = {}
) {
    private val mutable = MutableStateFlow<List<InstallJob>>(emptyList())
    private val lock = Any()

    /** An entry's coroutine, kept under [lock] until it has ended. */
    private class Run(val packageName: String, val job: Job)

    private val running = mutableMapOf<Long, Run>()
    private val serials = AtomicLong()

    // One install at a time: kotlinx' Mutex is fair (waiters are served in the order they asked), so the entry that is ready first is
    // installed first.
    private val installLock = Mutex()

    /** Every entry the queue knows, in the order it came: the active ones, then the finished ones until they are dismissed or queued again. */
    val jobs: StateFlow<List<InstallJob>> = mutable.asStateFlow()

    /**
     * Queues [entry] and starts it at once. False, and nothing changes, when the same app is queued or running already (a second tap) or
     * when the entry has no APK for this phone. A finished entry of the same app is replaced.
     */
    // Source: GrapheneOS' App Store, core/InstallStart.kt, startPackageUpdate and startInstallTaskInner: one coroutine per package, all
    // started together (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallStart.kt).
    fun enqueue(entry: StoreEntry, handOver: Boolean = false, background: Boolean = false, unarchiveId: Int? = null): Boolean {
        if (entry.apkName == null) return false
        var added = false
        synchronized(lock) {
            mutable.update { list ->
                if (list.any { it.entry.packageName == entry.packageName && it.step.active }) {
                    added = false
                    list
                } else {
                    added = true
                    list.filterNot { it.entry.packageName == entry.packageName } +
                        InstallJob(entry, handOver, serials.incrementAndGet(), background = background, unarchiveId = unarchiveId)
                }
            }
            if (added) {
                val job = mutable.value.last { it.entry.packageName == entry.packageName }
                // An earlier entry of the same app, cancelled and still winding down, owns the same file: it ends first.
                val before = running.values.filter { it.packageName == entry.packageName }.map { it.job }
                val child = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        before.joinAll()
                        process(job)
                    } finally {
                        // An entry of this run still in a step that is not over was cancelled while it ran.
                        mutable.update { list -> list.filterNot { it.serial == job.serial && it.step.active } }
                        synchronized(lock) { running.remove(job.serial) }
                    }
                }
                running[job.serial] = Run(entry.packageName, child)
                child.start()
            }
        }
        if (added) onQueued()
        return added
    }

    /** "Update all": every entry whose state is UPDATE, each as [enqueue] takes it. How many were queued. */
    fun enqueueUpdates(statuses: List<AppStatus>): Int =
        statuses.filter { it.state == AppState.UPDATE }.count { enqueue(it.entry, it.handOver) }

    /** Cancels the entry of [packageName], whatever it is doing: it is abandoned and its file deleted. */
    fun cancel(packageName: String) {
        synchronized(lock) {
            running.values.filter { it.packageName == packageName }.forEach { it.job.cancel() }
            mutable.update { list -> list.filterNot { it.entry.packageName == packageName && it.step.active } }
        }
    }

    fun cancelAll() {
        synchronized(lock) {
            running.values.forEach { it.job.cancel() }
            mutable.update { list -> list.filterNot { it.step.active } }
        }
    }

    /** Forgets a finished entry once the person has seen it. */
    fun dismiss(packageName: String) {
        mutable.update { list -> list.filterNot { it.entry.packageName == packageName && !it.step.active } }
    }

    private fun change(serial: Long, transform: (InstallJob) -> InstallJob) {
        mutable.update { list -> list.map { if (it.serial == serial && it.step.active) transform(it) else it } }
    }

    // Store's own update commits last: it waits for every other entry to have ended before it asks for the install turn. An entry queued
    // meanwhile is waited for too, as the loop looks again.
    // Source: GrapheneOS' App Store, core/InstallStart.kt, startPackageUpdate: callbackBeforeCommit = { jobs.awaitAll().awaitAll() }.
    private suspend fun waitForOthers(serial: Long) {
        while (true) {
            val others = synchronized(lock) { running.filterKeys { it != serial }.values.map { it.job }.filter { it.isActive } }
            if (others.isEmpty()) return
            others.joinAll()
        }
    }

    // The partly downloaded files kept after a network failure: package name to "tag/apk" of what the file holds the start of.
    private val partial = ConcurrentHashMap<String, String>()

    private suspend fun process(job: InstallJob) {
        val entry = job.entry
        val name = entry.packageName
        dir.mkdirs()
        val file = File(dir, "$name.apk")
        // A file is resumed only when it is the start of this very tag and APK; any other is deleted (obtainAndWriteApk restarts at 0 on a size that does not fit).
        val holds = "${entry.tag}/${entry.apkName}"
        if (partial[name] != holds) file.delete()
        partial.remove(name)
        // The end of the entry is shown once its file is gone (or kept, after a network failure).
        var end: (InstallJob) -> InstallJob = { it.copy(step = JobStep.DONE, confirm = null) }
        var keep = false
        var installed = false
        try {
            installed = run(job, file)
        } catch (e: CancellationException) {
            // The session is abandoned by run itself, only if this entry held the install turn.
            throw e
        } catch (e: PackageInstallerError) {
            end = { it.copy(step = JobStep.FAILED, why = e.why, detail = e.message, confirm = null) }
        } catch (e: Refused) {
            // The check's own words go to the details; a file that is not the release's (its sum missing or another) says so in one line.
            // Any other check's sentences go to the details too, the row keeps the default plain line.
            val why = if (e.why == StoreChecks.SUM_MISSING || e.why == StoreChecks.SUM_WRONG || e.why == StoreChecks.SUM_WEAKER) NOT_THE_RELEASES else FAILED_DEFAULT
            end = { it.copy(step = JobStep.FAILED, why = why, detail = e.why.takeIf { it != why }, confirm = null) }
        } catch (e: UserRestrictionException) {
            // Never an exception's message as the line: the default plain line, the exception's text only in the copied details.
            end = { it.copy(step = JobStep.FAILED, why = FAILED_DEFAULT, detail = e.message, confirm = null) }
        } catch (e: NetError) {
            // A lost network or Settings' "Only on Wi-Fi" keeps what was read; every other end deletes it.
            keep = e.kind == NetError.Kind.OFFLINE || e.kind == NetError.Kind.METERED || e.kind == NetError.Kind.ROAMING
            val cut = e.kind == NetError.Kind.OFFLINE && file.isFile && file.length() > 0
            end = { it.copy(step = JobStep.FAILED, why = if (cut) DOWNLOAD_CUT else netWords(e), detail = e.toString(), confirm = null) }
        } catch (e: Exception) {
            // Whatever else goes wrong on this entry (a full disk, a refused service) must not stop the others.
            end = { it.copy(step = JobStep.FAILED, why = FAILED_DEFAULT, detail = e.toString(), confirm = null) }
        } finally {
            if (keep && file.isFile && file.length() > 0) partial[name] = holds else file.delete()
        }
        change(job.serial, end)
        // Installed now (a gentle commit is told later, when Android answers).
        if (installed) onSuccess(job)
    }

    /** True once Android has installed it; false when it was committed to wait for Android's constraints (InstallState.Waiting). */
    private suspend fun run(job: InstallJob, file: File): Boolean {
        val entry = job.entry
        val name = entry.packageName
        val serial = job.serial
        // InstallTask.run opens with throwIfAppInstallationNotAllowed(); whether this is an update (params.isUpdate) is whether the app is installed now.
        backend.throwIfAppInstallationNotAllowed()
        val isUpdate = backend.installedSigners(name) != null
        change(serial) { it.copy(step = JobStep.DOWNLOADING, progress = 0f) }
        // 1 and 2: the sum, the file, the sum of the file, the isolated inspector and the checks (Fetch.checked, shared with the door's staging).
        // Every entry does this at the same time as the others.
        val sha512 = Fetch.checked(
            backend, entry, file,
            onProgress = { done, total ->
                change(serial) { it.copy(progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f, bytesDone = done, bytesTotal = total) }
            },
            onChecking = { change(serial) { it.copy(step = JobStep.CHECKING, progress = 1f) } }
        )
        // Checked: it waits for its turn, still shown as CHECKING with the download full. Store's own entry lets every other one end first.
        cancelIfPackageVanished(job, isUpdate)
        if (name == ownPackage) waitForOthers(serial)
        return installLock.withLock {
            // Right before the commit, as InstallTask.run: cancelIfPackageVanished(), throwIfAppInstallationNotAllowed(), job.ensureActive().
            cancelIfPackageVanished(job, isUpdate)
            backend.throwIfAppInstallationNotAllowed()
            currentCoroutineContext().ensureActive()
            // 3. The kit's session, one at a time: no question, Store as the source, the update ownership claimed on a first install.
            change(serial) { it.copy(step = JobStep.INSTALLING) }
            val request = InstallRequest(
                packageName = name,
                files = listOf(file),
                source = InstallOrigin.STORE,
                silent = true,
                claimOwnership = true,
                // Out of sight, an update waits for Android's gentle constraints; never Store's own (Accrescent commits its self update normally).
                gentle = job.background && isUpdate && name != ownPackage,
                unarchiveId = job.unarchiveId,
                // The SHA-512 checked against the release's SHA512SUMS.txt, kept by Android with the app (the kit's SessionChecksums).
                sha512 = if (sha512 != null) mapOf(file.name to sha512) else emptyMap()
            )
            val result = try {
                backend.install(request) { state ->
                    when (state) {
                        is InstallState.Confirm -> change(serial) { it.copy(step = JobStep.CONFIRM, confirm = state.intent) }
                        is InstallState.Working, is InstallState.Writing -> change(serial) { if (it.step == JobStep.CONFIRM) it else it.copy(step = JobStep.INSTALLING) }
                        else -> Unit
                    }
                }
            } catch (e: CancellationException) {
                // Only the entry that holds the install turn abandons the session, before the next one may open its own.
                backend.cancelInstall()
                throw e
            }
            when (result) {
                is InstallState.Done -> true
                is InstallState.Waiting -> false
                is InstallState.Failed -> {
                    val pie = result.failure
                    // PkgInstallerStatusReceiver.onReceive: `if (coarseStatus == STATUS_FAILURE_ABORTED) return`, no dialog and no notification.
                    // The person's own No ends the entry as a cancel does.
                    if (coarseStatus(pie) == PackageInstaller.STATUS_FAILURE_ABORTED) throw CancellationException()
                    val message = listOfNotNull(pie.message, pie.detail?.takeIf { it.isNotBlank() }).distinct().joinToString("\n")
                    // The rest: the kit's own line, or the default when that line names Android's code (no code in a failure, point 1).
                    val code = pie.code
                    // The kit's line without its final period (no user-facing line ends with one).
                    val kitLine = pie.message.takeUnless { it.isBlank() || (code != null && it.contains(code)) }?.removeSuffix(".") ?: FAILED_DEFAULT
                    throw PackageInstallerError(uiErrorMessage(pie) ?: kitLine, message)
                }
                else -> throw Refused("The installation did not finish.")
            }
        }
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt#cancelIfPackageVanished
    // not ported: the isSharedLibrary test (Store lists no shared library) and the call over every task in multiInstall (one session per entry here).
    private fun cancelIfPackageVanished(job: InstallJob, isUpdate: Boolean) {
        val rPackage = job.entry
        if (isUpdate) {
            // pkgManager.getPackageInfoOrNull(rPackage.packageName) == null, through the backend (Installed.read)
            if (backend.installedSigners(rPackage.packageName) == null) {
                // Package that was supposed to be updated vanished, abort installation: a cancel, not a failure.
                throw CancellationException()
            }
        }
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/Errors.kt#InstallError
    // The source's uiErrorMessage: the coarse STATUS_FAILURE_CONFLICT, the legacy INSTALL_FAILED_VERSION_DOWNGRADE and INSTALL_FAILED_INSUFFICIENT_STORAGE,
    // each its plain line (strings.xml installer_error_*), else null. Store adds the coarse STORAGE and BLOCKED, which its own installer meets.
    // not ported: titleResource, msgPrefix (the dialog's title says "<App> was not installed"), message and the details prefix (Copy adds them, ErrorDetails.kt).
    // not ported: pkgInstallerError (the kit's InstallFailure is the error here, given as `pie`).
    private fun uiErrorMessage(pie: InstallFailure): String? {
        val coarseStatus = coarseStatus(pie)
        // the source's legacy pie.status: the kit's InstallFailure.code, the INSTALL_FAILED_* name Android gave
        val status = pie.code
        val res = if (coarseStatus == PackageInstaller.STATUS_FAILURE_CONFLICT) {
            installer_error_conflict
        } else if (status == "INSTALL_FAILED_VERSION_DOWNGRADE") {
            installer_error_version_downgrade
        } else if (status == "INSTALL_FAILED_INSUFFICIENT_STORAGE" || coarseStatus == PackageInstaller.STATUS_FAILURE_STORAGE) {
            installer_error_insufficient_storage
        } else if (coarseStatus == PackageInstaller.STATUS_FAILURE_BLOCKED) {
            installer_error_blocked
        } else {
            return null
        }
        return res
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PkgInstallerStatusReceiver.kt#onReceive
    // The source's `coarseStatus = extras.getNumber<Int>(PackageInstaller.EXTRA_STATUS)` and its status and message beside it. The install kit hands over
    // an InstallFailure, not the extras: its status is EXTRA_STATUS (or the kit's own SESSION_*), its code the legacy INSTALL_FAILED_* name
    // (Modules shared/install, core/install/InstallMessages.kt, failure); a failure without a status counts as STATUS_FAILURE.
    // not ported: the request, sessionId, STATUS_PENDING_USER_ACTION and STATUS_SUCCESS branches, the completion channel, the notifications and the
    // ErrorDialog's pending action (the install kit's Installer and InstallNotices hold them).
    private fun coarseStatus(pie: InstallFailure): Int {
        return pie.status ?: PackageInstaller.STATUS_FAILURE
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PkgInstallerStatusReceiver.kt#PackageInstallerError
    // The source's PackageInstallerError(request, status, message, coarseStatus): the status in plain words and `message`, the technical text Copy copies:
    // the kit's line and its InstallFailure.detail (Modules shared/install, core/install/InstallMessages.kt), the system's text, cleaned.
    // not ported: request, status, coarseStatus (the queue knows its entry; [why] is already the plain line) and Parcelable (the error never leaves the process).
    private class PackageInstallerError(val why: String, override val message: String) : Exception(why)

    private companion object {
        // GrapheneOS' strings.xml installer_error_conflict, installer_error_version_downgrade, installer_error_insufficient_storage, each a line of its own.
        const val installer_error_conflict = "It conflicts with another app"
        const val installer_error_version_downgrade = "A newer version is already installed"
        const val installer_error_insufficient_storage = "Not enough storage space"
        const val installer_error_blocked = "Android blocked the install"
        const val DOWNLOAD_CUT = "The download was cut"
        const val NOT_THE_RELEASES = "The file was not the release's"
        const val FAILED_DEFAULT = "The installation could not be done"
    }

    // One plain line each, no final period, the words of Home's own messages (strings.xml error_offline, error_not_answering).
    private fun netWords(e: NetError): String = when (e.kind) {
        NetError.Kind.OFFLINE -> "You are offline"
        NetError.Kind.RATE_LIMITED -> "GitHub is not answering"
        NetError.Kind.NOT_FOUND -> "The release has no such file"
        NetError.Kind.REFUSED -> "GitHub is not answering"
        // Settings' "Only on Wi-Fi", checked by StoreBackend.download (https://developer.android.com/training/basics/network-ops/managing).
        NetError.Kind.METERED -> "Waiting for Wi-Fi"
        NetError.Kind.ROAMING -> "Waiting for a network that is not roaming"
    }
}
