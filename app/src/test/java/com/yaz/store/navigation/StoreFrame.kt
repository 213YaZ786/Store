package com.yaz.store.navigation

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.yaz.store.data.catalog.Catalog
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.net.NetError
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.net.ReleaseSource
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.data.settings.ThemeMode
import com.yaz.store.di.appModule
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.glassGround
import com.yaz.store.ui.glass.rememberGlassLook
import com.yaz.store.ui.theme.AppTheme
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/**
 * The real StoreApp in MainActivity's frame for the navigation tests (StoreBackTest, KeptPlaceTest): Koin with the app's own module, its
 * Catalog on a fixed list of apps that are not installed, the guide already closed. GitHub is never reached: the catalogue's source
 * answers an empty repo list and nothing else, and every other request of the app (the page's What's new) meets a proxy that refuses,
 * which ReleaseNet reads as offline.
 */
object StoreFrame {

    /** [count] apps of ours not installed, enough rows for Home's list to scroll on a phone. */
    fun entries(count: Int): List<StoreEntry> = (1..count).map { i ->
        val n = i.toString().padStart(2, '0')
        StoreEntry(
            repo = "App$n", tag = "v1.0.$i", packageName = "com.yaz.app$n", label = "App $n", description = "The app number $n",
            versionCode = i.toLong(), versionName = "1.0.$i", minSdk = 31, apkName = "App$n.apk", iconUrl = null
        )
    }

    // The app's module (AppModule.kt#appModule) with its Catalog on [entries] as the debug seed gives them, the live list empty.
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/di/AppModule.kt#appModule
    // not ported: the catalogue's details folder, overlay, sparse probe and repo words (each reads GitHub)
    fun start(app: Application, entries: List<StoreEntry>) {
        ProxySelector.setDefault(Refusing)
        startKoin {
            allowOverride(true)
            androidContext(app)
            modules(appModule, module { single { Catalog(OnlyEmptyList, seeded = { entries }) } })
        }
        GlobalContext.get().get<SettingsStore>().update { it.copy(setupDone = true) }
    }

    fun stop() {
        stopKoin()
        ProxySelector.setDefault(kept)
    }

    private val kept: ProxySelector? = ProxySelector.getDefault()

    /** The repo list empty; any other address refused, so a test never waits on a retry. */
    private object OnlyEmptyList : ReleaseSource {
        override fun getJson(url: String): String =
            if (url == ReleaseNet.repoListUrl()) "[]" else throw NetError(NetError.Kind.REFUSED, message = "refused")
        override fun cached(url: String): String? = null
        override fun latestTag(repo: String): String = throw NetError(NetError.Kind.REFUSED, message = "refused")
        override fun exists(url: String): Boolean = false
    }

    /** Every connection through a closed local port: refused at once, never out of the machine. */
    private object Refusing : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(Proxy(Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 9)))
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    // MainActivity's frame, AppSurface: the theme from the settings, the quiet glass look, the page's ground, then StoreApp.
    // dynamicColor off so the test does not depend on the machine's palette.
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/ui/theme/AppSurface.kt#AppSurface
    // not ported: enableEdgeToEdge and its bar styles (Robolectric draws no system bar)
    @Composable
    fun AppSurface(content: @Composable () -> Unit) {
        val store: SettingsStore = GlobalContext.get().get()
        val settings by store.settings.collectAsState()
        val dark = when (settings.themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        AppTheme(darkTheme = dark, dynamicColor = false, pureBlack = settings.pureBlack, textScale = settings.textScale) {
            val look = rememberGlassLook(MaterialTheme.colorScheme, settings.glass, quiet = true)
            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                    content()
                }
            }
        }
    }
}
