package com.yaz.store

// Every word Store shows, read from its string resources (https://developer.android.com/guide/topics/resources/string-resource: string,
// plurals and their items) with the JDK's DOM parser, as JUnit 4 (https://github.com/junit-team/junit4/wiki/Assertions) asserts any list:
// no final period, one sentence, no "Tap", no host and no package name (Suite U2 and U7, the interface rules' plain words).
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class StringsTest {

    /** Each resource's name and text: every string, and every item of every plurals. */
    private fun words(): List<Pair<String, String>> {
        val file = File("src/main/res/values/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val found = ArrayList<Pair<String, String>>()
        val strings = document.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val node = strings.item(i) as Element
            found += node.getAttribute("name") to node.textContent
        }
        val plurals = document.getElementsByTagName("plurals")
        for (i in 0 until plurals.length) {
            val node = plurals.item(i) as Element
            val items = node.getElementsByTagName("item")
            for (j in 0 until items.length) found += "${node.getAttribute("name")}/${(items.item(j) as Element).getAttribute("quantity")}" to items.item(j).textContent
        }
        return found
    }

    @Test
    fun `every string is plain words`() {
        val all = words()
        assertTrue(all.size > 50)
        val wrong = all.filter { (_, text) ->
            val t = text.trim()
            t.endsWith(".") ||
                Regex("[.!?] +\\p{Lu}").containsMatchIn(t) ||
                Regex("\\btap\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) ||
                Regex("https?:|www\\.|\\.com\\b|\\.io\\b|githubusercontent|com\\.yaz|com\\.android|org\\.", RegexOption.IGNORE_CASE).containsMatchIn(t) ||
                t.contains('·') || t.contains('—') || t.contains('–')
        }
        assertEquals(emptyList<Pair<String, String>>(), wrong)
    }
}
