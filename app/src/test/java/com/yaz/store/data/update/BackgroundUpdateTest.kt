package com.yaz.store.data.update

import android.app.AlarmManager
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.core.apk.ApkInfo
import com.yaz.store.core.install.InstallRequest
import com.yaz.store.core.install.InstallState
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.InstalledFacts
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.install.InstallBackend
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.InstallQueue
import com.yaz.store.data.install.JobStep
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.settings.Settings
import com.yaz.store.data.trust.OurKeys
import java.io.File
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

// Updates in the background as Accrescent's gentle path
// (https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#downloadAndInstall,
// shouldAutoUpdatePackage) and the daily job as GrapheneOS' AutoUpdatePrefs schedules it
// (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/autoupdate/AutoUpdatePrefs.kt), with a fake
// phone and network under the real queue, then the battery rule: nothing left but the person's own daily job.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BackgroundUpdateTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val self = "com.yaz.store"
    private val ours = OurKeys.DIGESTS.first()
    private val bytes = ByteArray(3000) { (it % 251).toByte() }
    private lateinit var scope: CoroutineScope
    private lateinit var backend: Fake
    private lateinit var queue: InstallQueue
    private val succeeded = MutableStateFlow<List<String>>(emptyList())

    private fun entry(pkg: String) = StoreEntry(
        repo = pkg.substringAfterLast('.'), tag = "v2", packageName = pkg, label = pkg.substringAfterLast('.'), description = "",
        versionCode = 20, versionName = "2.0", minSdk = 31, apkName = "$pkg.apk", iconUrl = null
    )

    private fun status(pkg: String, installer: String? = self, owner: String? = null, enabled: Boolean = true, handOver: Boolean = false) =
        AppStatus(entry(pkg), AppState.UPDATE, InstalledFacts(10, "1.0", setOf(ours), installer, owner, enabled), handOver)

    private inner class Fake : InstallBackend {
        override val sdk = 36
        val installs: MutableList<InstallRequest> = Collections.synchronizedList(mutableListOf())
        var outcome: (InstallRequest) -> InstallState = { InstallState.Waiting(it.packageName) }
        override fun sums(repo: String, tag: String): String {
            val f = File(temp.root, "sum-$repo").apply { writeBytes(bytes) }
            return "${ReleaseNet.sha256(f)}  com.yaz.$repo.apk\n"
        }
        override fun download(repo: String, tag: String, apkName: String, into: File, onProgress: (Long, Long) -> Unit, beforeRead: () -> Unit) {
            into.parentFile?.mkdirs()
            into.writeBytes(bytes)
        }
        override suspend fun inspect(file: File): ApkInfo = ApkInfo(
            packageName = file.name.removeSuffix(".apk"), versionCode = 20, versionName = "2.0", splitName = null, isFeatureSplit = false,
            configForSplit = null, isSplitRequired = false, minSdk = 31, permissions = emptyList(), abis = emptyList(), verified = true,
            signers = listOf(ours), label = null
        )
        override fun installedSigners(packageName: String): Set<String> = setOf(ours)
        override suspend fun install(request: InstallRequest, onState: (InstallState) -> Unit): InstallState {
            installs += request
            return outcome(request)
        }
        override fun cancelInstall() = Unit
    }

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        backend = Fake()
        queue = InstallQueue(backend, File(temp.root, "downloads"), scope, ownPackage = self, onSuccess = { job: InstallJob ->
            if (job.background) succeeded.update { it + job.entry.packageName }
        })
    }

    @After
    fun tearDown() {
        scope.cancel()
        // The battery rule after every path: no service started, no alarm, no wakelock.
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNull(shadowOf(context as android.app.Application).nextStartedService)
        assertTrue(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        assertNull(ShadowPowerManager.getLatestWakeLock())
    }

    // The job's own step, through the real queue: its ended waits for the entries and gives the failed ones.
    private fun run(waiting: List<AppStatus>, sdk: Int = 36): List<AppStatus> = runBlocking {
        withTimeout(10_000) {
            AutoUpdate.downloadAndInstall(waiting, self, sdk,
                enqueue = { queue.enqueue(it.entry, it.handOver, background = true) },
                ended = { pkgs ->
                    val jobs = queue.jobs.first { list -> list.none { it.entry.packageName in pkgs && it.step.active } }
                    jobs.filter { it.entry.packageName in pkgs && it.step == JobStep.FAILED }.map { it.entry.packageName }.toSet()
                })
        }
    }

    @Test
    fun `an update Store holds is committed gently, the others stay in the notice`() {
        val rest = run(listOf(status("com.yaz.alpha"), status("com.yaz.beta", installer = "other", handOver = true)))
        val request = backend.installs.single()
        assertEquals("com.yaz.alpha", request.packageName)
        assertTrue(request.gentle)
        assertEquals(listOf("com.yaz.beta"), rest.map { it.entry.packageName })
        // Waiting for Android: nothing told yet (told when Android answers, UpdatedNotices.onReceive).
        assertTrue(succeeded.value.isEmpty())
    }

    @Test
    fun `the update owner counts as Store, a refused install goes back to the notice`() {
        backend.outcome = { InstallState.Failed(com.yaz.store.core.install.InstallFailure("no")) }
        val rest = run(listOf(status("com.yaz.alpha", installer = "other", owner = self)))
        assertTrue(backend.installs.single().gentle)
        assertEquals(listOf("com.yaz.alpha"), rest.map { it.entry.packageName })
        assertTrue(succeeded.value.isEmpty())
    }

    @Test
    fun `below Android 14 nothing is committed in the background`() {
        val waiting = listOf(status("com.yaz.alpha"))
        assertEquals(waiting, run(waiting, sdk = 33))
        assertTrue(backend.installs.isEmpty())
        // Before 34 an app turned off would come back on: never auto-updated (Accrescent's wouldReenable).
        assertFalse(AutoUpdate.shouldAutoUpdatePackage(status("com.yaz.alpha", enabled = false), self, 33))
        assertTrue(AutoUpdate.shouldAutoUpdatePackage(status("com.yaz.alpha", enabled = false), self, 34))
    }

    @Test
    fun `Store's own update is never gentle and an install done at once is told`() {
        backend.outcome = { InstallState.Done(it.packageName) }
        run(listOf(status(self)))
        assertFalse(backend.installs.single().gentle)
        // The queue ends the job before it tells it: the notice is waited for.
        assertEquals(listOf(self), runBlocking { withTimeout(10_000) { succeeded.first { it.isNotEmpty() } } })
    }

    @Test
    fun `an update the person starts is committed at once`() {
        backend.outcome = { InstallState.Done(it.packageName) }
        queue.enqueue(entry("com.yaz.alpha"))
        runBlocking {
            withTimeout(10_000) {
                queue.jobs.first { list -> list.any { !it.step.active } }
                // Joined: a notice would come after the job's end.
                scope.coroutineContext.job.children.toList().joinAll()
            }
        }
        assertFalse(backend.installs.single().gentle)
        // A person's own install is not told by a notice (GrapheneOS: only a request not user initiated).
        assertTrue(succeeded.value.isEmpty())
    }

    @Test
    fun `the daily job follows the setting, and is cancelled when it is switched off`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        UpdateJobs.sync(context, Settings(backgroundCheck = false))
        assertTrue(scheduler.allPendingJobs.isEmpty())
        UpdateJobs.sync(context, Settings(backgroundCheck = true))
        assertEquals(listOf(UpdateJobs.JOB_ID), scheduler.allPendingJobs.map { it.id })
        assertTrue(scheduler.allPendingJobs.single().isPeriodic)
        UpdateJobs.sync(context, Settings(backgroundCheck = false))
        assertTrue(scheduler.allPendingJobs.isEmpty())
    }
}
