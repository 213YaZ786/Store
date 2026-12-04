package com.yaz.store.feature.app

// JUnit 4 (https://github.com/junit-team/junit4/wiki/Assertions) over a canned conditional read keyed by address, in the protocol of
// RepoDescriptionsTest (https://github.com/213YaZ786/Store/blob/main/app/src/test/java/com/yaz/store/data/catalog/RepoDescriptionsTest.kt).
// The files are fastlane's changelogs/<versionCode>.txt (https://f-droid.org/docs/All_About_Descriptions_Graphics_and_Screenshots).
import com.yaz.store.data.catalog.RepoFiles
import com.yaz.store.data.net.NetError
import com.yaz.store.data.net.ReleaseNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReleaseNotesTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The repo's files by address: a text, a NetError, or nothing (a 404). Every address asked is noted. */
    private class Tree(val files: Map<String, Any> = emptyMap()) {
        val asked = mutableListOf<String>()
        fun fetch(url: String, max: Long, etag: String?): ReleaseNet.Fresh? {
            asked += url
            return when (val answer = files[url]) {
                null -> throw NetError(NetError.Kind.NOT_FOUND, message = "404")
                is NetError -> throw answer
                else -> ReleaseNet.Fresh((answer as String).toByteArray(), null)
            }
        }
    }

    private fun at(locale: String, tag: String = "v0.3.6", code: Long = 306) = ReleaseNet.releaseNotesUrl("Calculator", tag, locale, code)

    private fun notes(tree: Tree, name: String = "w") = ReleaseNotes(RepoFiles(folder.newFolder(name), tree::fetch))

    @Test
    fun `the address is the release's changelog at its tag, and Store's network lets only that one through`() {
        assertEquals(
            "https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/fr-FR/changelogs/306.txt",
            at("fr-FR")
        )
        assertTrue(ReleaseNet.startAllowed(at("en-US")))
        assertFalse(ReleaseNet.startAllowed(at("en-US") + "?x=1"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/en-US/changelogs/a.txt"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/someone/Calculator/v0.3.6/fastlane/metadata/android/en-US/changelogs/306.txt"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/en-US/changelogs/../../306.txt"))
        assertThrows(IllegalArgumentException::class.java) { at("en-US", code = 0) }
        assertThrows(IllegalArgumentException::class.java) { at("en-US", tag = "../main") }
    }

    @Test
    fun `the phone's language first, then en-US, and the tag is the cache key`() {
        val tree = Tree(mapOf(at("en-US") to "Calendar of the week\n\nThe converter keeps the last unit\n"))
        val pages = notes(tree)
        assertEquals("Calendar of the week\nThe converter keeps the last unit", pages.description("Calculator", "v0.3.6", 306, listOf("fr-FR")))
        assertEquals(listOf(at("fr-FR"), at("en-US")), tree.asked)
        // The same tag is not asked again in this run.
        assertEquals("Calendar of the week\nThe converter keeps the last unit", pages.description("Calculator", "v0.3.6", 306, listOf("fr-FR")))
        assertEquals(2, tree.asked.size)
    }

    @Test
    fun `notes are 500 characters at most`() {
        val tree = Tree(mapOf(at("en-US") to "a".repeat(800)))
        assertEquals(ReleaseNotes.MAX_CHARS, notes(tree).description("Calculator", "v0.3.6", 306, listOf("en-US"))!!.length)
        assertEquals(500, ReleaseNotes.plainText("b".repeat(300) + "\n" + "c".repeat(300)).length)
    }

    @Test
    fun `no changelog, a blank one or a failed read gives nothing`() {
        assertNull(notes(Tree()).description("Calculator", "v0.3.6", 306, listOf("fr-FR")))
        assertNull(notes(Tree(mapOf(at("en-US") to " \n‮\n")), "b").description("Calculator", "v0.3.6", 306, listOf("en-US")))
        val offline = Tree(mapOf(at("en-US") to NetError(NetError.Kind.OFFLINE, message = "offline")))
        assertNull(runCatching { notes(offline, "c").description("Calculator", "v0.3.6", 306, listOf("en-US")) }.getOrNull())
    }

    // https://github.com/junit-team/junit4/wiki/Assertions, in the protocol of the tests above (at and notes for the full description):
    // fastlane's full_description.txt at the release's tag, read the same way (FullDescriptions).
    private fun fullAt(locale: String, tag: String = "v0.3.6") = ReleaseNet.fullDescriptionUrl("Calculator", tag, locale)

    // https://github.com/junit-team/junit4/wiki/Assertions, as notes above.
    private fun full(tree: Tree, name: String = "f") = FullDescriptions(RepoFiles(folder.newFolder(name), tree::fetch))

    // https://github.com/junit-team/junit4/wiki/Assertions
    @Test
    fun `the full description's address is at the release's tag, and Store's network lets only that one through`() {
        assertEquals(
            "https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/fr-FR/full_description.txt",
            fullAt("fr-FR")
        )
        assertTrue(ReleaseNet.startAllowed(fullAt("en-US")))
        assertFalse(ReleaseNet.startAllowed(fullAt("en-US") + "?x=1"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/en-US/title.txt"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/someone/Calculator/v0.3.6/fastlane/metadata/android/en-US/full_description.txt"))
        assertFalse(ReleaseNet.startAllowed("https://raw.githubusercontent.com/213YaZ786/Calculator/v0.3.6/fastlane/metadata/android/../full_description.txt"))
        assertThrows(IllegalArgumentException::class.java) { fullAt("en-US", tag = "../main") }
        assertThrows(IllegalArgumentException::class.java) { fullAt("english") }
    }

    // https://github.com/junit-team/junit4/wiki/Assertions
    @Test
    fun `the full description keeps its paragraphs, the phone's language first, asked once per tag`() {
        val tree = Tree(mapOf(fullAt("en-US") to "Calculator computes.\n\n\n\nIt converts units.\n‮Sheets\n"))
        val pages = full(tree)
        assertEquals("Calculator computes.\n\nIt converts units.\nSheets", pages.description("Calculator", "v0.3.6", listOf("fr-FR")))
        assertEquals(listOf(fullAt("fr-FR"), fullAt("en-US")), tree.asked)
        pages.description("Calculator", "v0.3.6", listOf("fr-FR"))
        assertEquals(2, tree.asked.size)
    }

    // https://github.com/junit-team/junit4/wiki/Assertions
    @Test
    fun `the full description is 4000 characters at most, and nothing when absent or blank`() {
        val long = Tree(mapOf(fullAt("en-US") to "a".repeat(9000)))
        assertEquals(FullDescriptions.MAX_CHARS, full(long).description("Calculator", "v0.3.6", listOf("en-US"))!!.length)
        assertNull(full(Tree(), "g").description("Calculator", "v0.3.6", listOf("en-US")))
        assertNull(full(Tree(mapOf(fullAt("en-US") to "\n \n")), "h").description("Calculator", "v0.3.6", listOf("en-US")))
    }
}
