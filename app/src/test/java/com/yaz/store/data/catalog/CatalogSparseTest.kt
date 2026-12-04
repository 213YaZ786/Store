package com.yaz.store.data.catalog

// The list of releases that carry no app.json, on canned GitHub answers: the fake ReleaseSource and the protocol of CatalogTest (JUnit 4 and
// kotlinx.coroutines' runBlocking, https://github.com/junit-team/junit4/wiki/Assertions), the shapes of GitHub's answers
// (https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases) and of the CI's SHA256SUMS.txt
// (sha256sum on "./<file>", GNU coreutils, https://www.gnu.org/software/coreutils/manual/html_node/md5sum-invocation.html).
import com.yaz.store.data.net.NetError
import com.yaz.store.data.net.RangeSource
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.net.ReleaseSource
import com.yaz.store.data.sparse.SparseApk
import com.yaz.store.data.sparse.SparseInfo
import com.yaz.store.data.sparse.SparseInspect
import com.yaz.store.data.sparse.SparseProbe
import com.yaz.store.data.sparse.SparseSession
import com.yaz.store.data.sparse.SparseStepper
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogSparseTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val digest = "a".repeat(64)
    private val appJson = javaClass.getResource("/catalog/app.json")!!.readText()
    private val phone = listOf("arm64-v8a", "armeabi-v7a", "armeabi")

    private fun url(repo: String, name: String, tag: String = "v1.0.0") = ReleaseNet.downloadUrl(repo, tag, name)

    private class Fake(val answers: Map<String, Any>, val tags: Map<String, String>) : ReleaseSource {
        val asked = mutableListOf<String>()
        override fun getJson(url: String): String {
            synchronized(asked) { asked += url }
            val a = answers[url] ?: throw NetError(NetError.Kind.NOT_FOUND, message = "404")
            if (a is NetError) throw a
            return a as String
        }
        override fun cached(url: String): String? = null
        override fun latestTag(repo: String): String = tags[repo] ?: throw NetError(NetError.Kind.NOT_FOUND, message = "404")
        override fun exists(url: String): Boolean = false
    }

    private fun list(vararg names: String) =
        names.joinToString(",", "[", "]") { """{"name":"$it","owner":{"login":"213YaZ786"}}""" }

    private fun sums(vararg names: String) = names.joinToString("\n") { "$digest  ./$it" } + "\n"

    private class Probed(val answers: Map<String, SparseInfo?> = emptyMap()) : ApkProbe {
        val asked = mutableListOf<String>()
        override suspend fun probe(repo: String, tag: String, apkName: String): SparseInfo? {
            synchronized(asked) { asked += "$repo/$tag/$apkName" }
            return answers["$repo/$apkName"]
        }
    }

    private fun load(fake: Fake, probe: ApkProbe?, abis: List<String> = phone) =
        runBlocking { Catalog(fake, null, { listOf("fr-FR") }, { abis }, probe = probe).load() }

    private val dialerInfo = SparseInfo("com.yaz.dialer", 46, "0.14.21", "Dialer", 31)

    @Test
    fun `a release with no app json is listed from its apk read by ranges`() {
        val fake = Fake(
            mapOf(
                ReleaseNet.repoListUrl() to list("Dialer"),
                url("Dialer", "SHA256SUMS.txt") to sums("Dialer-0.14.21-debug.apk", "Dialer-0.14.21.apk")
            ),
            mapOf("Dialer" to "v1.0.0")
        )
        val probe = Probed(mapOf("Dialer/Dialer-0.14.21.apk" to dialerInfo))
        val result = load(fake, probe)
        val entry = result.entries.single()
        assertNull(result.error)
        assertEquals("com.yaz.dialer", entry.packageName)
        assertEquals("Dialer", entry.label)
        assertEquals(46L, entry.versionCode)
        assertEquals("0.14.21", entry.versionName)
        assertEquals(31, entry.minSdk)
        assertEquals("Dialer-0.14.21.apk", entry.apkName)
        assertTrue(entry.sparse)
        assertFalse(entry.unread)
        // The debug APK is never the one read.
        assertEquals(listOf("Dialer/v1.0.0/Dialer-0.14.21.apk"), probe.asked)
    }

    // A release since SHA512SUMS.txt is named by it alone; one made before answers 404 for it and is named by SHA256SUMS.txt, one more request
    // (the sums files of the shared CI, sha512sum and sha256sum on "./<file>": GNU coreutils' format,
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/catalog/Catalog.kt#L550-L556 read strongest first).
    @Test
    fun `a release with SHA512SUMS is listed from it, an older one from SHA256SUMS`() {
        val long = "b".repeat(128)
        val fake = Fake(
            mapOf(
                ReleaseNet.repoListUrl() to list("Dialer", "Bare"),
                url("Dialer", "SHA512SUMS.txt") to "$long  ./Dialer-1-debug.apk\n$long  ./Dialer-1.apk\n",
                url("Dialer", "SHA256SUMS.txt") to sums("Dialer-1.apk"),
                url("Bare", "SHA256SUMS.txt") to sums("Bare-1.apk")
            ),
            mapOf("Dialer" to "v1.0.0", "Bare" to "v1.0.0")
        )
        val entries = load(fake, Probed()).entries.associateBy { it.repo }
        val dialer = entries.getValue("Dialer")
        assertEquals(SumsDigest.SHA512, dialer.sums)
        assertEquals("Dialer-1.apk", dialer.apkName)
        assertEquals(url("Dialer", "SHA512SUMS.txt"), dialer.sumsUrl)
        val bare = entries.getValue("Bare")
        assertEquals(SumsDigest.SHA256, bare.sums)
        assertEquals("Bare-1.apk", bare.apkName)
        assertEquals(url("Bare", "SHA256SUMS.txt"), bare.sumsUrl)
        // Dialer's SHA256SUMS.txt is never asked; Bare asks for both, SHA-512's first.
        assertFalse(url("Dialer", "SHA256SUMS.txt") in fake.asked)
        assertEquals(listOf(url("Bare", "SHA512SUMS.txt"), url("Bare", "SHA256SUMS.txt")), fake.asked.filter { "/Bare/" in it && "SUMS" in it })
        // A release with neither file is no app.
        val none = Fake(mapOf(ReleaseNet.repoListUrl() to list("Empty")), mapOf("Empty" to "v1.0.0"))
        assertTrue(load(none, Probed()).entries.isEmpty())
    }

    @Test
    fun `the apk names of a SHA512SUMS file are read as a SHA256SUMS file's, a line of another length skipped`() {
        val text = "${"c".repeat(128)}  ./A-1.apk\n${"c".repeat(96)}  ./B-1.apk\n${"c".repeat(64)}  ./C-1.apk\n"
        assertEquals(listOf("A-1.apk", "C-1.apk"), CatalogRules.apkNames(text))
    }

    // Canned answers in the shape of GitHub's list repositories for a user, "description" a string or absent
    // (https://docs.github.com/en/rest/repos/repos#list-repositories-for-a-user).
    @Test
    fun `a release with no app json shows the repo's GitHub description, app json's wins when present, none is made up`() {
        val about = "Phone calls, history and speed dial"
        val dialer = """{"name":"Dialer","owner":{"login":"213YaZ786"},"description":"$about"}"""
        val bare = """{"name":"Bare","owner":{"login":"213YaZ786"}}"""
        val calculator = """{"name":"Calculator","owner":{"login":"213YaZ786"},"description":"GitHub text"}"""
        val fake = Fake(
            mapOf(
                ReleaseNet.repoListUrl() to "[$dialer,$bare,$calculator]",
                url("Dialer", "SHA256SUMS.txt") to sums("Dialer-1.apk"),
                url("Bare", "SHA256SUMS.txt") to sums("Bare-1.apk"),
                url("Calculator", "app.json") to appJson
            ),
            mapOf("Dialer" to "v1.0.0", "Bare" to "v1.0.0", "Calculator" to "v1.0.0")
        )
        val entries = load(fake, Probed()).entries.associateBy { it.repo }
        assertEquals(about, entries.getValue("Dialer").description)
        assertEquals("", entries.getValue("Bare").description)
        assertEquals("Installe et met à jour les apps 213YaZ786 depuis leurs releases", entries.getValue("Calculator").description)
    }

    // The order of an app's words, in both paths (a release with app.json, a release without): the repo's own short description (fastlane), then
    // app.json's, then GitHub's "about". Same protocol as the test above; the repo's words are a canned RepoWords.
    @Test
    fun `the repo's own words come first, then app json's, then GitHub's about`() {
        // Source: the shape of GitHub's list repositories for a user, as the test above writes it (https://docs.github.com/en/rest/repos/repos#list-repositories-for-a-user).
        fun repo(name: String, about: String) = """{"name":"$name","owner":{"login":"213YaZ786"},"description":"$about"}"""
        val fake = Fake(
            mapOf(
                ReleaseNet.repoListUrl() to "[${repo("Dialer", "GitHub about")},${repo("Bare", "GitHub about")},${repo("Calculator", "GitHub about")},${repo("Frontr", "GitHub about")}]",
                // no app.json: Dialer has repo words, Bare has none
                url("Dialer", "SHA256SUMS.txt") to sums("Dialer-1.apk"),
                url("Bare", "SHA256SUMS.txt") to sums("Bare-1.apk"),
                // app.json: Calculator has repo words, Frontr has none
                url("Calculator", "app.json") to appJson,
                url("Frontr", "app.json") to appJson
            ),
            mapOf("Dialer" to "v1.0.0", "Bare" to "v1.0.0", "Calculator" to "v1.0.0", "Frontr" to "v1.0.0")
        )
        val seen = mutableListOf<Pair<String, List<String>>>()
        val words = RepoWords { name, tags ->
            synchronized(seen) { seen += name to tags }
            when (name) {
                "Dialer" -> "Calls and history"
                "Calculator" -> "Calculator, converter, sheets"
                else -> null
            }
        }
        val entries = runBlocking {
            Catalog(fake, null, { listOf("fr-FR") }, { phone }, probe = Probed(), repoWords = words).load()
        }.entries.associateBy { it.repo }
        assertEquals("Calls and history", entries.getValue("Dialer").description)
        assertEquals("GitHub about", entries.getValue("Bare").description)
        assertEquals("Calculator, converter, sheets", entries.getValue("Calculator").description)
        assertEquals("Installe et met à jour les apps 213YaZ786 depuis leurs releases", entries.getValue("Frontr").description)
        // the phone's languages go to the repo's words as they are
        assertTrue(seen.all { it.second == listOf("fr-FR") })
        assertEquals(setOf("Dialer", "Bare", "Calculator", "Frontr"), seen.map { it.first }.toSet())
        // a blank text from the repo counts as none
        val blank = runBlocking {
            Catalog(fake, null, { listOf("fr-FR") }, { phone }, probe = Probed(), repoWords = RepoWords { _, _ -> "  " }).load()
        }.entries.associateBy { it.repo }
        assertEquals("GitHub about", blank.getValue("Dialer").description)
        assertEquals("Installe et met à jour les apps 213YaZ786 depuis leurs releases", blank.getValue("Calculator").description)
    }

    @Test
    fun `the apk names come from the sums with or without the dot slash, never the debug ones`() {
        val text = listOf(
            "$digest  ./A-1.apk", "$digest *B-1.apk", "$digest  C-1-debug.apk", "$digest  ./D-1.zip", "short  ./E.apk",
            "$digest  ./sub/F.apk", "$digest  ./A-1.apk", "", "garbage"
        ).joinToString("\n")
        assertEquals(listOf("A-1.apk", "B-1.apk"), CatalogRules.apkNames(text))
        assertEquals(emptyList<String>(), CatalogRules.apkNames(""))
    }

    @Test
    fun `the apk for the phone's ABI is the one read`() {
        val names = arrayOf("Amehrug-1-arm64-v8a.apk", "Amehrug-1-armeabi-v7a.apk", "Amehrug-1-universal.apk", "Amehrug-1-x86.apk", "Amehrug-1-x86_64.apk")
        val fake = Fake(mapOf(ReleaseNet.repoListUrl() to list("Amehrug"), url("Amehrug", "SHA256SUMS.txt") to sums(*names)), mapOf("Amehrug" to "v1.0.0"))
        val probe = Probed(mapOf("Amehrug/Amehrug-1-arm64-v8a.apk" to SparseInfo("org.amehrug.app", 5, "1", "Amehrug", 31)))
        assertEquals("Amehrug-1-arm64-v8a.apk", load(fake, probe).entries.single().apkName)
        val emulator = Probed(mapOf("Amehrug/Amehrug-1-x86_64.apk" to SparseInfo("org.amehrug.app", 5, "1", "Amehrug", 31)))
        assertEquals("Amehrug-1-x86_64.apk", load(fake, emulator, abis = listOf("x86_64", "x86", "arm64-v8a")).entries.single().apkName)
    }

    @Test
    fun `an apk that cannot be read is listed by its repo name with the apk to install`() {
        val fake = Fake(
            mapOf(ReleaseNet.repoListUrl() to list("Odd-Repo"), url("Odd-Repo", "SHA256SUMS.txt", "v1.2.0") to sums("Odd-1.apk")),
            mapOf("Odd-Repo" to "v1.2.0")
        )
        for (probe in listOf(Probed(), null)) {
            val entry = load(fake, probe).entries.single()
            assertTrue(entry.unread)
            assertEquals("Odd-Repo", entry.label)
            assertEquals("Odd-1.apk", entry.apkName)
            assertEquals("1.2.0", entry.versionName)
            assertEquals("unread.odd_repo", entry.packageName)
            assertEquals(0L, entry.versionCode)
        }
    }

    @Test
    fun `app json still wins when the release has one`() {
        val fake = Fake(
            mapOf(
                ReleaseNet.repoListUrl() to list("Calculator"),
                url("Calculator", "app.json") to appJson,
                url("Calculator", "SHA256SUMS.txt") to sums("Other-9.apk")
            ),
            mapOf("Calculator" to "v1.0.0")
        )
        val probe = Probed()
        val entry = load(fake, probe).entries.single()
        assertEquals("Calculator-0.3.6.apk", entry.apkName)
        assertFalse(entry.sparse)
        assertEquals(emptyList<String>(), probe.asked)
        assertFalse(fake.asked.contains(url("Calculator", "SHA256SUMS.txt")))
    }

    @Test
    fun `a release with neither app json nor an apk in its sums is no app`() {
        val none = Fake(mapOf(ReleaseNet.repoListUrl() to list("GutapK")), mapOf("GutapK" to "v1.0.0"))
        assertEquals(emptyList<StoreEntry>(), load(none, Probed()).entries)
        val debugOnly = Fake(
            mapOf(ReleaseNet.repoListUrl() to list("X"), url("X", "SHA256SUMS.txt") to sums("X-1-debug.apk", "X.AppImage")),
            mapOf("X" to "v1.0.0")
        )
        assertEquals(emptyList<StoreEntry>(), load(debugOnly, Probed()).entries)
        val noRelease = Fake(mapOf(ReleaseNet.repoListUrl() to list("Y")), emptyMap())
        assertEquals(emptyList<StoreEntry>(), load(noRelease, Probed()).entries)
    }

    @Test
    fun `the install path checks the real file for an entry that was not read`() {
        val entry = StoreEntry("R", "v1", "unread.r", "R", "", 0, "1", 1, "R.apk", null, unread = true, sparse = true)
        val info = com.yaz.store.core.apk.ApkInfo(
            "com.real.app", 7, "1", null, false, null, false, 31, emptyList(), emptyList(), true, listOf("f006b86d".padEnd(64, '0')), "Real"
        )
        // The package and the version of the file are not compared with the placeholders; the signature is still required.
        val refusal = com.yaz.store.data.install.StoreChecks.refusal(entry, info, null, 36)
        assertEquals("The file is signed with a key that is not ours.", refusal)
        val unsigned = info.copy(verified = false)
        assertEquals("The file is not signed, or its signature is broken.", com.yaz.store.data.install.StoreChecks.refusal(entry, unsigned, null, 36))
        // An entry that was read still compares both.
        val read = entry.copy(unread = false)
        assertEquals("The file is another app than the release says.", com.yaz.store.data.install.StoreChecks.refusal(read, info, null, 36))
    }

    @Test
    fun `the answer is kept per repo, tag and file, and read once`() {
        val apk = File(checkNotNull(javaClass.classLoader?.getResource("apk/editor.apk")).toURI())
        var opened = 0
        val inProcess = object : SparseSession {
            override suspend fun <T> open(block: suspend (SparseStepper) -> T): T =
                block { stage, file -> FileInputStream(file).use { SparseInspect.step(stage, it.channel) } }
        }
        val source = { _: String ->
            opened++
            object : RangeSource {
                override fun length() = apk.length()
                override fun read(start: Long, endInclusive: Long): ByteArray = RandomAccessFile(apk, "r").use {
                    ByteArray((endInclusive - start + 1).toInt()).also { b -> it.seek(start); it.readFully(b) }
                }
            }
        }
        val probe = SparseProbe(source, SparseApk(inProcess, folder.newFolder()), folder.newFolder())
        val first = runBlocking { probe.probe("Editor", "v1", "Editor-1.apk") }
        assertEquals("org.billthefarmer.editor", first?.packageName)
        val second = runBlocking { probe.probe("Editor", "v1", "Editor-1.apk") }
        assertEquals(first, second)
        assertEquals(1, opened)
        // Another tag is another release.
        runBlocking { probe.probe("Editor", "v2", "Editor-1.apk") }
        assertEquals(2, opened)
        // A kept answer that is not an answer is read again.
        val dir = folder.newFolder()
        val again = SparseProbe(source, SparseApk(inProcess, folder.newFolder()), dir)
        runBlocking { again.probe("Editor", "v1", "Editor-1.apk") }
        dir.listFiles()!!.single().writeText("""{"packageName":"not a package","versionCode":1,"versionName":"1","minSdk":1}""")
        val before = opened
        assertEquals("org.billthefarmer.editor", runBlocking { again.probe("Editor", "v1", "Editor-1.apk") }?.packageName)
        assertEquals(before + 1, opened)
    }
}
