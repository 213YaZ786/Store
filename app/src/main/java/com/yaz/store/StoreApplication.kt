package com.yaz.store

// Ported from Files (YAZ/Files at HEAD, FilesApplication.kt), itself from Calculator (https://github.com/213YaZ786/Calculator, CalculatorApplication.kt).
// The start-up cleanup is App Manager's (GPL-3.0-or-later): PackageInstallerSessionRegistry.cleanupOrphanedSessions
// at the opening of a session, here at the start of the app, and the copies of an attempt deleted
// (https://github.com/MuntashirAkon/AppManager/blob/master/app/src/main/java/io/github/muntashirakon/AppManager/apk/installer/PackageInstallerSessionRegistry.java).
// Left out of Files' version: the Safe folder and the saved files' origins.
import android.app.Application
import com.yaz.store.core.apk.ApkBundle
import com.yaz.store.core.install.InstallEvents
import com.yaz.store.core.install.SessionRegistry
import com.yaz.store.data.install.ConfirmNotices
import com.yaz.store.data.install.UpdatedNotices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.yaz.store.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class StoreApplication : Application() {
    // Files' FilesApplication.onCreate.
    override fun onCreate() {
        super.onCreate()
        // Nothing of the app starts in an isolated process.
        if (android.os.Process.isIsolated()) return
        val koin = startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.DEBUG else Level.NONE)
            androidContext(this@StoreApplication)
            modules(appModule)
        }.koin
        // Android 16's Advanced Protection, the reason installs are blocked: once, in the main process, as ReFra's GalleryApp.onCreate.
        com.yaz.store.data.install.AdvancedProtection.init(this)
        // What a crash or a killed process left of an install: the copies and the sessions. Once, off the main thread.
        // The background check matches the setting at each start (it is not persisted across a restart of the phone, see data/update).
        com.yaz.store.data.update.UpdateJobs.sync(this, koin.get<com.yaz.store.data.settings.SettingsStore>().current)
        // The list follows installs and removals made elsewhere while the process lives (GrapheneOS' PackageStates.init receiver).
        koin.get<com.yaz.store.data.catalog.PackageChanges>().init()
        // Whether an activity is resumed, for the notification of a confirmation or a failure while Store is not in front (data/install/InstallNotices.kt).
        com.yaz.store.data.install.ConfirmNotices.register(this)
        val registry = koin.get<SessionRegistry>()
        // The answers of sessions committed with Android's constraints, for the life of the process (data/install/InstallNotices.kt).
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            InstallEvents.events.collect { UpdatedNotices.onReceive(this@StoreApplication, it, registry) }
        }
        // Store's own update, told at its next start: the versionCode of the last start, kept in a small preferences file.
        val prefs = getSharedPreferences("updated_notices", MODE_PRIVATE)
        val previous = prefs.getLong("version_code", -1)
        val versionCode = BuildConfig.VERSION_CODE.toLong()
        if (previous != versionCode) prefs.edit().putLong("version_code", versionCode).apply()
        if (previous in 0L until versionCode) android.os.Handler(mainLooper).postDelayed({
            if (ConfirmNotices.mostRecentResumedActivity() == null) UpdatedNotices.showUpdated(this, packageName, getString(R.string.app_name))
        }, 300L)
        Thread {
            ApkBundle.sweep(cacheDir)
            // A download a killed process left half way (the queue deletes its own after each try).
            java.io.File(cacheDir, com.yaz.store.di.DOWNLOADS).deleteRecursively()
            registry.abandonOrphans(packageManager.packageInstaller)
        }.start()
    }
}
