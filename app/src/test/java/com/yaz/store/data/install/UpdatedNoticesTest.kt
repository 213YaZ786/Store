package com.yaz.store.data.install

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.MainActivity
import com.yaz.store.core.install.InstallEvent
import com.yaz.store.core.install.SessionRegistry
import com.yaz.store.core.install.SessionStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// The notice of an update done out of sight, as GrapheneOS' "Updated apps" channel and its STATUS_SUCCESS branch
// (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PkgInstallerStatusReceiver.kt#onReceive),
// and Accrescent's answer to a committed session
// (https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/receivers/InstallerSessionCommitBroadcastReceiver.kt#onReceive).
@RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class UpdatedNoticesTest {

    private lateinit var context: Application
    private lateinit var manager: NotificationManager

    private class MapStore(val records: MutableMap<String, String> = mutableMapOf()) : SessionStore {
        override fun all(): Map<String, String> = records.toMap()
        override fun put(key: String, value: String) { records[key] = value }
        override fun remove(key: String) { records.remove(key) }
    }

    private fun installed(pkg: String, label: String, versionName: String) {
        val info = PackageInfo().apply {
            packageName = pkg
            this.versionName = versionName
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                nonLocalizedLabel = label
            }
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = context.getSystemService(NotificationManager::class.java)
        installed("com.yaz.alpha", "Alpha", "2026.12.1")
        installed("com.yaz.beta", "Beta", "2026.12.2")
    }

    @After
    fun tearDown() {
        // The battery rule: no service left behind by any path.
        assertNull(shadowOf(context).nextStartedService)
    }

    private fun shown() = manager.activeNotifications.filter { it.id == UpdatedNotices.ID_UPDATED }

    @Test
    fun `an update done out of sight is told once, silent, on a low channel`() {
        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        val notice = shown().single()
        assertEquals("com.yaz.alpha", notice.tag)
        assertEquals("Alpha updated", notice.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("2026.12.1", notice.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(notice.notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(notice.notification.contentIntent != null)
        val channel = manager.getNotificationChannel(UpdatedNotices.CH_AUTO_UPDATE_UPDATED_PACKAGES)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        // Again for the same app: replaced, not added.
        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        assertEquals(1, shown().size)
    }

    @Test
    fun `several are grouped under a summary`() {
        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        UpdatedNotices.showUpdated(context, "com.yaz.beta")
        assertEquals(2, shown().size)
        val summary = manager.activeNotifications.single { it.id == UpdatedNotices.SUMMARY_ID }
        assertTrue(summary.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals(UpdatedNotices.GROUP_AUTO_UPDATE_JOB, summary.notification.group)
    }

    @Test
    fun `nothing while Store is in front, and every notice goes when Store opens`() {
        val front = Robolectric.buildActivity(Activity::class.java).get()
        ConfirmNotices.onActivityResumedOrPaused(front, true)
        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        assertTrue(shown().isEmpty())
        ConfirmNotices.onActivityResumedOrPaused(front, false)

        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        UpdatedNotices.showUpdated(context, "com.yaz.beta")
        val main = Robolectric.buildActivity(MainActivity::class.java).get()
        ConfirmNotices.onActivityResumedOrPaused(main, true)
        assertTrue(manager.activeNotifications.isEmpty())
        ConfirmNotices.onActivityResumedOrPaused(main, false)
    }

    @Test
    fun `a gentle session is told on success only, and its record ends either way`() {
        val store = MapStore()
        val registry = SessionRegistry(store, token = "now")
        registry.waiting(5, "com.yaz.alpha", 0)
        registry.waiting(6, "com.yaz.beta", 0)
        fun event(id: Int, status: Int) = InstallEvent(id, status, null, null, null, null)

        UpdatedNotices.onReceive(context, event(6, PackageInstaller.STATUS_FAILURE), registry)
        assertTrue(shown().isEmpty())
        UpdatedNotices.onReceive(context, event(7, PackageInstaller.STATUS_SUCCESS), registry) // not a waiting session
        assertTrue(shown().isEmpty())
        UpdatedNotices.onReceive(context, event(5, PackageInstaller.STATUS_SUCCESS), registry)
        assertEquals(listOf("com.yaz.alpha"), shown().map { it.tag })
        assertTrue(store.records.isEmpty())
    }

    @Test
    fun `no notice when notifications are off`() {
        shadowOf(manager).setNotificationsEnabled(false)
        UpdatedNotices.showUpdated(context, "com.yaz.alpha")
        assertTrue(manager.activeNotifications.isEmpty())
        assertNull(manager.getNotificationChannel(UpdatedNotices.CH_AUTO_UPDATE_UPDATED_PACKAGES))
    }
}
