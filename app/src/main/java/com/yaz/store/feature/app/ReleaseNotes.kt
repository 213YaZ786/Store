package com.yaz.store.feature.app

// What's new of a release, read from its repo at the release's tag: fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt, the
// file every release of ours carries (Modules' CI, under 500 characters) and F-Droid reads as a version's notes. Read like the short
// description (data/catalog/RepoDescriptions.kt) through RepoFiles' conditional request, the phone's first language then en-US.
import com.yaz.store.core.apk.ApkInfoCodec
import com.yaz.store.data.catalog.RepoDescriptions
import com.yaz.store.data.catalog.RepoFiles
import com.yaz.store.data.net.ReleaseNet
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/catalog/RepoDescriptions.kt#RepoDescriptions
// RepoDescriptions for a release's changelog. Changes: the key and the stored name hold the tag, so the notes are cached per tag; a tag's
// file never changes, so it is asked once per process (asked is never emptied, where RepoDescriptions' is at each opening); the text keeps
// its lines, each cleaned as oneLine cleans one, and is cut to MAX_CHARS.
// not ported: RepoWords (the catalogue's interface: the page asks ReleaseNotes itself)
// not ported: directories (RepoDescriptions' own, called as it is)
// not ported: fastlaneLocale (RepoDescriptions' own, called through directories)
// not ported: oneLine (the notes keep their lines: plainText cleans each one as oneLine does)
class ReleaseNotes(private val files: RepoFiles) {

    // Repo, tag and locale triples asked since the start: one request each.
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The notes of [repo]'s release [tag] for [versionCode], or null when the repo has none. Blocking: off the main thread. */
    fun description(repo: String, tag: String, versionCode: Long, tags: List<String>): String? {
        for (locale in RepoDescriptions.directories(tags)) {
            val url = runCatching { ReleaseNet.releaseNotesUrl(repo, tag, locale, versionCode) }.getOrNull() ?: return null
            val bytes = files.conditional(
                key = "$repo:$tag:$locale",
                name = ApkInfoCodec.sha256Hex("notes:$repo:$tag:$locale".toByteArray()),
                extension = "txt",
                url = url,
                max = MAX_BYTES,
                seen = asked
            ) ?: continue
            val text = plainText(String(bytes, Charsets.UTF_8))
            if (text.isNotEmpty()) return text
        }
        return null
    }

    companion object {
        /** A release's notes are 500 characters at most (Suite U15, the changelog's own limit). */
        const val MAX_CHARS = 500

        /** 500 characters of UTF-8 are 2 KiB at most; 4 KiB is far above it. */
        const val MAX_BYTES = 4096L

        // oneLine per line: ApkInfoCodec.clean drops control and bidirectional characters from each; blank lines go; the whole is cut
        // to MAX_CHARS.
        fun plainText(text: String): String =
            text.lines().map { ApkInfoCodec.clean(it, MAX_CHARS) }.filter { it.isNotEmpty() }.joinToString("\n").take(MAX_CHARS).trimEnd()

        /** The folder the page keeps the notes in, under the cache. */
        fun folder(cacheDir: File): File = File(cacheDir, "notes")
    }
}
