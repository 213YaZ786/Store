package com.yaz.store.feature.home

// What Home shows, decided apart from drawing so a test reads it. The two lists (an app installed or not, GrapheneOS' App Store shows
// every app once with one state button, https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/ui/MainScreen.kt),
// each list alphabetical with no family headings (GrapheneOS' App Store lists every app in one list; Kotlin's sortedWith,
// https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/sorted-with.html) and the state button of a card. Android's names of
// the API levels are Build.VERSION_CODES' (https://developer.android.com/reference/android/os/Build.VERSION_CODES).
import android.content.Context
import androidx.annotation.StringRes
import com.yaz.store.R
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.ReleaseDetails
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.install.InstallJob

/**
 * The key of a release's date and sizes: its repo and its tag, so a new release never shows the old one's size
 * (a Kotlin extension property, https://kotlinlang.org/docs/extensions.html#extension-properties).
 */
val StoreEntry.detailsKey: String get() = "$repo/$tag"

object HomeModel {

    /**
     * The apps found on this phone without an update, and the ones that are not installed. A foreign copy is installed, left alone.
     * An app with an update is a row of the Updates zone only ([updates]): F-Droid's My apps keeps its updatable apps and its
     * installed apps in separate lists, each app listed once.
     * https://gitlab.com/fdroid/fdroidclient/-/blob/master/app/src/main/kotlin/org/fdroid/ui/apps/MyAppsList.kt#MyAppsList
     */
    fun installed(apps: List<AppStatus>): List<AppStatus> = apps.filter { it.installed != null && it.state != AppState.UPDATE }

    fun available(apps: List<AppStatus>): List<AppStatus> = apps.filter { it.installed == null }

    // One alphabetical list, by label then package: GrapheneOS' App Store sorts its single list by name
    // (https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/ui/MainScreen.kt), with Kotlin's sortedWith
    // (https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/sorted-with.html).
    fun sorted(apps: List<AppStatus>): List<AppStatus> =
        apps.sortedWith(compareBy({ it.entry.label.lowercase() }, { it.entry.packageName }))

    /** The updates the Updates zone lists, in the lists' order. */
    fun updates(apps: List<AppStatus>): List<AppStatus> = sorted(apps).filter { it.state == AppState.UPDATE }

    /** Every installed app is current and Store holds it: the state the easter egg waits in. */
    fun allCurrent(apps: List<AppStatus>): Boolean =
        apps.any { it.state == AppState.UP_TO_DATE } && apps.none { it.state == AppState.UPDATE || it.state == AppState.HAND_OVER }

    /** The sum of the downloads of [updates], or null when one size is not known yet. */
    fun totalSize(updates: List<AppStatus>, details: Map<String, ReleaseDetails>): Long? {
        if (updates.isEmpty()) return null
        var sum = 0L
        for (u in updates) sum += sizeOf(u, details) ?: return null
        return sum
    }

    /** The size of the APK this phone downloads, from the release's file list. */
    fun sizeOf(status: AppStatus, details: Map<String, ReleaseDetails>): Long? =
        status.entry.apkName?.let { details[status.entry.detailsKey]?.sizes?.get(it) }

    // The states of an app of ours installed here that a switched-off app overrides: current, update waiting, to hand over.
    private val DISABLED_STATES = setOf(AppState.UP_TO_DATE, AppState.UPDATE, AppState.HAND_OVER)

    /** What a card's one button does, or why it cannot. */
    sealed interface Action {
        data object Open : Action
        data object Update : Action
        data object Install : Action
        data object HandOver : Action
        /** The app is turned off in Android's settings: neither Update nor Open, only its App info page (GrapheneOS' DetailsScreen.setupButtons, DISABLED). */
        data object Enable : Action
        data class Disabled(@StringRes val reason: Int, val sdk: Int = 0) : Action
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/DetailsScreen.kt#setupButtons
    // PackageState.Status.DISABLED comes before OUT_OF_DATE and UP_TO_DATE there: a disabled app of ours offers Enable and nothing else.
    fun action(status: AppStatus): Action = if (status.installed?.enabled == false && status.state in DISABLED_STATES) Action.Enable else when (status.state) {
        AppState.UP_TO_DATE -> Action.Open
        AppState.UPDATE -> Action.Update
        AppState.NOT_INSTALLED -> Action.Install
        AppState.HAND_OVER -> Action.HandOver
        AppState.FOREIGN -> Action.Disabled(R.string.reason_foreign)
        AppState.TOO_NEW -> Action.Disabled(R.string.reason_too_new, status.entry.minSdk)
        AppState.NO_APK -> Action.Disabled(R.string.reason_no_apk)
    }

    /** The Android version a release needs, as people name it: 31 is 12, 36 is 16; an unknown level is strings.xml's "API n". */
    fun androidName(context: Context, sdk: Int): String = when (sdk) {
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        37 -> "17"
        else -> context.getString(R.string.android_api, sdk)
    }

    /** The entry of the queue that is working on [status]'s app, if any. */
    fun jobOf(status: AppStatus, jobs: List<InstallJob>): InstallJob? = jobs.firstOrNull { it.entry.packageName == status.entry.packageName }
}
