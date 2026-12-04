/*
 * SPDX-FileCopyrightText: 2023-2026 IacobIacob01
 * SPDX-License-Identifier: Apache-2.0
 *
 * Ported from ReFra's AdvancedProtectionMonitor (Apache-2.0) into Store, which is GPL-3.0.
 */

package com.yaz.store.data.install

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// not ported: ReFra's printDebug lines (Store has no log helper of its own, and the state is not worth a log line)
// not ported: ReFra's hardening in Settings.Security (sandboxed decoding, metadata isolation: its gallery's own)
// not ported: AdvancedProtectionManager's system API (feature ids, the support dialog, setAdvancedProtectionEnabled: hidden from apps)

/**
 * Observes Android Advanced Protection Mode (AAPM), available on Android 16+ via [AdvancedProtectionManager]
 * (isAdvancedProtectionEnabled and registerAdvancedProtectionCallback, both under QUERY_ADVANCED_PROTECTION_MODE).
 *
 * When AAPM is enabled Android sets DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY, and Store says so as the reason installs are blocked.
 *
 * Initialized once from [com.yaz.store.StoreApplication.onCreate] in the main process. On devices below API 36 (or if the service is
 * unavailable) the state simply stays `false` and the app behaves as before.
 *
 * A class rather than ReFra's object, so each test holds a fresh one; the app's single one is [AdvancedProtection].
 * https://github.com/IacobIonut01/ReFra/blob/main/app/core/domain/src/androidMain/kotlin/com/dot/gallery/core/security/AdvancedProtectionMonitor.kt#AdvancedProtectionMonitor
 */
@SuppressLint("StaticFieldLeak")
class AdvancedProtectionMonitor {

    private val _enabled = MutableStateFlow(false)

    /** Emits the current AAPM state. Always `false` on devices without the API. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** Synchronous, cached AAPM state for non-flow callers. */
    val isEnabled: Boolean
        get() = _enabled.value

    @Volatile
    private var initialized = false

    // https://github.com/IacobIonut01/ReFra/blob/main/app/core/domain/src/androidMain/kotlin/com/dot/gallery/core/security/AdvancedProtectionMonitor.kt#init
    fun init(context: Context) {
        if (initialized) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
        initialized = true
        try {
            register(context.applicationContext)
        } catch (t: Throwable) {
            // Service unavailable or permission denied: fail silently, keep state false.
            _enabled.value = false
        }
    }

    // https://github.com/IacobIonut01/ReFra/blob/main/app/core/domain/src/androidMain/kotlin/com/dot/gallery/core/security/AdvancedProtectionMonitor.kt#register
    // https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/core/java/android/security/advancedprotection/AdvancedProtectionManager.java#isAdvancedProtectionEnabled
    // Android calls the callback once on registration, then on each change (AdvancedProtectionManager.Callback).
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun register(context: Context) {
        val manager = context.getSystemService(AdvancedProtectionManager::class.java) ?: return
        _enabled.value = manager.isAdvancedProtectionEnabled
        manager.registerAdvancedProtectionCallback(
            context.mainExecutor,
            object : AdvancedProtectionManager.Callback {
                override fun onAdvancedProtectionChanged(enabled: Boolean) {
                    _enabled.value = enabled
                }
            }
        )
    }
}

/** Store's one monitor, started by StoreApplication in the main process. */
val AdvancedProtection = AdvancedProtectionMonitor()
