package com.yaz.store.data.install

import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import com.yaz.store.core.install.InstallOrigin
import com.yaz.store.core.install.InstallRequest
import com.yaz.store.core.install.SessionExtras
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
