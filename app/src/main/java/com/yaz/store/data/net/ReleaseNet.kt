package com.yaz.store.data.net

// Store's only door to the network. Ported from the update kit (Modules shared/update, Updates.kt.tpl), as Calculator's
// copy has it (https://github.com/213YaZ786/Calculator, app/src/main/java/com/yaz/calculator/core/update/Updates.kt):
// open (every redirect read by hand, HTTPS to GitHub's hosts only, three hops), checked, get and download (size caps),
// sha256. The kit's open is itself ported from Mushaf's Net.open, after
// https://developer.android.com/reference/java/net/HttpURLConnection#setInstanceFollowRedirects(boolean) and
// https://developer.android.com/privacy-and-security/risks/cleartext.
// Added here: a path allow-list (only our account's repo list, a release's date and sizes, and release files), an ETag cache of the repo list
// (https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api#use-conditional-requests-if-appropriate;
// without a token a 304 still counts against the 60 requests an hour, measured 2026-10-18, so the cache saves the download only),
// GitHub's rate-limit answers
// (https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api#exceeding-the-rate-limit), and the release files
// reached without the API through "link to the latest release asset"
// (https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases): a 302 from
// releases/latest/download/<asset> to releases/download/<tag>/<asset>, which carries no rate limit.
// The repo's own icon (fastlane/metadata/android/en-US/images/icon.png, the layout F-Droid and IzzyOnDroid read from the source tree,
// https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots) is read through GitHub's raw file link
// github.com/<owner>/<repo>/raw/<ref>/<path>, a 302 to raw.githubusercontent.com
// (https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files): the shapes allowed (icon, layers,
// short_description.txt of one locale), and raw.githubusercontent.com only as the hop of those shapes, for the same owner and repo.
import com.yaz.store.core.apk.ApkInfoCodec
import com.yaz.store.core.common.writeTextAtomically
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.security.MessageDigest

/** Why a request failed: no network, GitHub's rate limit, an address or an answer refused, a missing page. */
class NetError(val kind: Kind, val resetAt: Long? = null, message: String) : Exception(message) {
    /** [METERED]: the person asked for Wi-Fi only and the phone's network is metered; nothing was asked of GitHub (StoreBackend). */
    /** [ROAMING]: the person asked for a network that is not roaming and the phone's is; nothing was asked of GitHub (StoreBackend). */
    enum class Kind { OFFLINE, RATE_LIMITED, NOT_FOUND, REFUSED, METERED, ROAMING }
}

/** Where the catalog reads from: the network, or a fake in a test. Every method throws [NetError]. */
interface ReleaseSource {
    /** The text answered at [url]. */
    fun getJson(url: String): String

    /** The last text kept for [url] (the repo list), or null. */
    fun cached(url: String): String?

    /** The tag of the latest release of [repo], from the first hop of releases/latest/download/SHA256SUMS.txt. */
    fun latestTag(repo: String): String

    /** Whether the release file at [url] exists, from the first answer of github.com alone (302 or 404). */
    fun exists(url: String): Boolean
}

// A byte source in the shape of apksig's DataSource (size, then a read at an offset; Apache-2.0,
// https://android.googlesource.com/platform/tools/apksig/+/refs/heads/main/src/main/java/com/android/apksig/util/DataSource.java), fed by
// HTTP range requests (RFC 9110 section 14, https://www.rfc-editor.org/rfc/rfc9110#section-14).
/** A release file read by byte ranges; every method throws [NetError]. */
interface RangeSource {
    /** The file's length in bytes, from the first answer's Content-Range. */
    fun length(): Long

    /** Exactly the bytes [start]..[endInclusive], else a NetError. */
    fun read(start: Long, endInclusive: Long): ByteArray
}

class ReleaseNet(cacheDir: File) : ReleaseSource {

    private val cache = File(cacheDir, "net")

    // The kit's get, with the ETag cache of GitHub's conditional requests (the repo list only).
    override fun getJson(url: String): String {
        val start = parse(url)
        val key = ApkInfoCodec.sha256Hex(url.toByteArray())
        val body = File(cache, "$key.json")
        val tag = File(cache, "$key.etag")
        val cacheable = url == repoListUrl()
        // Both files or none: a body without its tag, or a tag without its body, is not used.
        val cachedBody = if (cacheable) readCache(body) else null
        val cachedTag = if (cachedBody != null) runCatching { tag.readText() }.getOrNull()?.takeIf(::plainHeader) else null
        try {
            val conn = open(start, cachedTag)
                ?: return cachedBody ?: throw NetError(NetError.Kind.REFUSED, message = "304 without a cache")
            try {
                val text = conn.inputStream.use { readCapped(it, MAX_JSON) }.decodeToString()
                val fresh = conn.getHeaderField("ETag")
                if (cacheable && fresh != null && plainHeader(fresh)) {
                    // The body first: a crash between the two leaves a tag that no longer matches, never the reverse.
                    // A cache that cannot be written costs only the next request's savings.
                    runCatching {
                        cache.mkdirs()
                        body.writeTextAtomically(text)
                        tag.writeTextAtomically(fresh)
                    }
                }
                return text
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    // What an offline or rate limited opening shows: the repo list as it was last read, with its tag (kept by getJson).
    override fun cached(url: String): String? {
        if (url != repoListUrl()) return null
        val key = ApkInfoCodec.sha256Hex(url.toByteArray())
        return readCache(File(cache, "$key.json"))
    }

    private fun readCache(body: File): String? =
        if (body.isFile && body.length() <= MAX_JSON) runCatching { body.readText() }.getOrNull() else null

    // The first hop of "link to the latest release asset" (docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases):
    // a 302 whose Location is exactly this repo's releases/download/<tag>/SHA256SUMS.txt (every release of ours carries that file, old
    // and new; app.json is no longer asked for, a release holds only the APK and the sums). The tag is kept; every other file is then read
    // at releases/download/<tag>/<name>, so they all come from one release. Nothing after the first hop is followed here.
    override fun latestTag(repo: String): String {
        if (!validRepo(repo)) throw NetError(NetError.Kind.REFUSED, message = "bad repo")
        val start = parse(latestSumsUrl(repo))
        try {
            val conn = request(start, "HEAD", null)
            try {
                return when (val code = conn.responseCode) {
                    302 -> tagOfLocation(repo, conn.getHeaderField("Location"))
                        ?: throw NetError(NetError.Kind.REFUSED, message = "latest redirect refused")
                    404 -> throw NetError(NetError.Kind.NOT_FOUND, message = "http 404")
                    else -> throw failure(code, conn)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    // A release file exists when github.com answers 302 (to where GitHub keeps it) and not when it answers 404. The signed address
    // it leads to is never asked for here.
    override fun exists(url: String): Boolean {
        val start = parse(url)
        if (start.host.lowercase() != "github.com") throw NetError(NetError.Kind.REFUSED, message = "not a release file")
        try {
            val conn = request(start, "HEAD", null)
            try {
                return when (val code = conn.responseCode) {
                    302 -> true
                    404 -> false
                    else -> throw failure(code, conn)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    // A small release file as bytes (icon.png), after the kit's get above: the same open (every redirect checked, allow-listed address)
    // and its readCapped, with a cap of its own (https://developer.android.com/reference/java/net/HttpURLConnection).
    fun getBytes(url: String, max: Long): ByteArray {
        val start = parse(url)
        try {
            val conn = open(start, null) ?: throw NetError(NetError.Kind.REFUSED, message = "304 without a cache")
            try {
                if (conn.contentLengthLong > max) throw NetError(NetError.Kind.REFUSED, message = "too large")
                return conn.inputStream.use { readCapped(it, max) }
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    /** The bytes of a changed file and the ETag of its answer (null when it sent none). */
    class Fresh(val bytes: ByteArray, val etag: String?)

    // Source: getBytes above and GitHub's conditional requests (If-None-Match with the ETag of the last answer, 304 = unchanged,
    // https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api#use-conditional-requests-if-appropriate).
    // The repo icon: null on a 304, else the new bytes and their ETag; a 404 is NetError NOT_FOUND.
    fun getIfChanged(url: String, max: Long, etag: String?): Fresh? {
        val start = parse(url)
        val sent = etag?.takeIf(::plainHeader)
        try {
            val conn = open(start, null, null, sent) ?: return null
            try {
                if (conn.contentLengthLong > max) throw NetError(NetError.Kind.REFUSED, message = "too large")
                val tag = conn.getHeaderField("ETag")?.takeIf(::plainHeader)
                return Fresh(conn.inputStream.use { readCapped(it, max) }, tag)
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    // A release file read by byte ranges (RFC 9110 section 14, https://www.rfc-editor.org/rfc/rfc9110#section-14): the same open as every other
    // read (allow-listed start, every redirect checked), the Range header on each hop, 206 only, Content-Range checked against what was asked and
    // against the length first seen (checkRange). The address where the redirects ended is kept for the next reads (GitHub's release asset host
    // answers 206, checked with curl 2026-10-19) and dropped for the original one when it stops answering (its signed address expires).
    fun ranges(url: String): RangeSource {
        val first = parse(url)
        return object : RangeSource {
            private var total = -1L
            private var resolved: URL? = null

            override fun length(): Long {
                if (total < 0) read(0, 0)
                return total
            }

            override fun read(start: Long, endInclusive: Long): ByteArray {
                if (start < 0 || endInclusive < start || endInclusive - start >= MAX_RANGE) throw NetError(NetError.Kind.REFUSED, message = "bad range")
                if (total >= 0 && endInclusive >= total) throw NetError(NetError.Kind.REFUSED, message = "range past the end")
                try {
                    resolved?.let { known ->
                        try {
                            return fetchRange(known, start, endInclusive)
                        } catch (e: NetError) {
                            if (e.kind == NetError.Kind.OFFLINE) throw e
                            resolved = null
                        }
                    }
                    return fetchRange(first, start, endInclusive)
                } catch (e: NetError) {
                    throw e
                } catch (e: IOException) {
                    throw NetError(NetError.Kind.OFFLINE, message = "offline")
                }
            }

            private fun fetchRange(from: URL, start: Long, end: Long): ByteArray {
                val conn = open(from, null, "bytes=$start-$end") ?: throw NetError(NetError.Kind.REFUSED, message = "304 on a range")
                try {
                    total = checkRange(conn.getHeaderField("Content-Range"), start, end, total)
                    val want = end - start + 1
                    val body = conn.inputStream.use { readCapped(it, want) }
                    if (body.size.toLong() != want) throw NetError(NetError.Kind.REFUSED, message = "short range")
                    resolved = checked(conn.url)
                    return body
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    // The kit's download, with its 200 MiB cap, resumed. Ported from GrapheneOS' App Store (MIT),
    // https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt#download :
    // Accept-Encoding identity, "Range: bytes=<curSize>-" when the file already holds bytes, 206 appends, 200 starts again from 0
    // (GrapheneOS fails on a 200 there; a server that ignores the range sends the whole file, which is taken whole), any other code fails.
    // curSize is the file's length, as obtainAndWriteApk reads it from the cached file
    // (https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/core/InstallTask.kt#obtainAndWriteApk).
    // not ported: the fullSize known before the request, and the reuse of a complete file when curSize == fullSize (the sums file has no
    // sizes; a complete file is answered 416 and fails as refused, then the next try starts again)
    // not ported: the tmp file, fsync and rename (a partial file here is the file itself, checked by its sum before anything reads it)
    // not ported: httpDownloadSemaphore (Store downloads without a cap, see InstallQueue)
    // [beforeRead] runs before each read of the body: a caller that is cancelled throws from it (kotlinx.coroutines' ensureActive),
    // so a download stops at the next buffer and the connection is closed by the finally below.
    // [onProgress] gets the bytes read (the resumed ones included) and the total (0 when the server does not say), once per percent.
    fun download(url: String, into: File, onProgress: (done: Long, total: Long) -> Unit, beforeRead: () -> Unit = {}) {
        val start = parse(url)
        val curSize = if (into.isFile) into.length() else 0L
        try {
            val conn = open(start, null, if (curSize > 0) "bytes=$curSize-" else null, resume = true)
                ?: throw NetError(NetError.Kind.REFUSED, message = "304 on a download")
            try {
                val partial = conn.responseCode == 206
                // 206: the length of the whole file is the Content-Range's, and it must continue exactly where the file stops.
                // (RFC 9110 section 14.4: "bytes <curSize>-<last>/<fullSize>", last = fullSize - 1, else REFUSED.)
                val total = if (partial) {
                    val range = conn.getHeaderField("Content-Range")?.trim()?.let { CONTENT_RANGE.matchEntire(it) }
                        ?: throw NetError(NetError.Kind.REFUSED, message = "no Content-Range")
                    val fullSize = range.groupValues[3].toLong()
                    if (range.groupValues[1].toLong() != curSize || range.groupValues[2].toLong() != fullSize - 1) {
                        throw NetError(NetError.Kind.REFUSED, message = "Content-Range mismatch")
                    }
                    fullSize
                } else conn.contentLengthLong
                if (total > MAX_APK) throw NetError(NetError.Kind.REFUSED, message = "too large")
                conn.inputStream.use { input ->
                    java.io.FileOutputStream(into, partial).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var read = if (partial) curSize else 0L
                        var shown = -1
                        while (true) {
                            beforeRead()
                            val n = input.read(buffer)
                            if (n < 0) break
                            read += n
                            if (read > MAX_APK) throw NetError(NetError.Kind.REFUSED, message = "too large")
                            out.write(buffer, 0, n)
                            // Once per percent, not once per buffer.
                            val percent = if (total > 0) (read * 100 / total).toInt() else -1
                            if (percent != shown) {
                                shown = percent
                                onProgress(read, total.coerceAtLeast(0L))
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: NetError) {
            throw e
        } catch (e: IOException) {
            throw NetError(NetError.Kind.OFFLINE, message = "offline")
        }
    }

    // One request with the kit's settings, redirects never followed by HttpURLConnection.
    private fun request(url: URL, method: String, etag: String?): HttpURLConnection =
        (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", "Store")
            setRequestProperty("Accept", "application/vnd.github+json, */*")
            if (etag != null) setRequestProperty("If-None-Match", etag)
        }

    /**
     * Opens [start] once it answers 200, or null on a 304. Redirects are never left to HttpURLConnection: each hop is
     * read here and must be HTTPS to one of GitHub's hosts before it is followed, three at most (the kit's open).
     * The tag goes only to the first address, never to where a redirect leads.
     */
    // [range] ("bytes=a-b", RFC 9110 section 14) is sent to every hop; a ranged read is answered 206 and only 206 (a 200 means the server
    // ignored the range and would send the whole file: refused), a plain read 200 and only 200.
    // [rawEtag] is the one exception to "the tag goes only to the first address": a repo icon's ETag was sent by raw.githubusercontent.com, so
    // it goes back to that host (If-None-Match, RFC 9110 section 13.1.2, https://www.rfc-editor.org/rfc/rfc9110#section-13.1.2) once hop() let it in.
    // [resume]: the download's rule, a 200 or a 206 when a Range was sent (the file may start again), a 200 when none was.
    private fun open(start: URL, etag: String?, range: String? = null, rawEtag: String? = null, resume: Boolean = false): HttpURLConnection? {
        var url = start
        var hops = 0
        while (true) {
            val sent = if (hops == 0) etag else if (rawEtag != null && url.host.lowercase() == RAW_HOST) rawEtag else null
            val conn = request(url, "GET", sent)
            if (range != null) conn.setRequestProperty("Range", range)
            // A download that may be resumed asks for the bytes as they are (InstallTask.download: Accept-Encoding identity).
            if (resume) conn.setRequestProperty("Accept-Encoding", "identity")
            when (val code = conn.responseCode) {
                200, 206 -> {
                    // A 206 is taken only when a Range was sent; download() reads which of the two came.
                    if (resume && (code == 200 || range != null)) return conn
                    if (acceptable(code, range != null)) return conn
                    conn.disconnect()
                    throw NetError(NetError.Kind.REFUSED, message = if (code == 200) "range ignored" else "unasked partial answer")
                }
                304 -> {
                    conn.disconnect()
                    return null
                }
                301, 302, 303, 307, 308 -> {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (hops++ >= MAX_REDIRECTS || location.isNullOrBlank()) {
                        throw NetError(NetError.Kind.REFUSED, message = "redirect refused")
                    }
                    url = hop(start, try { URL(url, location) } catch (e: MalformedURLException) {
                        throw NetError(NetError.Kind.REFUSED, message = "bad redirect")
                    })
                }
                else -> {
                    val failure = failure(code, conn)
                    conn.disconnect()
                    throw failure
                }
            }
        }
    }

    companion object {
        const val OWNER = "213YaZ786"
        private const val API_HOST = "api.github.com"
        private const val PAGES_HOST = "github.com"
        private const val TIMEOUT_MS = 15_000
        /** Far above any release of these apps, to stop an endless download (the kit's MAX_APK). */
        const val MAX_APK = 200L * 1024 * 1024
        /** The release list is a few kilobytes: read no more than this (the kit's MAX_JSON, after Signal-Android OkHttpUtil.readAsBytes). */
        const val MAX_JSON = 1L shl 20
        private const val MAX_REDIRECTS = 3

        /** The list of repos and the files: GitHub's API, its pages and where it keeps release files (the kit's GITHUB). */
        internal val GITHUB = setOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

        /** One ranged read is far smaller than this (the sparse reader asks for 4 MiB at most). */
        const val MAX_RANGE = 8L * 1024 * 1024

        /** A ranged read is answered 206 and only 206 (a 200 is the whole file, the range ignored); a plain read 200 and only 200 (RFC 9110 section 15.3). */
        internal fun acceptable(code: Int, ranged: Boolean): Boolean = if (ranged) code == 206 else code == 200

        private val CONTENT_RANGE =Regex("bytes (\\d{1,15})-(\\d{1,15})/(\\d{1,15})")

        /**
         * The length of the file in a 206 answer's Content-Range ("bytes 0-0/1234", RFC 9110 section 14.4), after checking that it names exactly
         * the bytes [start]..[end] that were asked and, when the length is already known ([knownTotal] >= 0), the same length. Else REFUSED.
         */
        internal fun checkRange(header: String?, start: Long, end: Long, knownTotal: Long): Long {
            val m = header?.trim()?.let { CONTENT_RANGE.matchEntire(it) } ?: throw NetError(NetError.Kind.REFUSED, message = "no Content-Range")
            val from = m.groupValues[1].toLong()
            val to = m.groupValues[2].toLong()
            val total = m.groupValues[3].toLong()
            if (from != start || to != end || to >= total) throw NetError(NetError.Kind.REFUSED, message = "Content-Range mismatch")
            if (knownTotal >= 0 && total != knownTotal) throw NetError(NetError.Kind.REFUSED, message = "length changed")
            return total
        }

        /** The sums file every release of ours carries, the one the latest tag is read from. */
        const val SUMS_FILE = "SHA256SUMS.txt"

        private const val RAW_HOST = "raw.githubusercontent.com"
        private const val REPO_ICON_PATH = "fastlane/metadata/android/en-US/images/icon.png"
        // The ref raw.githubusercontent.com names after a "HEAD" link: a commit or "refs/heads/<branch>".
        private val RAW_REF = Regex("[A-Za-z0-9._/+-]{1,200}")

        // Source: GitHub's raw file link github.com/<owner>/<repo>/raw/<ref>/<path>
        // (https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files) with the F-Droid layout path
        // (https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots). The address of the icon in the source tree of [repo], on its default branch.
        fun repoIconUrl(repo: String): String = "https://$PAGES_HOST/$OWNER/$repo/raw/HEAD/$REPO_ICON_PATH"

        private const val LAYERS_DIR = "fastlane/metadata/android/en-US/images/layers/"
        private const val LAYERS_JSON = "icon-layers.json"
        // A layer file by the published rule: lower-case letters, digits, '_', then ".png" (the file name of icon-layers.json is no layer).
        private val LAYER_PNG = Regex("[a-z0-9_]{1,48}\\.png")

        /** Whether [name] may name a layer picture of an icon: ^[a-z0-9_]{1,48}\.png$. */
        fun validLayerPng(name: String): Boolean = LAYER_PNG.matches(name)

        // Source: repoIconUrl above (GitHub's raw link, https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files,
        // with the F-Droid layout path). The address of the list of layers of the icon in the source tree of [repo], on its default branch.
        fun repoLayersUrl(repo: String): String = "https://$PAGES_HOST/$OWNER/$repo/raw/HEAD/$LAYERS_DIR$LAYERS_JSON"

        // Source: repoIconUrl above. The address of the layer picture [png] (validLayerPng) in the source tree of [repo]; anything else is refused.
        fun repoLayerUrl(repo: String, png: String): String {
            require(validLayerPng(png)) { "bad layer name" }
            return "https://$PAGES_HOST/$OWNER/$repo/raw/HEAD/$LAYERS_DIR$png"
        }

        private const val DESCRIPTION_DIR = "fastlane/metadata/android/"
        private const val DESCRIPTION_FILE = "short_description.txt"
        // A fastlane locale directory as supply and F-Droid name them (https://docs.fastlane.tools/actions/supply/ and
        // https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots): language of 2 or 3 lower-case letters, then
        // optionally '-' and a region of 2 upper-case letters or 3 digits (en-US, fr-FR, pt-BR, es-419).
        private val LOCALE = Regex("[a-z]{2,3}(-([A-Z]{2}|[0-9]{3}))?")

        /** Whether [name] is a fastlane locale directory name: en-US, fr-FR, pt-BR, es-419 or a bare language such as de. */
        fun validLocale(name: String): Boolean = LOCALE.matches(name)

        // Source: repoIconUrl above (GitHub's raw link, https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files,
        // with the F-Droid layout path, which reads the short description from fastlane/metadata/android/<locale>/short_description.txt:
        // https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots). The address of the short description of [locale]
        // (validLocale, else IllegalArgumentException) in the source tree of [repo], on its default branch.
        fun repoDescriptionUrl(repo: String, locale: String): String {
            require(validLocale(locale)) { "bad locale" }
            return "https://$PAGES_HOST/$OWNER/$repo/raw/HEAD/$DESCRIPTION_DIR$locale/$DESCRIPTION_FILE"
        }

        // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#repoDescriptionUrl
        // repoDescriptionUrl for a release's notes, the fastlane folder's changelogs/<versionCode>.txt, on the raw host at the release's
        // [tag] so the notes are the release's own; IllegalArgumentException when a part is not valid (validRepo, validTag, validLocale).
        fun releaseNotesUrl(repo: String, tag: String, locale: String, versionCode: Long): String {
            require(validRepo(repo) && validTag(tag) && validLocale(locale) && versionCode > 0) { "bad locale" }
            return "https://$RAW_HOST/$OWNER/$repo/$tag/$DESCRIPTION_DIR$locale/$CHANGELOGS_DIR/$versionCode.txt"
        }
        // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#repoDescriptionUrl
        // repoDescriptionUrl for the full description, the fastlane folder's full_description.txt, on the raw host at the release's [tag]
        // as releaseNotesUrl reads the notes, so the page shows the release's own text; IllegalArgumentException when a part is not valid.
        fun fullDescriptionUrl(repo: String, tag: String, locale: String): String {
            require(validRepo(repo) && validTag(tag) && validLocale(locale)) { "bad locale" }
            return "https://$RAW_HOST/$OWNER/$repo/$tag/$DESCRIPTION_DIR$locale/$FULL_DESCRIPTION_FILE"
        }
        private const val FULL_DESCRIPTION_FILE = "full_description.txt"
        private const val CHANGELOGS_DIR = "changelogs"
        // A changelog's name: the versionCode, digits only.
        private val CHANGELOG_FILE = Regex("[0-9]{1,12}\\.txt")

        // Source: the same allow-list shape as releaseFile and latestApp above (the update kit's fromRepo), after GitHub's raw link
        // (https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files).
        // The repo and the file path of an address of exactly four shapes: the icon, the list of layers, one layer picture, one short description.
        // "", owner, repo, raw, HEAD, fastlane, metadata, android, <locale>, short_description.txt
        // "", owner, repo, raw, HEAD, fastlane, metadata, android, en-US, images, icon.png
        // "", owner, repo, raw, HEAD, fastlane, metadata, android, en-US, images, layers, icon-layers.json or <name>.png
        private fun repoFile(parts: List<String>): Pair<String, String>? {
            if (parts.size < 10 || parts[0].isNotEmpty() || parts[1] != OWNER || parts[3] != "raw" || parts[4] != "HEAD") return null
            val path = parts.subList(5, parts.size).joinToString("/")
            val allowed = when (parts.size) {
                10 -> path.startsWith(DESCRIPTION_DIR) && validLocale(parts[8]) && parts[9] == DESCRIPTION_FILE
                11 -> path == REPO_ICON_PATH
                12 -> path.startsWith(LAYERS_DIR) && (parts[11] == LAYERS_JSON || validLayerPng(parts[11]))
                else -> false
            }
            if (!allowed) return null
            return parts[2].takeIf(::validRepo)?.let { it to path }
        }

        private fun repoIcon(parts: List<String>): String? = repoFile(parts)?.first

        // Source: the check of tagOfLocation above (the update kit's first-hop rule) applied to GitHub's raw redirect, which answers 302 to
        // raw.githubusercontent.com/<owner>/<repo>/<commit or refs/heads/branch>/<path> (docs: https://docs.github.com/en/repositories/working-with-files/using-files/viewing-and-understanding-files).
        /**
         * Where the redirect of a repo icon address leads: exactly raw.githubusercontent.com/<owner>/<same repo>/<ref>/<the same file path as [start]>,
         * HTTPS, default port, no query, no fragment, no dots segment in the ref. [start] is the address the read began with.
         */
        internal fun rawIconHop(start: URL, hop: URL): Boolean {
            if (!hostOk(hop) || hop.host.lowercase() != RAW_HOST || hop.query != null || hop.ref != null) return false
            val (repo, file) = repoFile(start.path.split('/')) ?: return false
            val prefix = "/$OWNER/$repo/"
            val suffix = "/$file"
            val path = hop.path
            if (!path.startsWith(prefix) || !path.endsWith(suffix) || path.length <= prefix.length + suffix.length - 1) return false
            val ref = path.substring(prefix.length, path.length - suffix.length)
            return RAW_REF.matches(ref) && ref.split('/').none { it.isEmpty() || it == "." || it == ".." }
        }

        // Source: the kit's checked above (HTTPS to GitHub's hosts, every hop read by hand,
        // https://developer.android.com/reference/java/net/HttpURLConnection#setInstanceFollowRedirects(boolean)), widened to the raw host
        // for a repo icon's own file only.
        /** The next address of a redirect from [start]: GitHub's hosts, and the raw host only for a repo icon's own file. */
        internal fun hop(start: URL, next: URL): URL {
            if (next.host.lowercase() == RAW_HOST) {
                if (!(start.host.lowercase() == PAGES_HOST && start.protocol == "https" && rawIconHop(start, next))) {
                    throw NetError(NetError.Kind.REFUSED, message = "refused ${next.host}")
                }
                return next
            }
            return checked(next)
        }

        /** The query of the one repo list we ask for. */
        const val REPO_LIST_QUERY = "per_page=100&type=owner"

        // A repo name by GitHub's own rule (letters, digits, '.', '_', '-', 100 at most); "." and ".." are no name.
        private val REPO = Regex("[A-Za-z0-9._-]{1,100}")
        // A tag in a release address: the same alphabet, plus '+' (a tag such as v1.2.3+4), 100 at most.
        private val TAG = Regex("[A-Za-z0-9._+-]{1,100}")
        // A file name in a release address.
        private val FILE = Regex("[A-Za-z0-9._+-]{1,255}")

        /** A repo name by GitHub's rule: https://docs.github.com/en/rest/repos/repos#create-a-repository-for-the-authenticated-user (name). */
        fun validRepo(name: String): Boolean = REPO.matches(name) && name != "." && name != ".."

        /** A tag as it may stand in an address: no slash, no percent sign, no dots segment. */
        fun validTag(name: String): Boolean = TAG.matches(name) && name != "." && name != ".."

        private fun validFile(name: String): Boolean = FILE.matches(name) && name != "." && name != ".."

        /** The address of the repo list of our account. */
        fun repoListUrl(): String = "https://$API_HOST/users/$OWNER/repos?$REPO_LIST_QUERY"

        /** The address of the date and file sizes of the release tagged [tag] of [repo]. */
        fun tagsUrl(repo: String, tag: String): String = "https://$API_HOST/repos/$OWNER/$repo/releases/tags/$tag"

        // Source: "link to the latest release asset" (https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases).
        /** The address that redirects to the SHA256SUMS.txt of the latest release of [repo]. */
        fun latestSumsUrl(repo: String): String = "https://$PAGES_HOST/$OWNER/$repo/releases/latest/download/$SUMS_FILE"

        /** The address of the file [name] of the release tagged [tag] of [repo]. */
        fun downloadUrl(repo: String, tag: String, name: String): String =
            "https://$PAGES_HOST/$OWNER/$repo/releases/download/$tag/$name"

        /**
         * The tag in [location], the redirect of releases/latest/download/SHA256SUMS.txt of [repo]: exactly
         * https://github.com/<owner>/<same repo>/releases/download/<tag>/SHA256SUMS.txt, else null.
         */
        fun tagOfLocation(repo: String, location: String?): String? {
            if (location == null || !validRepo(repo)) return null
            val prefix = "https://$PAGES_HOST/$OWNER/$repo/releases/download/"
            if (!location.startsWith(prefix) || !location.endsWith("/$SUMS_FILE")) return null
            val tag = location.removePrefix(prefix).removeSuffix("/$SUMS_FILE")
            return tag.takeIf(::validTag)
        }

        /**
         * Whether [url] may be asked for at all: HTTPS, no user, no fragment, the default port, and a few shapes
         * only (the repo list of our account, the date and sizes of one release of one of its repos, the latest SHA256SUMS.txt of one of its repos,
         * a file of one of its releases, a file of the repo's fastlane tree: icon, layers, short description). Percent signs, dots segments and
         * other hosts never match. After the kit's fromRepo (Updates.fromRepo).
         */
        fun startAllowed(url: String): Boolean {
            val u = try { URL(url) } catch (e: MalformedURLException) { return false }
            if (!hostOk(u) || u.ref != null) return false
            val parts = u.path.split('/')
            return when (u.host.lowercase()) {
                API_HOST -> when {
                    u.path == "/users/$OWNER/repos" -> u.query == REPO_LIST_QUERY
                    // "", repos, owner, repo, releases, tags, tag
                    else -> u.query == null && parts.size == 7 && parts[0].isEmpty() && parts[1] == "repos" && parts[2] == OWNER &&
                        validRepo(parts[3]) && parts[4] == "releases" && parts[5] == "tags" && validTag(parts[6])
                }
                PAGES_HOST -> u.query == null && (releaseFile(parts) != null || latestApp(parts) != null || repoIcon(parts) != null)
                // A release's notes, read straight from the raw host at the release's tag (the app page's What's new).
                RAW_HOST -> u.query == null && (releaseNotes(parts) != null || fullDescription(parts) != null)
                else -> false
            }
        }

        // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#releaseFile
        // releaseFile's allow-list shape for the one raw file Store reads at a tag:
        // "", owner, repo, tag, fastlane, metadata, android, locale, changelogs, <versionCode>.txt
        private fun releaseNotes(parts: List<String>): String? {
            if (parts.size != 10 || parts[0].isNotEmpty() || parts[1] != OWNER) return null
            if ("${parts[4]}/${parts[5]}/${parts[6]}/" != DESCRIPTION_DIR || parts[8] != CHANGELOGS_DIR) return null
            if (!validRepo(parts[2]) || !validTag(parts[3]) || !validLocale(parts[7]) || !CHANGELOG_FILE.matches(parts[9])) return null
            return parts[2]
        }

        // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#releaseFile
        // releaseFile's allow-list shape for the full description Store reads at a tag (the app page, under What's new):
        // "", owner, repo, tag, fastlane, metadata, android, locale, full_description.txt
        private fun fullDescription(parts: List<String>): String? {
            if (parts.size != 9 || parts[0].isNotEmpty() || parts[1] != OWNER) return null
            if ("${parts[4]}/${parts[5]}/${parts[6]}/" != DESCRIPTION_DIR || parts[8] != FULL_DESCRIPTION_FILE) return null
            if (!validRepo(parts[2]) || !validTag(parts[3]) || !validLocale(parts[7])) return null
            return parts[2]
        }

        // "", owner, repo, releases, download, tag, file
        private fun releaseFile(parts: List<String>): String? {
            if (parts.size != 7 || parts[0].isNotEmpty() || parts[1] != OWNER) return null
            if (parts[3] != "releases" || parts[4] != "download") return null
            if (!validRepo(parts[2]) || !validTag(parts[5]) || !validFile(parts[6])) return null
            return parts[2]
        }

        // "", owner, repo, releases, latest, download, SHA256SUMS.txt
        private fun latestApp(parts: List<String>): String? {
            if (parts.size != 7 || parts[0].isNotEmpty() || parts[1] != OWNER) return null
            if (parts[3] != "releases" || parts[4] != "latest" || parts[5] != "download" || parts[6] != SUMS_FILE) return null
            return parts[2].takeIf(::validRepo)
        }

        /** [url] when it is HTTPS to one of GitHub's hosts, else refused (the kit's checked). */
        internal fun checked(url: URL): URL {
            if (!hostOk(url) || url.host.lowercase() !in GITHUB) throw NetError(NetError.Kind.REFUSED, message = "refused ${url.host}")
            return url
        }

        private fun hostOk(u: URL): Boolean = u.protocol == "https" && u.userInfo == null && (u.port == -1 || u.port == 443)

        private fun parse(url: String): URL {
            if (!startAllowed(url)) throw NetError(NetError.Kind.REFUSED, message = "address refused")
            return URL(url)
        }

        // An ETag is printable ASCII and short.
        private fun plainHeader(value: String): Boolean = value.length in 1..200 && value.all { it in ' '..'~' }

        /**
         * The failure for an answer that is not 200: GitHub's rate limit (403 or 429 with X-RateLimit-Remaining 0, its
         * X-RateLimit-Reset in seconds, or a Retry-After), a missing page, else a refusal.
         * https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api#exceeding-the-rate-limit
         */
        private fun failure(code: Int, conn: HttpURLConnection): NetError {
            if (code == 404) return NetError(NetError.Kind.NOT_FOUND, message = "http 404")
            if (code == 403 || code == 429) {
                val remaining = conn.getHeaderField("X-RateLimit-Remaining")?.trim()
                val reset = conn.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()
                val retry = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                if (remaining == "0") return NetError(NetError.Kind.RATE_LIMITED, reset, "rate limited")
                if (retry != null && retry >= 0) {
                    return NetError(NetError.Kind.RATE_LIMITED, System.currentTimeMillis() / 1000 + retry, "rate limited")
                }
                if (code == 429) return NetError(NetError.Kind.RATE_LIMITED, null, "rate limited")
            }
            // A server error is a failure of the network side, tried again like an offline one (Catalog.requestRepoUpdateRetrying).
            if (code in 500..599) return NetError(NetError.Kind.OFFLINE, message = "http $code")
            return NetError(NetError.Kind.REFUSED, message = "http $code")
        }

        // The kit's get loop: read no more than [max] bytes.
        private fun readCapped(input: java.io.InputStream, max: Long): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > max) throw NetError(NetError.Kind.REFUSED, message = "too large")
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        /** The SHA-256 of [file] as lower case hex (the kit's sha256). */
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
