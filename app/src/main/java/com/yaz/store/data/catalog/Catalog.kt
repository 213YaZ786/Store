package com.yaz.store.data.catalog

// The list of our apps, read from the 213YaZ786 account at each opening (nothing written in the app). Sources:
// - GitHub's REST endpoints and fields used: list repositories for a user and get a release by tag name
//   (https://docs.github.com/en/rest/repos/repos#list-repositories-for-a-user, https://docs.github.com/en/rest/releases/releases#get-a-release-by-tag-name).
//   Without a token the API gives 60 requests an hour and a 304 still counts, so it serves only the repo list and the date and sizes of a tag;
//   each release is read through "link to the latest release asset"
//   (https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases), see data/net/ReleaseNet.
// - komi-store's GitHub client reads a repo's release and its assets (https://github.com/komi-store/komi-store,
//   core/data/src/commonMain/kotlin/zed/rainxch/core/data/network/*ApiClient.kt); the APK is chosen by architecture as its
//   AssetArchitectureMatcher does (AbiChoice).
// - app.json is read with kotlinx.serialization's Json, ignoring unknown keys
//   (https://github.com/Kotlin/kotlinx.serialization/blob/master/docs/json.md#ignoring-unknown-keys); its fields are the ones the shared CI
//   wrote until 2026-11-01 (Modules shared/base/root/.github/workflows/build.yml.tpl, "Write app.json and the icon"); a release since then
//   carries only the APK and its sums (SHA256SUMS.txt, and SHA512SUMS.txt since 2026-12-04), and the words and the icon are read from the repo (RepoDescriptions, IconStore).
// - A package name by Android's own rule: AOSP FrameworkParsingPackageUtils.validateName
//   (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/parsing/FrameworkParsingPackageUtils.java).
// - The description by the phone's languages, fastlane's locale folders (en-US, fr-FR) as GrapheneOS' App Store chooses a language
//   from the phone's locale list (https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/core/Repo.kt) and
//   Android's LocaleList (https://developer.android.com/reference/android/os/LocaleList).
// - At most four releases at a time: kotlinx.coroutines' Semaphore
//   (https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.sync/-semaphore/).
import android.content.pm.Checksum
import android.content.res.Resources
import android.os.Build
import com.yaz.store.core.apk.ApkInfoCodec
import com.yaz.store.core.common.writeTextAtomically
import com.yaz.store.data.net.NetError
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.net.ReleaseSource
import com.yaz.store.data.net.RetryPolicy
import com.yaz.store.data.net.binaryExponentialBackoff
import com.yaz.store.data.net.retry
import com.yaz.store.data.net.stopAtAttempts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.Instant
import java.time.format.DateTimeParseException

// https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/pm/Checksum.java#Checksum
// The digests a release's sums file may carry, the strongest first: the sums file's name (the shared CI writes SHA512SUMS.txt and
// SHA256SUMS.txt, GNU coreutils' sha512sum and sha256sum lines), MessageDigest's name, the digest's length in hex, and Android's
// Checksum type of the same digest (TYPE_WHOLE_SHA512, TYPE_WHOLE_SHA256), the one handed with the install session. The next one is
// a line on top. A release is read and checked with the first one it has (Catalog.fromApk, Fetch.checked); its name is what is kept.
// not ported: writeToStream, writeToParcel, describeContents, newArray, createFromParcel, __metadata (Android's own Checksum class:
// only its type constants are named here)
@Suppress("DEPRECATION") // The whole-file types are marked "not platform enforced": the check is Store's own, before the install.
enum class SumsDigest(val file: String, val algorithm: String, val hexLength: Int, val type: Int) {
    SHA512("SHA512SUMS.txt", "SHA-512", 128, Checksum.TYPE_WHOLE_SHA512),
    SHA256("SHA256SUMS.txt", "SHA-256", 64, Checksum.TYPE_WHOLE_SHA256)
}

/** One app of ours, as app.json of its latest release describes it. */
data class StoreEntry(
    val repo: String,
    /** The tag of the release every file of the entry comes from. */
    val tag: String,
    val packageName: String,
    val label: String,
    /** In the phone's language when the app has it, else English, else empty. */
    val description: String,
    val versionCode: Long,
    val versionName: String,
    val minSdk: Int,
    /** The APK for this phone's ABIs, or null when none of the release's APKs fits: shown, never installed. */
    val apkName: String?,
    /** icon.png of the release when it has one. */
    val iconUrl: String?,
    /**
     * The APK could not be read, so the entry is the repo by its name with Install: [packageName] is a placeholder, [versionCode] is 0 and the
     * full install path (download, sum, inspector, signers) checks the real file. Never true for an entry read from app.json.
     */
    val unread: Boolean = false,
    /** The release has no app.json: package, version and label were read from the APK by ranges (data/sparse). */
    val sparse: Boolean = false,
    /** The strongest sums file the release has, as the list read it (SHA-256 for a release read from app.json). */
    val sums: SumsDigest = SumsDigest.SHA256,
    /** The permissions the release's manifest asks, read by ranges (data/sparse); null when not known (app.json, an unread APK). */
    val permissions: List<String>? = null
) {
    val apkUrl: String? get() = apkName?.let { ReleaseNet.downloadUrl(repo, tag, it) }
    val sumsUrl: String get() = ReleaseNet.downloadUrl(repo, tag, sums.file)
    val pageUrl: String get() = "https://github.com/${ReleaseNet.OWNER}/$repo/releases/tag/$tag"
}

/** What only GitHub's API tells of a release: its date and the size of each file. Read once per tag. */
data class ReleaseDetails(
    val publishedAt: Instant?,
    val sizes: Map<String, Long>
)

/** Why the list is empty or incomplete. */
sealed interface CatalogError {
    data object Offline : CatalogError
    /** GitHub's limit is reached; [resetAt] is its X-RateLimit-Reset (seconds since 1970) when it said. */
    data class RateLimited(val resetAt: Long?) : CatalogError
    data object Refused : CatalogError
}

// A repo as GitHub's list repositories for a user gives it, name and description (https://docs.github.com/en/rest/repos/repos#list-repositories-for-a-user).
/** A repo of the account and its description on GitHub ("" when it has none). */
data class RepoInfo(val name: String, val description: String)

/** The apps found, and what went wrong on the way, if anything. [listCached]: the repos come from the last opening's list. */
data class CatalogResult(
    val entries: List<StoreEntry>,
    val error: CatalogError?,
    val listCached: Boolean = false
)

/** What app.json holds once checked. */
data class AppJson(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val label: String,
    val minSdk: Int,
    val descriptions: Map<String, String>,
    val apks: List<String>
)

@Serializable
private data class AppJsonDto(
    @SerialName("package") val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val label: String,
    val minSdk: Int,
    val description: Map<String, String> = emptyMap(),
    val apks: List<String>
)

@Serializable
private data class RepoDto(
    val name: String,
    val archived: Boolean = false,
    val fork: Boolean = false,
    val owner: OwnerDto? = null,
    /** The repo's "About" text; null when empty on GitHub. */
    val description: String? = null
)

@Serializable
private data class OwnerDto(val login: String = "")

@Serializable
private data class AssetDto(val name: String = "", val size: Long = 0)

@Serializable
private data class ReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<AssetDto> = emptyList()
)

@Serializable
private data class StoredDetails(val publishedAt: String? = null, val sizes: Map<String, Long> = emptyMap())

/** The rules a release and its app.json must pass; each one a plain function, tested alone. */
object CatalogRules {
    const val MAX_PACKAGE = 255
    const val MAX_LABEL = 60
    const val MAX_DESCRIPTION = 300
    /** The CI writes a handful of locales; a hundred is far above any app of ours. */
    const val MAX_LOCALES = 100
    const val MAX_VERSION_NAME = 100
    /** One APK, or one per ABI: five at most in practice. */
    const val MAX_APKS = 10
    private const val MAX_LOCALE_TAG = 35

    private val json = Json { ignoreUnknownKeys = true }

    // Android's package rule: segments of letters, digits and '_' that begin with a letter, at least two, joined by '.'
    // (FrameworkParsingPackageUtils.validateName with requireSeparator).
    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val LOCALE = Regex("[A-Za-z0-9_-]{1,$MAX_LOCALE_TAG}")
    // A release APK's name: GitHub's file name alphabet, 200 at most.
    private val APK = Regex("[A-Za-z0-9._-]{1,200}")
    private val SUM = Regex("[0-9a-fA-F]+")

    /** Whether [name] is a package name by Android's rule and at most 255 characters. */
    fun validPackage(name: String): Boolean = name.length <= MAX_PACKAGE && PACKAGE.matches(name)

    /** Whether [name] may be named in `apks`: the file name alphabet, ends in .apk, never in -debug.apk. */
    fun validApk(name: String): Boolean = APK.matches(name) && name.endsWith(".apk") && !name.endsWith("-debug.apk")

    /**
     * app.json checked, or null when anything fails: a missing field, a wrong type, a package that is no package, a text too
     * long, a versionCode that is not positive, no APK listed. Never guessed from what is left.
     */
    fun parseAppJson(text: String): AppJson? {
        val dto = try {
            // The numbers must be JSON numbers: kotlinx decodes a quoted "14" as a Long too
            // (JsonPrimitive.isString, https://kotlinlang.org/api/kotlinx.serialization/kotlinx-serialization-json/kotlinx.serialization.json/-json-primitive/is-string.html).
            val tree = json.parseToJsonElement(text) as? JsonObject ?: return null
            if (listOf("versionCode", "minSdk").any { (tree[it] as? JsonPrimitive)?.isString != false }) return null
            json.decodeFromString<AppJsonDto>(text)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (!validPackage(dto.packageName)) return null
        if (dto.versionCode <= 0 || dto.minSdk < 1 || dto.minSdk > 1000) return null
        if (dto.label.length > MAX_LABEL || dto.versionName.length > MAX_VERSION_NAME) return null
        if (dto.description.size > MAX_LOCALES) return null
        if (dto.description.any { (tag, text) -> !LOCALE.matches(tag) || text.length > MAX_DESCRIPTION }) return null
        if (dto.apks.size !in 1..MAX_APKS || !dto.apks.all(::validApk)) return null
        val label = ApkInfoCodec.clean(dto.label, MAX_LABEL)
        val version = ApkInfoCodec.clean(dto.versionName, MAX_VERSION_NAME)
        if (label.isEmpty() || version.isEmpty()) return null
        return AppJson(
            packageName = dto.packageName,
            versionCode = dto.versionCode,
            versionName = version,
            label = label,
            minSdk = dto.minSdk,
            descriptions = dto.description.mapValues { ApkInfoCodec.clean(it.value, MAX_DESCRIPTION) },
            apks = dto.apks.distinct()
        )
    }

    /**
     * The names of the release APKs a sums file (SHA512SUMS.txt or SHA256SUMS.txt) lists, in its order, without the debug ones: a line is the digest, whitespace, an optional
     * '*' and a name, which may start with "./" (the CI runs sha256sum on "./<file>"); only names [validApk] accepts. The line reading is
     * data/install/StoreChecks.expectedSum's, after GNU coreutils' checksum file format
     * (https://www.gnu.org/software/coreutils/manual/html_node/md5sum-invocation.html).
     */
    fun apkNames(sums: String): List<String> {
        val names = LinkedHashSet<String>()
        for (raw in sums.lineSequence()) {
            val line = raw.trim()
            val cut = line.indexOfFirst { it == ' ' || it == '\t' }
            // A digest of the length of one of the table's (SumsDigest): a SHA512SUMS.txt or a SHA256SUMS.txt line.
            if (SumsDigest.entries.none { it.hexLength == cut } || !SUM.matches(line.substring(0, cut))) continue
            val name = line.substring(cut).trim().removePrefix("*").removePrefix("./")
            if (validApk(name) && names.size < MAX_APKS) names.add(name)
        }
        return names.toList()
    }

    /**
     * The package name an entry gets when its APK cannot be read: unique per repo, never a real package (no app is called "unread"), so nothing on
     * the phone matches it.
     */
    fun placeholderPackage(repo: String): String = "unread." + repo.lowercase().replace(Regex("[^a-z0-9]"), "_")

    /**
     * The description for the phone's languages, [tags] in the phone's order (BCP 47, `fr-FR`): for each, the exact tag,
     * then the same language (`fr` or any `fr-*`); then `en-US`; else empty. Tags compare without case and with '_' as '-'.
     * The way GrapheneOS' App Store walks the phone's locale list.
     */
    fun pickDescription(descriptions: Map<String, String>, tags: List<String>): String {
        fun norm(tag: String) = tag.replace('_', '-').lowercase()
        val keys = descriptions.keys.sorted().associateBy { norm(it) }
        for (tag in tags) {
            val wanted = norm(tag)
            keys[wanted]?.let { return descriptions.getValue(it) }
            val language = wanted.substringBefore('-')
            keys[language]?.let { return descriptions.getValue(it) }
            keys.entries.firstOrNull { it.key.substringBefore('-') == language }?.let { return descriptions.getValue(it.value) }
        }
        return keys["en-us"]?.let { descriptions.getValue(it) } ?: ""
    }

    internal fun parseRepos(text: String): List<String>? = parseRepoList(text)?.map { it.name }

    /**
     * The same repos with their GitHub description (the "description" field of GitHub's list repositories for a user, plain text,
     * https://docs.github.com/en/rest/repos/repos#list-repositories-for-a-user), one line cut to [MAX_DESCRIPTION] characters with control and
     * bidirectional characters removed as app.json's is (ApkInfoCodec.clean); empty when GitHub has none. Nothing is made up.
     */
    internal fun parseRepoList(text: String): List<RepoInfo>? {
        val repos = try {
            json.decodeFromString<List<RepoDto>>(text)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return repos.filter {
            !it.archived && !it.fork && ReleaseNet.validRepo(it.name) && it.owner?.login.equals(ReleaseNet.OWNER, ignoreCase = true)
        }.map { RepoInfo(it.name, ApkInfoCodec.clean(it.description.orEmpty(), MAX_DESCRIPTION)) }
    }

    /** The date and file sizes of the release answered for [tag] (GitHub's get a release by tag name), or null when it is not that release. */
    internal fun parseDetails(text: String, tag: String): ReleaseDetails? {
        val release = try {
            json.decodeFromString<ReleaseDto>(text)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (release.tagName != tag) return null
        return ReleaseDetails(
            publishedAt = release.publishedAt?.let(::instant),
            sizes = release.assets.filter { it.size > 0 && it.name.length in 1..255 }.associate { it.name to it.size }
        )
    }

    /** [details] as the text kept on disk, and back: [parseStored] answers null for a text that is not one. */
    internal fun storeDetails(details: ReleaseDetails): String =
        json.encodeToString(StoredDetails(details.publishedAt?.toString(), details.sizes))

    internal fun parseStored(text: String): ReleaseDetails? {
        val stored = try {
            json.decodeFromString<StoredDetails>(text)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return ReleaseDetails(stored.publishedAt?.let(::instant), stored.sizes.filterValues { it > 0 })
    }

    private fun instant(text: String): Instant? = try { Instant.parse(text) } catch (e: DateTimeParseException) { null }
}

// What an APK says by ranges: data/sparse/SparseApk reads a RangeSource into a sparse file, parsed in the isolated inspector with apksig
// (https://android.googlesource.com/platform/tools/apksig/+/refs/heads/main/src/main/java/com/android/apksig/apk/ApkUtils.java).
/** Reads the package, version, label and minSdk of a release APK without downloading it; null when it cannot be read as an app. */
fun interface ApkProbe {
    suspend fun probe(repo: String, tag: String, apkName: String): com.yaz.store.data.sparse.SparseInfo?
}

/** The phone's languages in order, as BCP 47 tags (PackageFacts.device reads them the same way). */
fun phoneLocaleTags(): List<String> {
    val locales = Resources.getSystem().configuration.locales
    return (0 until locales.size()).map { locales[it].toLanguageTag() }
}

/** The phone's ABIs, best first (https://developer.android.com/reference/android/os/Build#SUPPORTED_ABIS). */
fun phoneAbis(): List<String> = Build.SUPPORTED_ABIS.toList()

class Catalog(
    private val source: ReleaseSource,
    /** Where the date and sizes of a tag are kept for good (one file per tag); null keeps none. */
    private val detailsDir: File? = null,
    private val locales: () -> List<String> = ::phoneLocaleTags,
    private val abis: () -> List<String> = ::phoneAbis,
    /** Debug builds only (AppModule): entries a test puts beside the live list, see [Seeded]. Empty in the release build. */
    private val seeded: () -> List<StoreEntry> = { emptyList() },
    /** Debug builds only (AppModule): changes what the entries show, see [CatalogOverlay]. Nothing in the release build. */
    private val overlay: CatalogOverlay? = null,
    /** Reads a release APK with no app.json by ranges (data/sparse); null lists such a repo by its name. */
    private val probe: ApkProbe? = null,
    /** An app's own short description from its repo (RepoDescriptions); null reads none. */
    private val repoWords: RepoWords? = null
) {

    private sealed interface Outcome {
        data class Found(val entry: StoreEntry) : Outcome
        data object Skipped : Outcome
        data class Failed(val error: NetError) : Outcome
    }

    /**
     * The repos of the account (from the cached list, and said so, when GitHub's limit is reached or the phone is offline) and the apps
     * of their latest releases; errors are carried, never thrown.
     */
    // The former load, renamed loadLive; load adds the debug seed to it (kotlinx.coroutines withContext,
    // https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/with-context.html).
    suspend fun load(): CatalogResult = loadAll().also { if (it.entries.isNotEmpty()) lastKnown = it.entries }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PackageStates.kt#requestRepoUpdate
    // One load at a time: a caller finding one running awaits it. Unless [force], a load that ended well less than 5 s ago is not repeated (null).
    // The load runs in its own scope, as GrapheneOS' CoroutineScope(Dispatchers.IO).async does, so a caller that goes away does not cancel it.
    // Changes: the answer is the CatalogResult (errors are carried, as load does), not a RepoUpdateError; the clock is System.nanoTime, a plain
    // JVM monotonic clock, for SystemClock.elapsedRealtime; a lock for the main thread's checkMainThread, callers here run on several threads.
    // not ported: isManuallyRequested (it only tags the error for GrapheneOS' dialog), lastRepoUpdateResult, updateRepo and the listeners
    // (dispatchRepoUpdateResult, dispatchAllStatesChanged: the screens read the returned result), requestRepoUpdateNoSuspend (no caller).
    @Volatile private var repoUpdateJob: Deferred<CatalogResult>? = null
    private var lastSuccessfulRepoUpdateCheck = -1L
    private val repoUpdateLock = Any()
    private val repoUpdateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun requestRepoUpdate(force: Boolean = false): CatalogResult? {
        val repoUpdateJob = synchronized(repoUpdateLock) {
            this.repoUpdateJob ?: run {
                val timestampMs = System.nanoTime() / 1_000_000
                if (!force && lastSuccessfulRepoUpdateCheck >= 0 && timestampMs - lastSuccessfulRepoUpdateCheck < 5000) {
                    null
                } else {
                    repoUpdateScope.async(start = CoroutineStart.LAZY) {
                        val result = try {
                            load()
                        } catch (t: Throwable) {
                            synchronized(repoUpdateLock) { this@Catalog.repoUpdateJob = null }
                            throw t
                        }
                        synchronized(repoUpdateLock) {
                            this@Catalog.repoUpdateJob = null
                            if (result.error == null) lastSuccessfulRepoUpdateCheck = System.nanoTime() / 1_000_000
                        }
                        result
                    }.also { this.repoUpdateJob = it }
                }
            }
        } ?: return null

        repoUpdateJob.start()
        return repoUpdateJob.await()
    }

    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/PackageStates.kt#requestRepoUpdateRetrying
    // The load tried again as GrapheneOS does: RetryPolicy(binaryExponentialBackoff(1_000, 30_000), stopAtAttempts(5)), five tries, 1 s then 2, 4, 8.
    // Only a network failure (CatalogError.Offline: no network, a timeout, a server error) is tried again; GitHub's limit is not (each try would
    // cost one of the 60 requests an hour; the cached list serves) and a refusal is not. When the tries are over, the last result is returned,
    // with the cached list it carries. [onResult] sees each try's result as it comes, so the screen shows the cached list at once.
    // Changes: kotlin-retry's `retry` (not result.retry, which the Err/Ok type of michaelbull's result library feeds): a failure is thrown as RepoUpdateError.
    // not ported: isManuallyRequested (see requestRepoUpdate)
    suspend fun requestRepoUpdateRetrying(force: Boolean = false, onResult: suspend (CatalogResult) -> Unit = {}): CatalogResult? {
        return try {
            retry(RetryPolicy(binaryExponentialBackoff(1_000, 30_000), stopAtAttempts(5))) {
                val result = requestRepoUpdate(force)
                if (result != null) onResult(result)
                if (result != null && result.error == CatalogError.Offline) throw RepoUpdateError(result)
                result
            }
        } catch (e: RepoUpdateError) {
            e.result
        }
    }

    /** A load that ended on a network failure, thrown inside [requestRepoUpdateRetrying] so that `retry` tries again. */
    private class RepoUpdateError(val result: CatalogResult) : Exception("repo update failed")

    /**
     * The entries of the last [load] that found any, in memory only (null before the first); the door's "pending" reads them, so a call
     * from a sister never reaches the network. Source: GrapheneOS' App Store keeps the packages it has read in one object any screen reads
     * (https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/core/PackageStates.kt).
     */
    @Volatile var lastKnown: List<StoreEntry>? = null
        private set

    private suspend fun loadAll(): CatalogResult {
        val live = loadLive()
        val extra = withContext(Dispatchers.IO) { seeded() }
        // Store's own entry stays in the list like any app's (the user, 2026-10-31; GrapheneOS' App Store keeps its own package in its lists,
        // https://github.com/GrapheneOS/AppStore, core/PackageStates.kt, ui/PackagesScreen.kt, ui/UpdatesScreen.kt: no filter).
        if (extra.isEmpty()) return overlaid(live)
        // A seeded entry replaces the live one of the same package; the error of the live read stays, so a test sees both.
        val merged = (live.entries.filter { l -> extra.none { it.packageName == l.packageName } } + extra)
            .sortedWith(compareBy({ it.label.lowercase() }, { it.repo }))
        return overlaid(live.copy(entries = merged))
    }

    // The debug overlay applied last, over the live and the seeded entries; off the main thread as load does it
    // (kotlinx.coroutines withContext, https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/with-context.html).
    private suspend fun overlaid(result: CatalogResult): CatalogResult {
        val over = overlay ?: return result
        return result.copy(entries = withContext(Dispatchers.IO) { over.apply(result.entries) })
    }

    private suspend fun loadLive(): CatalogResult = withContext(Dispatchers.IO) {
        var listError: NetError? = null
        val listUrl = ReleaseNet.repoListUrl()
        val text = try {
            source.getJson(listUrl)
        } catch (e: NetError) {
            // The list as it was last read serves when GitHub's limit is reached or the phone is offline; the releases themselves
            // are read from github.com, which has no such limit.
            val kept = if (e.kind == NetError.Kind.RATE_LIMITED || e.kind == NetError.Kind.OFFLINE) {
                try { source.cached(listUrl) } catch (n: NetError) { null }
            } else null
            if (kept == null) return@withContext CatalogResult(emptyList(), errorOf(e))
            listError = e
            kept
        }
        val repos = CatalogRules.parseRepoList(text) ?: return@withContext CatalogResult(emptyList(), CatalogError.Refused, listError != null)
        val tags = locales()
        val phoneAbis = abis()
        val gate = Semaphore(MAX_AT_ONCE)
        val outcomes = coroutineScope {
            repos.map { repo -> async { gate.withPermit { entryOf(repo.name, repo.description, tags, phoneAbis) } } }.awaitAll()
        }
        val entries = outcomes.filterIsInstance<Outcome.Found>().map { it.entry }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.repo }))
        val failures = listOfNotNull(listError) + outcomes.filterIsInstance<Outcome.Failed>().map { it.error }
        // The most useful reason first: a limit says when to come back, a lost network says to retry.
        val error = failures.firstOrNull { it.kind == NetError.Kind.RATE_LIMITED }
            ?: failures.firstOrNull { it.kind == NetError.Kind.OFFLINE }
            ?: failures.firstOrNull()
        CatalogResult(entries, error?.let(::errorOf), listCached = listError != null)
    }

    /**
     * The date and sizes of the release [entry] comes from: kept on disk once read, for good (a tag's files do not change),
     * else asked of GitHub's API once. Null when they cannot be read now. Blocking: off the main thread.
     */
    fun details(entry: StoreEntry): ReleaseDetails? {
        val file = detailsDir?.let { File(it, ApkInfoCodec.sha256Hex("${entry.repo}/${entry.tag}".toByteArray()) + ".json") }
        if (file != null && file.isFile && file.length() <= ReleaseNet.MAX_JSON) {
            runCatching { file.readText() }.getOrNull()?.let(CatalogRules::parseStored)?.let { return it }
        }
        val text = try {
            source.getJson(ReleaseNet.tagsUrl(entry.repo, entry.tag))
        } catch (e: NetError) {
            return null
        }
        val details = CatalogRules.parseDetails(text, entry.tag) ?: return null
        if (file != null) runCatching {
            file.parentFile?.mkdirs()
            file.writeTextAtomically(CatalogRules.storeDetails(details))
        }
        return details
    }

    // One repo: the tag of its latest release from the first hop of latest/download/SHA256SUMS.txt, then app.json of that tag when the release
    // has one (the older releases), the APK for this phone among the ones it lists, and icon.png when the release has one. A 404 on app.json is a
    // release without it (every release since the CI keeps only the APK and the sums): its APKs are named by its strongest sums file and read by ranges
    // (fromApk). An app.json that does not pass the rules is no app of ours.
    // The words: the repo's own short description first, the newest (RepoDescriptions, fastlane layout), then app.json's of an old release, then
    // the repo's "about" on GitHub (wordsOf).
    private suspend fun entryOf(repo: String, about: String, tags: List<String>, phoneAbis: List<String>): Outcome {
        try {
            val tag = source.latestTag(repo)
            val text = try {
                source.getJson(ReleaseNet.downloadUrl(repo, tag, "app.json"))
            } catch (e: NetError) {
                if (e.kind != NetError.Kind.NOT_FOUND) throw e
                return fromApk(repo, tag, about, tags, phoneAbis)
            }
            val app = CatalogRules.parseAppJson(text) ?: return Outcome.Skipped
            val icon = ReleaseNet.downloadUrl(repo, tag, "icon.png")
            return Outcome.Found(
                StoreEntry(
                    repo = repo,
                    tag = tag,
                    packageName = app.packageName,
                    label = app.label,
                    description = wordsOf(repo, tags, CatalogRules.pickDescription(app.descriptions, tags), about),
                    versionCode = app.versionCode,
                    versionName = app.versionName,
                    minSdk = app.minSdk,
                    apkName = AbiChoice.choose(app.apks, phoneAbis),
                    iconUrl = icon.takeIf { source.exists(it) }
                )
            )
        } catch (e: NetError) {
            // A repo with no release, or a release without app.json, is simply not an app of ours.
            return if (e.kind == NetError.Kind.NOT_FOUND) Outcome.Skipped else Outcome.Failed(e)
        }
    }

    // A release with no app.json: the non-debug APKs named by its strongest sums file (no sums file or no APK in it is no app), the one for this phone
    // (komi-store's asset choice, https://github.com/komi-store/komi-store, AssetArchitectureMatcher.kt, through AbiChoice), and what that APK
    // says read by ranges (https://www.rfc-editor.org/rfc/rfc9110#section-14, data/sparse). An APK that cannot be read is the repo by its name with
    // Install, as komi-store lists a repo by its name (https://github.com/komi-store/komi-store); the full install path checks the file.
    // Its description is the repo's own short description (wordsOf), else the repo's "about" on GitHub, already in the repo list ([about], "" when
    // GitHub has none: no line then).
    private suspend fun fromApk(repo: String, tag: String, about: String, tags: List<String>, phoneAbis: List<String>): Outcome {
        // The strongest sums file the release has (SumsDigest's order): a release made before SHA512SUMS.txt answers 404 for it.
        var digest: SumsDigest? = null
        var sums = ""
        for (candidate in SumsDigest.entries) {
            sums = try {
                source.getJson(ReleaseNet.downloadUrl(repo, tag, candidate.file))
            } catch (e: NetError) {
                if (e.kind == NetError.Kind.NOT_FOUND) continue
                throw e
            }
            digest = candidate
            break
        }
        if (digest == null) return Outcome.Skipped
        val names = CatalogRules.apkNames(sums)
        if (names.isEmpty()) return Outcome.Skipped
        val words = wordsOf(repo, tags, "", about)
        val chosen = AbiChoice.choose(names, phoneAbis)
        val info = chosen?.let { probe?.probe(repo, tag, it) }
        val icon = ReleaseNet.downloadUrl(repo, tag, "icon.png").takeIf { source.exists(it) }
        val entry = if (info != null) {
            StoreEntry(
                repo = repo, tag = tag, packageName = info.packageName, label = info.label ?: repo, description = words,
                versionCode = info.versionCode, versionName = info.versionName.ifEmpty { tag.removePrefix("v") }, minSdk = info.minSdk,
                apkName = chosen, iconUrl = icon, sparse = true, sums = digest, permissions = info.permissions
            )
        } else {
            StoreEntry(
                repo = repo, tag = tag, packageName = CatalogRules.placeholderPackage(repo), label = repo, description = words,
                versionCode = 0, versionName = tag.removePrefix("v"), minSdk = 1,
                apkName = chosen, iconUrl = icon, unread = true, sparse = true, sums = digest
            )
        }
        return Outcome.Found(entry)
    }

    // Source: the order the stores read an app's words in: the source repo's fastlane text is the newest (F-Droid reads it from the repo and never
    // from a release, https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots), then what an older release's app.json carried
    // ([fromRelease], CatalogRules.pickDescription), then the repo's "about" ([about], GitHub's list repositories for a user). Blank ones are skipped.
    private fun wordsOf(repo: String, tags: List<String>, fromRelease: String, about: String): String =
        (repoWords?.description(repo, tags)?.takeIf { it.isNotBlank() } ?: fromRelease).ifEmpty { about }

    private fun errorOf(e: NetError): CatalogError = when (e.kind) {
        NetError.Kind.OFFLINE, NetError.Kind.METERED, NetError.Kind.ROAMING -> CatalogError.Offline
        NetError.Kind.RATE_LIMITED -> CatalogError.RateLimited(e.resetAt)
        NetError.Kind.NOT_FOUND, NetError.Kind.REFUSED -> CatalogError.Refused
    }

    private companion object {
        const val MAX_AT_ONCE = 4
    }
}
