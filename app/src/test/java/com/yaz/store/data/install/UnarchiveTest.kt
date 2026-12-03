package com.yaz.store.data.install

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.AppInfoIntent
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.catalog.CatalogResult
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.trust.OurKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// Android 15's unarchive as F-Droid's UnarchiveWorker and Accrescent's UnarchiveRequestBroadcastReceiver answer it
// (https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/install/UnarchiveWorker.kt#UnarchiveWorker,
// https://github.com/accrescent/accrescent/blob/main/app/src/main/java/app/accrescent/client/receivers/UnarchiveRequestBroadcastReceiver.kt#onReceive),
// and Android's "App details" as GrapheneOS' MainActivity takes it
// (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/MainActivity.kt#MainActivity).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class UnarchiveTest {

    private val ours = OurKeys.DIGESTS.first()
    private val foreign = "0".repeat(64)

    private fun entry(pkg: String) = StoreEntry(
        repo = pkg.substringAfterLast('.'), tag = "v1", packageName = pkg, label = "Alpha", description = "",
        versionCode = 20, versionName = "2.0", minSdk = 31, apkName = "$pkg.apk", iconUrl = null
    )

    private class Run(val result: UnarchivalState, val reported: List<UnarchivalState>, val queued: List<Pair<String, Int>>)

    private fun run(
        signers: Set<String>? = setOf(ours),
        catalog: CatalogResult = CatalogResult(listOf(entry("com.yaz.alpha")), null),
        canInstall: Boolean = true
    ): Run {
        val reported = mutableListOf<UnarchivalState>()
        val queued = mutableListOf<Pair<String, Int>>()
        val worker = UnarchiveWorker(
            signers = { signers },
            db = { catalog },
            canRequestPackageInstalls = { canInstall },
            appInstallManager = { version, id ->
                // The Ok is reported before the install is queued (Accrescent's order).
                assertEquals(listOf(UnarchivalState.OK), reported)
                queued += version.packageName to id
                true
            }
        )
        val result = runBlocking { worker.doWork("com.yaz.alpha", 42) { reported += it } }
        return Run(result, reported, queued)
    }

    @Test
    fun `an archived app of ours is reported ok and queued with its unarchive id`() {
        val run = run()
        assertEquals(UnarchivalState.OK, run.result)
        assertEquals(listOf(UnarchivalState.OK), run.reported)
        assertEquals(listOf("com.yaz.alpha" to 42), run.queued)
    }

    @Test
    fun `a foreign package is not available and nothing is queued`() {
        val foreignSigned = run(signers = setOf(foreign))
        assertEquals(listOf(UnarchivalState.GENERIC_ERROR), foreignSigned.reported)
        assertTrue(foreignSigned.queued.isEmpty())
        val unknown = run(signers = null)
        assertEquals(listOf(UnarchivalState.GENERIC_ERROR), unknown.reported)
        val notListed = run(catalog = CatalogResult(listOf(entry("com.yaz.beta")), null))
        assertEquals(listOf(UnarchivalState.GENERIC_ERROR), notListed.reported)
        assertTrue(notListed.queued.isEmpty())
    }

    @Test
    fun `the failures are told in the platform's words`() {
        assertEquals(listOf(UnarchivalState.NO_CONNECTIVITY), run(catalog = CatalogResult(emptyList(), CatalogError.Offline)).reported)
        val blocked = run(canInstall = false)
        assertEquals(listOf(UnarchivalState.USER_ACTION_REQUIRED), blocked.reported)
        assertTrue(blocked.queued.isEmpty())
    }

    @Test
    fun `each answer maps to the platform's state without a crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (state in UnarchivalState.entries) UnarchiveReport.reportUnarchivalState(context, 42, state)
    }

    @Test
    fun `a request without its package or its id does nothing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receiver = UnarchiveRequestBroadcastReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_UNARCHIVE_PACKAGE).putExtra(PackageInstaller.EXTRA_UNARCHIVE_ID, 3))
        receiver.onReceive(context, Intent(Intent.ACTION_UNARCHIVE_PACKAGE).putExtra(PackageInstaller.EXTRA_UNARCHIVE_PACKAGE_NAME, "com.yaz.alpha"))
        receiver.onReceive(context, Intent("android.intent.action.VIEW"))
        // Nothing started: no service, no async work held.
        assertNull(shadowOf(context as android.app.Application).nextStartedService)
    }

    private fun status(pkg: String) = AppStatus(entry(pkg), AppState.UP_TO_DATE, null)

    @Test
    fun `App details opens one of ours, never a foreign package, and needs its extra`() {
        val apps = listOf(status("com.yaz.alpha"))
        val ofOurs = Intent(Intent.ACTION_SHOW_APP_INFO).putExtra(Intent.EXTRA_PACKAGE_NAME, "com.yaz.alpha")
        assertEquals("com.yaz.alpha", AppInfoIntent.pkgOf(ofOurs)?.let { AppInfoIntent.pkgState(it, apps) })
        val foreignApp = Intent(Intent.ACTION_SHOW_APP_INFO).putExtra(Intent.EXTRA_PACKAGE_NAME, "com.example.other")
        assertNull(AppInfoIntent.pkgOf(foreignApp)?.let { AppInfoIntent.pkgState(it, apps) })
        assertNull(AppInfoIntent.pkgOf(Intent(Intent.ACTION_SHOW_APP_INFO)))
        assertNull(AppInfoIntent.pkgOf(Intent(Intent.ACTION_SHOW_APP_INFO).putExtra(Intent.EXTRA_PACKAGE_NAME, " ")))
        // Any other action is not App details, even with the extra.
        assertNull(AppInfoIntent.pkgOf(Intent(Intent.ACTION_VIEW).putExtra(Intent.EXTRA_PACKAGE_NAME, "com.yaz.alpha")))
    }
}
