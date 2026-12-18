package com.yaz.store.data.update

// The background check, ported from GrapheneOS' App Store (MIT, https://github.com/GrapheneOS/AppStore):
// - autoupdate/AutoUpdatePrefs.kt: updateJobs / scheduleUpdateCheckJob (a periodic JobInfo built with JobScheduler, cancelled when the
//   setting is off, left alone when the same job is pending already) and its network constraint (JobInfo.NETWORK_TYPE_UNMETERED, one of the
//   choices of its job network type);
// - autoupdate/UpdateCheckJob.kt: a JobService that asks the repo for the latest packages, collects the outdated ones and shows an
//   "updates available" notification that opens the app (its title counts the updates, its text names them); the updates Store may
//   install silently go through the queue with Android's gentle constraints (AutoUpdate below), the others stay in the notification.
// Changes: the setting is Store's own and off by default; one job a day; setPersisted(false), because a persisted job needs
// RECEIVE_BOOT_COMPLETED, which Store does not ask for (https://developer.android.com/reference/android/app/job/JobInfo.Builder#setPersisted(boolean)):
// after a restart of the phone the job is scheduled again the first time Store opens (StoreApplication); the check is Catalog.load and
// Installed.statuses, the screens' own; only the notification is new.
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.yaz.store.MainActivity
import com.yaz.store.R
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.Catalog
import com.yaz.store.data.catalog.Installed
import com.yaz.store.data.install.InstallQueue
import com.yaz.store.data.install.JobStep
import com.yaz.store.data.settings.Settings
import com.yaz.store.data.settings.SettingsStore
import android.os.Build
import kotlinx.coroutines.flow.first
import com.yaz.store.data.settings.getAutoUpdateJobNetworkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Schedules and cancels the check (GrapheneOS' AutoUpdatePrefs.updateJobs). */
object UpdateJobs {
    const val JOB_ID = 7402
    private const val DAY = 24L * 60 * 60 * 1000

    /**
     * Makes the scheduler match [settings]: the job once a day on the network the person chose (any, not roaming or unmetered;
     * GrapheneOS' AutoUpdatePrefs.getAutoUpdateJobNetworkType), or no job.
     */
    fun sync(context: Context, settings: Settings) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val pending = scheduler.getPendingJob(JOB_ID)
        if (!settings.backgroundCheck) {
            if (pending != null) scheduler.cancel(JOB_ID)
            return
        }
        // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/autoupdate/AutoUpdatePrefs.kt#getAutoUpdateJobNetworkType
        val networkType = getAutoUpdateJobNetworkType(settings)
        // The same job is left alone, so a start of the app does not push its next run back.
        if (pending != null && pending.isPeriodic && pending.intervalMillis == DAY && pending.networkType == networkType) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
            .setRequiredNetworkType(networkType)
            .setPeriodic(DAY)
            .setPersisted(false)
            .build()
        scheduler.schedule(info)
    }
}

/** What the notification says: the count and the names. Pure, so a test reads it. */
object UpdateNotice {
    fun waiting(statuses: List<AppStatus>): List<AppStatus> = statuses.filter { it.state == AppState.UPDATE }

    private const val CHANNEL = "updates"
    private const val ID = 7403

    // The channel of a notification that is meant to be seen: default importance, no badge (GrapheneOS' Notifications.kt has one channel per kind).
    private fun channel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun show(context: Context, waiting: List<AppStatus>) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        channel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_store)
            .setContentTitle(context.resources.getQuantityString(R.plurals.notice_updates, waiting.size, waiting.size))
            .setContentText(waiting.joinToString { it.entry.label })
            .setStyle(NotificationCompat.BigTextStyle())
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        // https://raw.githubusercontent.com/android/snippets/main/compose/snippets/src/main/java/com/example/compose/snippets/notifications/NotificationsSnippets.kt#showNotification
        // not ported: ActivityCompat#requestPermissions TODO (platform: no activity to ask from)
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { manager.notify(ID, notification) }
    }
}

// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#selfResponsibleForUpdatingPackage
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#shouldAutoUpdatePackage
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#downloadAndInstall
// Which updates the daily job installs itself: Accrescent's shouldAutoUpdatePackage (Store responsible for the package, and never an app
// re-enabled by its update: from API 34 the session keeps it off, setApplicationEnabledSettingPersistent) and its downloadAndInstall's
// gentle path, which needs API 34: below it nothing is committed in the background and every update stays in the notice.
// Changes: the responsible installer is the installer of record or the update owner (InstalledFacts, Installed.read); every check of
// the queue (StoreChecks) runs before a session; the queue stays the one place that installs, Store's own update last and not gentle.
object AutoUpdate {

    /** Accrescent's selfResponsibleForUpdatingPackage: Store installed it, owns its updates, or it is Store itself. */
    fun selfResponsibleForUpdatingPackage(status: AppStatus, selfPkg: String): Boolean {
        val responsibleInstaller = status.installed?.installer
        val updateOwner = status.installed?.updateOwner
        return responsibleInstaller == selfPkg || updateOwner == selfPkg || status.entry.packageName == selfPkg
    }

    /** Accrescent's shouldAutoUpdatePackage, on [sdk]. */
    fun shouldAutoUpdatePackage(status: AppStatus, selfPkg: String, sdk: Int): Boolean {
        val wouldReenable = if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) false else status.installed?.enabled == false
        return !wouldReenable && selfResponsibleForUpdatingPackage(status, selfPkg)
    }

    /**
     * The job's updates: each of [waiting] Store may install silently is handed to [enqueue] (the queue, background), on API 34 and
     * later only; [ended] waits for those packages' entries to end and gives the ones that failed. What is left goes to the notice.
     */
    suspend fun downloadAndInstall(
        waiting: List<AppStatus>,
        selfPkg: String,
        sdk: Int,
        enqueue: (AppStatus) -> Boolean,
        ended: suspend (Set<String>) -> Set<String>
    ): List<AppStatus> {
        if (sdk < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return waiting
        val (isGentle, rest) = waiting.partition { it.state == AppState.UPDATE && !it.handOver && shouldAutoUpdatePackage(it, selfPkg, sdk) }
        val queued = isGentle.filter(enqueue)
        val failed = if (queued.isEmpty()) emptySet() else ended(queued.map { it.entry.packageName }.toSet())
        return rest + isGentle.filter { it !in queued || it.entry.packageName in failed }
    }
}

class UpdateCheckJob : JobService(), KoinComponent {
    private val catalog: Catalog by inject()
    private val queue: InstallQueue by inject()
    private val settings: SettingsStore by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/autoupdate/UpdateCheckJob.kt#UpdateCheckJob
    // GrapheneOS' UpdateCheckJob.onStartJob: the work in a coroutine, the repo updated with retries, the outdated packages collected,
    // then (its AutoUpdatePrefs.maybeScheduleAutoUpdateJob) the auto-update; jobFinished ends it, onStopJob cancels it. Here the update
    // is AutoUpdate.downloadAndInstall through the queue, and the setting turned off meanwhile cancels the job instead.
    // not ported: showUpdatesAvailableNotification (UpdateNotice.show above), showAllUpToDateNotification and
    // showUpdateCheckFailedNotification (Store shows no status notice)
    override fun onStartJob(params: JobParameters): Boolean {
        if (!settings.current.backgroundCheck) {
            UpdateJobs.sync(applicationContext, settings.current)
            return false
        }
        work = scope.launch {
            // Forced (a daily check is not throttled), a network failure tried again (Catalog.requestRepoUpdateRetrying).
            val result = catalog.requestRepoUpdateRetrying(force = true) ?: return@launch jobFinished(params, false)
            val outdatedPackageGroups = UpdateNotice.waiting(Installed.statuses(applicationContext, result.entries))
            val rest = AutoUpdate.downloadAndInstall(
                outdatedPackageGroups, packageName, Build.VERSION.SDK_INT,
                enqueue = { queue.enqueue(it.entry, it.handOver, background = true) },
                ended = { pkgs ->
                    val jobs = queue.jobs.first { list -> list.none { it.entry.packageName in pkgs && it.step.active } }
                    // The finished entries leave the queue: Home reads the phone again when it opens.
                    pkgs.forEach { queue.dismiss(it) }
                    jobs.filter { it.entry.packageName in pkgs && it.step == JobStep.FAILED }.map { it.entry.packageName }.toSet()
                }
            )
            if (rest.isNotEmpty()) UpdateNotice.show(applicationContext, rest)
            // Nothing read at all: tried again later by the scheduler's own back-off.
            jobFinished(params, result.entries.isEmpty() && result.error != null)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        scope.cancel()
        // "true" means "reschedule the job" (GrapheneOS' UpdateCheckJob.onStopJob).
        return true
    }
}
