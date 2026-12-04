package com.yaz.store.data.install

import android.content.pm.Checksum
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import com.yaz.store.core.install.InstallOrigin
import com.yaz.store.core.install.InstallRequest
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.core.install.InstallEvent
import com.yaz.store.core.install.InstallEvents
import com.yaz.store.core.install.InstallState
import com.yaz.store.core.install.Installer
import com.yaz.store.core.install.SessionChecksums
import com.yaz.store.core.install.SessionExtras
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import com.yaz.store.core.install.SessionRegistry
import com.yaz.store.core.install.SessionStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The session of a store's install as GrapheneOS' makeSessionParams and Accrescent's createSessionParams set it
// (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt#makeSessionParams,
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/data/appmanager/AppManager.kt#createSessionParams),
// on the platform's own SessionParams of API 34 and 36 (Robolectric), its fields read back by reflection as SessionChoicesTest does;
// and the start-up sweep of GrapheneOS' InstallerSessions.init
// (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallerSessions.kt#InstallerSessions).
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SessionDutiesTest {

    private val files = listOf(File("base.apk"))
    private val store = InstallRequest("com.yaz.alpha", files, InstallOrigin.STORE, silent = true, claimOwnership = true)
    private val restore = InstallRequest("com.yaz.alpha", files, InstallOrigin.STORE, silent = true, claimOwnership = true, unarchiveId = 7)

    private fun field(params: PackageInstaller.SessionParams, name: String): Any? =
        PackageInstaller.SessionParams::class.java.getDeclaredField(name).apply { isAccessible = true }.get(params)

    private fun applied(extras: SessionExtras) = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).also { extras.applyTo(it) }

    @Test
    @Config(sdk = [34])
    fun `on API 34 an update is bulk, an install fast, and the enabled setting is kept`() {
        val update = SessionExtras.of(store, 34, isUpdate = true)
        assertEquals(SessionExtras(PackageManager.INSTALL_SCENARIO_BULK, true, null), update)
        val params = applied(update)
        assertEquals(PackageManager.INSTALL_SCENARIO_BULK, field(params, "installScenario"))
        assertEquals(true, field(params, "applicationEnabledSettingPersistent"))

        val install = SessionExtras.of(store, 34, isUpdate = false)
        assertEquals(PackageManager.INSTALL_SCENARIO_FAST, field(applied(install), "installScenario"))
        // The unarchive id needs API 35.
        assertNull(SessionExtras.of(restore, 34, isUpdate = false).unarchiveId)
    }

    @Test
    @Config(sdk = [36])
    fun `on API 36 the same, and an unarchive carries its id`() {
        val update = applied(SessionExtras.of(store, 36, isUpdate = true))
        assertEquals(PackageManager.INSTALL_SCENARIO_BULK, field(update, "installScenario"))
        assertEquals(true, field(update, "applicationEnabledSettingPersistent"))
        val params = applied(SessionExtras.of(restore, 36, isUpdate = false))
        assertEquals(PackageManager.INSTALL_SCENARIO_FAST, field(params, "installScenario"))
        assertEquals(7, field(params, "unarchiveId"))
    }

    @Test
    fun `below 34 the enabled setting is not asked, and a file the person opens keeps the defaults`() {
        assertFalse(SessionExtras.of(store, 33, isUpdate = true).applicationEnabledSettingPersistent)
        assertEquals(SessionExtras(null, false, null), SessionExtras.of(InstallRequest("com.yaz.alpha", files), 36, isUpdate = true))
    }

    // The installer's checksum of each file, Checksum(TYPE_WHOLE_SHA512, value) given by Session.setChecksums(name, checksums, signature)
    // (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/PackageInstaller.java#L1830-L1872,
    // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/Checksum.java#Checksum).
    // The session is the platform's own Session over a proxy of its binder interface, IPackageInstallerSession, that records the call
    // (java.lang.reflect.Proxy); Robolectric's ShadowSession has no setChecksums.
    private val sha512 = ByteArray(64) { it.toByte() }

    @Test
    @Config(sdk = [36])
    fun `a SHA-512 handed by the caller becomes the session's whole-file checksum of that file`() {
        val request = InstallRequest("com.yaz.alpha", files, InstallOrigin.STORE, silent = true, sha512 = mapOf("base.apk" to sha512))
        val checksums = SessionChecksums.of(request, 36).checksums
        assertEquals(setOf("base.apk"), checksums.keys)
        val checksum = checksums.getValue("base.apk").single()
        assertEquals(Checksum.TYPE_WHOLE_SHA512, checksum.type)
        assertTrue(checksum.value.contentEquals(sha512))

        val iface = Class.forName("android.content.pm.IPackageInstallerSession")
        val calls = mutableListOf<Array<Any?>>()
        val binder = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            if (method.name == "setChecksums") calls += args.orEmpty().toList().toTypedArray()
            null
        }
        val session = PackageInstaller.Session::class.java.getConstructor(iface).newInstance(binder)
        SessionChecksums.of(request, 36).applyTo(session)
        val call = calls.single()
        assertEquals("base.apk", call[0])
        val handed = (call[1] as Array<*>).single() as Checksum
        assertEquals(Checksum.TYPE_WHOLE_SHA512, handed.type)
        assertTrue(handed.value.contentEquals(sha512))
        // No signature over the checksums.
        assertNull(call[2])
    }

    @Test
    @Config(sdk = [36])
    fun `no checksum without a digest, for another file, of another length, or below API 31`() {
        assertTrue(SessionChecksums.of(store, 36).checksums.isEmpty())
        assertTrue(SessionChecksums.of(InstallRequest("com.yaz.alpha", files, sha512 = mapOf("other.apk" to sha512)), 36).checksums.isEmpty())
        assertTrue(SessionChecksums.of(InstallRequest("com.yaz.alpha", files, sha512 = mapOf("base.apk" to ByteArray(32))), 36).checksums.isEmpty())
        assertTrue(SessionChecksums.of(InstallRequest("com.yaz.alpha", files, sha512 = mapOf("base.apk" to sha512)), 30).checksums.isEmpty())
    }

    // Robolectric's session (ShadowPackageInstaller) is built over no binder, so the platform's own setChecksums
    // (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/PackageInstaller.java#L1830-L1872)
    // throws there, as a platform that refuses it would. The install still commits; Android's answer is the receiver's event, posted
    // here as InstallResultReceiver posts it.
    @Test
    @Config(sdk = [36])
    fun `a session whose setChecksums throws still commits, and the install ends as a success`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val apk = File(app.cacheDir, "base.apk").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        val installer = Installer(app, SessionRegistry(MapStore(), token = "now"))
        val request = InstallRequest("com.yaz.alpha", listOf(apk), InstallOrigin.STORE, silent = true, sha512 = mapOf("base.apk" to sha512))
        runBlocking { installer.install(request) }
        // Committed: no failure from the refused checksum.
        assertEquals(InstallState.Working, installer.state.value)
        val id = app.packageManager.packageInstaller.allSessions.single().sessionId
        // The same session's setChecksums does throw: the install above went past it.
        val thrown = runCatching { SessionChecksums.of(request, 36).applyTo(app.packageManager.packageInstaller.openSession(id)) }.exceptionOrNull()
        assertTrue(thrown is RuntimeException)
        InstallEvents.post(InstallEvent(id, PackageInstaller.STATUS_SUCCESS, null, null, "com.yaz.alpha", null))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(InstallState.Done("com.yaz.alpha"), installer.state.value)
    }

    private class MapStore(val records: MutableMap<String, String> = mutableMapOf()) : SessionStore {
        override fun all(): Map<String, String> = records.toMap()
        override fun put(key: String, value: String) { records[key] = value }
        override fun remove(key: String) { records.remove(key) }
    }

    @Test
    fun `stale sessions are abandoned at start, waiting ones and this process's kept`() {
        val day = 24L * 60 * 60 * 1000
        val now = 10 * day
        val records = MapStore(
            mutableMapOf(
                SessionRegistry.KEY_PREFIX + 1 to "old",
                SessionRegistry.KEY_PREFIX + 6 to "now",
                SessionRegistry.WAITING_PREFIX + 4 to "${now - day}|com.yaz.alpha",
                SessionRegistry.WAITING_PREFIX + 5 to "${now - 4 * day}|com.yaz.beta",
                SessionRegistry.KEY_PREFIX + 9 to "old"
            )
        )
        val registry = SessionRegistry(records, token = "now")
        val abandoned = mutableListOf<Int>()
        registry.init(
            getMySessions = {
                listOf(
                    SessionRegistry.SessionInfo(1, isCommitted = false, isMultiPackage = false), // left by a killed process
                    SessionRegistry.SessionInfo(2, isCommitted = true, isMultiPackage = true), // multi-package
                    SessionRegistry.SessionInfo(3, isCommitted = true, isMultiPackage = false), // committed, unknown: maybe stuck
                    SessionRegistry.SessionInfo(4, isCommitted = true, isMultiPackage = false), // gentle, within its 3 days
                    SessionRegistry.SessionInfo(5, isCommitted = true, isMultiPackage = false), // gentle, past its 3 days
                    SessionRegistry.SessionInfo(6, isCommitted = false, isMultiPackage = false) // this process's own
                )
            },
            abandonSession = { abandoned.add(it) },
            now = now,
            maxAgeMillis = 3 * day
        )
        assertEquals(listOf(1, 2, 3, 5), abandoned)
        assertEquals("com.yaz.alpha", registry.waitingPkgName(4))
        assertNull(registry.waitingPkgName(5))
        assertTrue(records.records.containsKey(SessionRegistry.KEY_PREFIX + 6))
        // Session 9 is gone from the installer: its record is dropped.
        assertFalse(records.records.containsKey(SessionRegistry.KEY_PREFIX + 9))
    }

    @Test
    fun `a session that cannot be abandoned keeps its record, and an installer that cannot answer changes nothing`() {
        val records = MapStore(mutableMapOf(SessionRegistry.KEY_PREFIX + 1 to "old"))
        val registry = SessionRegistry(records, token = "now")
        registry.init({ listOf(SessionRegistry.SessionInfo(1, false, false)) }, { false }, now = 0, maxAgeMillis = 1)
        assertTrue(records.records.containsKey(SessionRegistry.KEY_PREFIX + 1))
        registry.init({ throw IllegalStateException("no installer") }, { true }, now = 0, maxAgeMillis = 1)
        assertTrue(records.records.containsKey(SessionRegistry.KEY_PREFIX + 1))
    }

    @Test
    fun `a session created through the registry is recorded, a waiting one moves to the waiting records`() {
        val records = MapStore()
        val registry = SessionRegistry(records, token = "now")
        val id = registry.createSession { 12 }
        assertEquals(12, id)
        assertEquals("now", records.records[SessionRegistry.KEY_PREFIX + 12])
        registry.waiting(12, "com.yaz.alpha", 100)
        assertFalse(records.records.containsKey(SessionRegistry.KEY_PREFIX + 12))
        assertEquals("com.yaz.alpha", registry.waitingPkgName(12))
        registry.forget(12)
        assertTrue(records.records.isEmpty())
    }
}
