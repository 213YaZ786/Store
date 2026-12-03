package com.yaz.store.feature.home

// Temporary Home state. The catalog is loaded when the app opens and nothing is scheduled. Pattern: Android's AndroidViewModel and a
// StateFlow collected by the screen (https://developer.android.com/topic/libraries/architecture/viewmodel and
// https://developer.android.com/kotlin/flow/stateflow-and-sharedflow), as Files' ArchiveViewModel launches work in viewModelScope
// on Dispatchers.IO (YAZ/Files at HEAD, feature/archive/ArchiveViewModel.kt).
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.ReleaseDetails
import com.yaz.store.data.catalog.Catalog
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.catalog.Installed
import com.yaz.store.data.catalog.Openings
import com.yaz.store.data.catalog.PackageChanges
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.InstallQueue
import com.yaz.store.data.install.JobStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeState(
    val loading: Boolean = false,
    /** False until a first load has ended. */
    val loaded: Boolean = false,
    val apps: List<AppStatus> = emptyList(),
    val error: CatalogError? = null,
    /** The repos come from the list kept at the last opening (GitHub's limit reached, or offline). */
    val listCached: Boolean = false,
    /** The date and sizes of a release by [detailsKey] (repo and tag), read once per tag. */
    val details: Map<String, ReleaseDetails> = emptyMap(),
    /** The install queue: what each entry that was queued is doing now. */
    val jobs: List<InstallJob> = emptyList()
)

// The actions below hand the person's taps to the queue and the queue's list comes back in the state: Android's ViewModel guide
// (https://developer.android.com/topic/libraries/architecture/viewmodel) and Files' ArchiveViewModel (YAZ/Files at HEAD,
// feature/archive/ArchiveViewModel.kt), which hands its work to a runner and collects its StateFlow.
class HomeViewModel(
    private val app: Application,
    private val catalog: Catalog,
    private val queue: InstallQueue,
    private val openings: Openings,
    private val changes: PackageChanges,
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/feature/home/HomeViewModel.kt#refreshInstalled
    // Its Installed.statuses(app, entries) read, the default, always, in the app. Optional so the store listing's JVM test
    // (ListingScreenshotTest) can give the installed apps the certificate digests Robolectric's package manager cannot hold.
    private val statusesOf: (List<StoreEntry>) -> List<AppStatus> = { entries -> Installed.statuses(app, entries) }
) : AndroidViewModel(app) {

    private val mutable = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = mutable.asStateFlow()
    private var job: Job? = null

    // The cards that popped in already, kept with the ViewModel so coming back from another screen does not pop them again
    // (ViewModel outlives the composition, https://developer.android.com/topic/libraries/architecture/viewmodel).
    val popped: MutableSet<String> = mutableSetOf()

    init {
        // The queue's entries ride along in the state; when one ends well the phone is read again, so its row shows the new version.
        viewModelScope.launch {
            var done = emptySet<Long>()
            queue.jobs.collect { jobs ->
                mutable.update { it.copy(jobs = jobs) }
                val now = jobs.filter { it.step == JobStep.DONE }.map { it.serial }.toSet()
                if (now.any { it !in done }) refreshInstalled()
                done = now
            }
        }
        // The list follows installs and removals made elsewhere (PackageChanges, GrapheneOS' PackageStates.init receiver): the phone's side is read
        // again, never GitHub. An update gives several broadcasts in a row (removed, added, replaced): the last one, a moment later, is the read.
        viewModelScope.launch {
            changes.changed.collectLatest {
                delay(300)
                refreshInstalled()
            }
        }
    }

    /** Installs or updates [status]'s app through the queue; false when it is queued already. */
    fun install(status: AppStatus): Boolean = queue.enqueue(status.entry, status.handOver)

    /** "Update all": every app whose state is UPDATE. */
    fun updateAll(): Int = queue.enqueueUpdates(mutable.value.apps)

    fun cancel(packageName: String) = queue.cancel(packageName)

    fun cancelAll() = queue.cancelAll()

    // The phone's side again, without GitHub: the installed versions and who holds each app.
    private fun refreshInstalled() {
        viewModelScope.launch {
            val entries = mutable.value.apps.map { it.entry }
            val statuses = withContext(Dispatchers.IO) { statusesOf(entries) }
            mutable.update { it.copy(apps = statuses) }
        }
    }

    /**
     * Reads the account and the phone again; ignored while a load is running. [force]: a pull or Retry; the opening (ON_START) does not force, so a
     * load that ended well less than 5 s ago is not repeated (Catalog.requestRepoUpdate). A network failure is tried again, 5 times in all
     * (Catalog.requestRepoUpdateRetrying); the cached list shows at the first try's end, the later tries replace it when they read better.
     */
    fun load(force: Boolean = true) {
        if (job?.isActive == true) return
        mutable.update { it.copy(loading = true) }
        // Source: Openings (this app's data/catalog/Openings.kt): each opening (ON_START) and each pull is a new generation, so the repos' icons,
        // layers and words are asked again with the ETag (GitHub's conditional request) and the rows load their pictures again.
        openings.begin()
        job = viewModelScope.launch {
            var shown = emptyList<AppStatus>()
            val result = catalog.requestRepoUpdateRetrying(force) { each ->
                val statuses = withContext(Dispatchers.IO) { statusesOf(each.entries) }
                shown = statuses
                mutable.update { it.copy(loading = false, loaded = true, apps = statuses, error = each.error, listCached = each.listCached) }
            }
            // Throttled: the list on screen stands.
            if (result == null) {
                mutable.update { it.copy(loading = false, loaded = true) }
                return@launch
            }
            // The sizes come from GitHub's API only (app.json has none), so only for an app with an update (Store's own included); a tag read once is kept for good.
            val sizes = withContext(Dispatchers.IO) {
                shown.filter { it.state == AppState.UPDATE }.map { it.entry }
                    .mapNotNull { e -> catalog.details(e)?.let { e.detailsKey to it } }.toMap()
            }
            mutable.update { it.copy(details = it.details + sizes) }
        }
    }

    // The app page asks for the date and sizes of one release, whatever its state: Catalog.details keeps a tag for good,
    // so opening the page again costs nothing. Pattern: Files' ArchiveViewModel, which launches such work in viewModelScope on Dispatchers.IO
    // (YAZ/Files at HEAD, feature/archive/ArchiveViewModel.kt; https://developer.android.com/topic/libraries/architecture/viewmodel).
    fun ensureDetails(entry: StoreEntry) {
        if (mutable.value.details[entry.detailsKey] != null) return
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { catalog.details(entry) } ?: return@launch
            mutable.update { it.copy(details = it.details + (entry.detailsKey to found)) }
        }
    }
}
