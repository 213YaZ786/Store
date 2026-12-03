package com.yaz.store.core.install

import android.content.Context
import android.content.pm.PackageInstaller
import java.util.UUID

// Ported from App Manager's PackageInstallerSessionRegistry (GPL-3.0-or-later): the ids of the sessions the app
// opens are kept with a token of the running process, and at the next start every one of them still alive in
// PackageInstaller.getMySessions() is abandoned, so a crash does not leave staged files behind:
// https://github.com/MuntashirAkon/AppManager/blob/master/app/src/main/java/io/github/muntashirakon/AppManager/apk/installer/PackageInstallerSessionRegistry.java
// and its test, PackageInstallerSessionRegistryTest. Changes: the preferences behind an interface so the rule runs
// on the JVM, and only sessions of this registry are touched, never the app's update session (core/update).

/** Where the registry keeps its records. */
interface SessionStore {
    fun all(): Map<String, String>
    fun put(key: String, value: String)
    fun remove(key: String)
}

/** SharedPreferences, committed at once as App Manager does. */
class PrefsSessionStore(context: Context) : SessionStore {
    private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    override fun all(): Map<String, String> = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).commit()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).commit()
    }

    private companion object {
        const val NAME = "package_installer_sessions"
    }
}

class SessionRegistry(private val store: SessionStore, private val token: String = UUID.randomUUID().toString()) {

    /** A session was opened by this process. */
    @Synchronized
    fun record(sessionId: Int) {
        if (sessionId < 0) return
        store.put(KEY_PREFIX + sessionId, token)
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallerSessions.kt#createSession
    // GrapheneOS creates the session and adds it to its map before the session can end; here it is recorded under the lock the
    // start-up sweep takes, so the sweep never sees a session of this process unrecorded.
    @Synchronized
    fun createSession(createSessionInner: () -> Int): Int {
        val sessionId = createSessionInner()
        record(sessionId)
        return sessionId
    }

    // https://github.com/MuntashirAkon/AppManager/blob/master/app/src/main/java/io/github/muntashirakon/AppManager/apk/installer/PackageInstallerSessionRegistry.java#forget
    /** A session ended, whatever the way; a waiting one too. */
    @Synchronized
    fun forget(sessionId: Int) {
        if (sessionId < 0) return
        store.remove(KEY_PREFIX + sessionId)
        store.remove(WAITING_PREFIX + sessionId)
    }

    /**
     * A session committed with Android's install constraints: it outlives this process, kept by the sweep until its timeout,
     * with the package it installs ([pkgName]), read when Android answers. [now]: ms since the epoch.
     */
    @Synchronized
    fun waiting(sessionId: Int, pkgName: String, now: Long) {
        if (sessionId < 0) return
        store.remove(KEY_PREFIX + sessionId)
        store.put(WAITING_PREFIX + sessionId, "$now|$pkgName")
    }

    /** The package of a waiting session, or null when [sessionId] is not one. */
    @Synchronized
    fun waitingPkgName(sessionId: Int): String? = store.all()[WAITING_PREFIX + sessionId]?.substringAfter('|')

    /**
     * Abandons the sessions an earlier process opened and left, among [liveIds] (what the installer still holds).
     * A record whose session is gone is dropped; one that cannot be abandoned stays for the next start.
     */
    @Synchronized
    fun abandonOrphans(liveIds: () -> Set<Int>, abandon: (Int) -> Unit) {
        val records = store.all()
        if (records.isEmpty()) return
        val live = try {
            liveIds()
        } catch (e: Exception) {
            return
        }
        for ((key, owner) in records) {
            if (!key.startsWith(KEY_PREFIX) || owner == token) continue
            val id = key.removePrefix(KEY_PREFIX).toIntOrNull()
            if (id == null || id !in live) {
                store.remove(key)
                continue
            }
            try {
                abandon(id)
                store.remove(key)
            } catch (e: Exception) {
                // Still tracked, tried again at the next start.
            }
        }
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallerSessions.kt#InstallerSessions
    // https://github.com/MuntashirAkon/AppManager/blob/master/app/src/main/java/io/github/muntashirakon/AppManager/apk/installer/PackageInstallerSessionRegistry.java#cleanupOrphanedSessions
    // GrapheneOS' InstallerSessions.init at the app's start: every session of getMySessions() not committed, or multi-package, is
    // abandoned, and a committed one too, as GrapheneOS does since Android 14 (its "if (true)": committed sessions sometimes get stuck
    // and the OS keeps them 3 days). Changes: a session of this process (recorded with its token) is left alone, and so is one recorded
    // as waiting for Android's install constraints (Installer's gentle commit) until its timeout has passed; then App Manager's
    // cleanupOrphanedSessions drops every record whose session is gone.
    // not ported: sessionCallback, onCreated, onBadgingChanged, onActiveChanged, onProgressChanged, onFinished (the installer follows its own session through InstallEvents)
    // not ported: getSessionPackageName, isSessionWaitingForUserAction, addPreviousSession (GrapheneOS picks no session up any more: its "if (true)" abandons them first)
    // not ported: addSession, addMultiInstallSession, maybeRemoveMultiInstallSesssion, maybeRemoveSession, createMultiPackageSession (one session per install, no map of them)
    // not ported: createSession, createSessionInner (createSession above), getSessionIds (getMySessions here), cleanupOrphanedSessions (abandonOrphans above is its port)

    /** A session as getMySessions() gives it: what init reads. */
    data class SessionInfo(val sessionId: Int, val isCommitted: Boolean, val isMultiPackage: Boolean)

    /**
     * Abandons what an earlier process left among [getMySessions]: see above. [now] and [maxAgeMillis] bound a waiting session's life.
     * A session that cannot be abandoned keeps its record for the next start.
     */
    @Synchronized
    fun init(getMySessions: () -> List<SessionInfo>, abandonSession: (Int) -> Boolean, now: Long, maxAgeMillis: Long) {
        val mySessions = try {
            getMySessions()
        } catch (e: Exception) {
            return
        }
        val records = store.all()
        for (sessionInfo in mySessions) {
            val sessionId = sessionInfo.sessionId
            if (records[KEY_PREFIX + sessionId] == token) continue
            if (!sessionInfo.isCommitted || sessionInfo.isMultiPackage) {
                if (abandonSession(sessionId)) forget(sessionId)
                continue
            }
            val waitingSince = records[WAITING_PREFIX + sessionId]?.substringBefore('|')?.toLongOrNull()
            if (waitingSince != null && now - waitingSince < maxAgeMillis) continue
            if (abandonSession(sessionId)) forget(sessionId)
        }
        val liveSessionIds = mySessions.map { it.sessionId }.toSet()
        for ((key, value) in records) {
            if (!key.startsWith(KEY_PREFIX) && !key.startsWith(WAITING_PREFIX)) continue
            if (value == token) continue
            val sessionId = key.substringAfter('_').toIntOrNull()
            if (sessionId == null || sessionId !in liveSessionIds) store.remove(key)
        }
    }

    /** The start-up sweep against the real installer (GrapheneOS' pkgInstaller.getMySessions()). */
    fun abandonOrphans(pkgInstaller: PackageInstaller) {
        init(
            getMySessions = { pkgInstaller.mySessions.map { SessionInfo(it.sessionId, it.isCommitted, it.isMultiPackage) } },
            abandonSession = { sessionId -> abandonSession(pkgInstaller, sessionId) },
            now = System.currentTimeMillis(),
            maxAgeMillis = Installer.GENTLE_UPDATE_CONSTRAINT_TIMEOUT_MILLIS
        )
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallerSessions.kt#abandonSession
    private fun abandonSession(pkgInstaller: PackageInstaller, sessionId: Int): Boolean {
        // sessionIds are not reused until OS reboots, no need to synchronize
        try {
            pkgInstaller.abandonSession(sessionId)
            return true
        } catch (e: Exception) {
            // abandonSession() docs say that it throws only SecurityException, but source code shows that IllegalStateException might be
            // thrown in some cases too
            when (e) {
                is IllegalStateException, is SecurityException -> return false
                else -> throw e
            }
        }
    }

    companion object {
        const val KEY_PREFIX = "session_"
        const val WAITING_PREFIX = "waiting_"
    }
}
