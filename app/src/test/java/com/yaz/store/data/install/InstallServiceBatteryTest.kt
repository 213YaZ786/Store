package com.yaz.store.data.install

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.core.apk.ApkInfo
import com.yaz.store.core.install.InstallFailure
import com.yaz.store.core.install.InstallRequest
import com.yaz.store.core.install.InstallState
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.trust.OurKeys
import java.io.File
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

// The battery rule for the install queue's foreground service, as BackgroundUpdateTest checks its daily job: the real queue on a fake phone
// and network (BackgroundUpdateTest's Fake), the real InstallService started as InstallService.onQueued starts it, then each way out
// (the last entry done, a failure, the notification's Cancel, its Cancel all, Android's dataSync time limit): the service leaves the
// foreground with its notification removed and stops itself; after the run nothing is left, no service to start, no job scheduled, no
// alarm, no wakelock.
// https://github.com/213YaZ786/Store/blob/main/app/src/test/java/com/yaz/store/data/update/BackgroundUpdateTest.kt#BackgroundUpdateTest
// not ported: status, run and the six tests of the background path (AutoUpdate, gentle commits, UpdateJobs: BackgroundUpdateTest keeps
// them), succeeded (the queue's onSuccess has nothing to tell here)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class InstallServiceBatteryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val self = "com.yaz.store"
    private val ours = OurKeys.DIGESTS.first()
    private val bytes = ByteArray(3000) { (it % 251).toByte() }
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var scope: CoroutineScope
    private lateinit var backend: Fake
    private lateinit var queue: InstallQueue
    private var service: ServiceController<InstallService>? = null

    private fun entry(pkg: String) = StoreEntry(
        repo = pkg.substringAfterLast('.'), tag = "v2", packageName = pkg, label = pkg.substringAfterLast('.'), description = "",
        versionCode = 20, versionName = "2.0", minSdk = 31, apkName = "$pkg.apk", iconUrl = null
    )

    // BackgroundUpdateTest's Fake, its install held on a gate until the test answers it.
    private inner class Fake : InstallBackend {
        override val sdk = 36
        val installs: MutableList<InstallRequest> = Collections.synchronizedList(mutableListOf())
        val gate = CompletableDeferred<(InstallRequest) -> InstallState>()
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
            return gate.await()(request)
        }
        override fun cancelInstall() = Unit
    }

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        backend = Fake()
        queue = InstallQueue(backend, File(temp.root, "downloads"), scope, ownPackage = self, onQueued = { InstallService.onQueued(context) })
        startKoin { modules(module { single { queue } }) }
    }

    @After
    fun tearDown() {
        service?.destroy()
        scope.cancel()
        stopKoin()
        // The battery rule after every path: no service left to start, no job, no alarm, no wakelock.
        assertNull(shadowOf(context).nextStartedService)
        assertTrue(context.getSystemService(JobScheduler::class.java).allPendingJobs.isEmpty())
        assertTrue(shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty())
        assertNull(ShadowPowerManager.getLatestWakeLock())
    }

    // An entry queued: onQueued asks for the service, which is started with that intent and goes to the foreground with its notification;
    // the entries queued while it runs ask for nothing more.
    private fun queued(vararg pkgs: String) {
        queue.enqueue(entry(pkgs.first()))
        val start: Intent = shadowOf(context).nextStartedService
        assertEquals(InstallService::class.java.name, start.component?.className)
        service = Robolectric.buildService(InstallService::class.java, start).create().startCommand(0, 1)
        pkgs.drop(1).forEach { queue.enqueue(entry(it)) }
        idle()
        assertEquals(InstallNotices.ID, shadowOf(service!!.get()).lastForegroundNotificationId)
        assertNotNull(shown())
        until("an install held") { backend.installs.isNotEmpty() }
    }

    private fun shown() = context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == InstallNotices.ID }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // Waits on the queue's IO threads, the main looper run so the service collects what they post; capped.
    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < end) { "Timed out waiting for $what" }
            idle()
            Thread.sleep(10)
        }
        idle()
    }

    private fun ended() = runBlocking { withTimeout(10_000) { queue.jobs.first { list -> list.none { it.step.active } } } }

    // Out of the foreground, the notification removed, stopped by itself.
    private fun assertStopped() {
        until("the service stopping") { shadowOf(service!!.get()).isStoppedBySelf }
        val shadow = shadowOf(service!!.get())
        assertTrue(shadow.isForegroundStopped)
        assertTrue(shadow.notificationShouldRemoved)
        assertNull(shown())
    }

    @Test
    fun `the last entry done stops the service and removes its notification`() {
        queued("com.yaz.alpha")
        backend.gate.complete { InstallState.Done(it.packageName) }
        ended()
        assertStopped()
    }

    @Test
    fun `a failure stops the service and removes its notification`() {
        queued("com.yaz.alpha")
        backend.gate.complete { InstallState.Failed(InstallFailure("no")) }
        assertEquals(JobStep.FAILED, ended().single().step)
        assertStopped()
    }

    @Test
    fun `the notification's Cancel stops the service`() {
        queued("com.yaz.alpha")
        InstallCancelReceiver().onReceive(context, InstallCancelReceiver.cancelIntent(context, "com.yaz.alpha"))
        ended()
        assertStopped()
    }

    @Test
    fun `Cancel all ends every entry and stops the service`() {
        queued("com.yaz.alpha", "com.yaz.beta")
        InstallCancelReceiver().onReceive(context, InstallCancelReceiver.cancelIntent(context, null))
        ended()
        assertStopped()
        assertEquals(1, backend.installs.size)
    }

    @Test
    fun `Android's time limit cancels the queue and stops the service`() {
        queued("com.yaz.alpha")
        service!!.get().onTimeout(1, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        ended()
        assertStopped()
    }
}
