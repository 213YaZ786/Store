package com.yaz.store

import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

// The merged manifest as Accrescent's (https://github.com/accrescent/accrescent/blob/main/app/src/main/AndroidManifest.xml):
// enforceIntentFilter on the application, memtag sync, and only MainActivity and the door exported among Store's own components;
// a library's exported component must stand behind a permission. The merged manifest is the one the unit tests run on, named by the
// Android Gradle plugin in com/android/tools/test_config.properties (android_merged_manifest), as Robolectric reads it
// (https://robolectric.org/getting-started/).
class ManifestTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private fun merged(): Element {
        val props = Properties()
        val stream = javaClass.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")
        assertNotNull("test_config.properties missing", stream)
        stream!!.use { props.load(it) }
        val file = File(props.getProperty("android_merged_manifest"))
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.attr(name: String): String = getAttributeNS(android, name)

    @Test
    fun `the application enforces intent filters and keeps memtag sync`() {
        val application = merged().getElementsByTagName("application").item(0) as Element
        assertEquals("enforceIntentFilter", application.attr("intentMatchingFlags"))
        assertEquals("sync", application.attr("memtagMode"))
    }

    // Predictive back off (the user, 2026-12-04), the opt-out of https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture#opt-predictive
    // (android:enableOnBackInvokedCallback="false" on the application), read in the merged manifest as the test above reads its flags.
    @Test
    fun `the application turns predictive back off`() {
        val application = merged().getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.attr("enableOnBackInvokedCallback"))
    }

    @Test
    fun `only MainActivity and the door are exported, any other exported component needs a permission`() {
        val application = merged().getElementsByTagName("application").item(0) as Element
        val exported = mutableListOf<Element>()
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val nodes = application.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val component = nodes.item(i) as Element
                if (component.attr("exported") == "true") exported += component
            }
        }
        // The debug build's test seam (src/debug, never in a release) stands behind DUMP, which only the shell holds.
        val seam = exported.filter { it.attr("name") == "com.yaz.store.DebugInstallReceiver" }
        seam.forEach { assertEquals("android.permission.DUMP", it.attr("permission")) }
        val ours = exported.map { it.attr("name") }.filter { it.startsWith("com.yaz.store.") }.toSet() - "com.yaz.store.DebugInstallReceiver"
        assertEquals(setOf("com.yaz.store.MainActivity", "com.yaz.store.data.door.DoorProvider"), ours)
        val door = exported.single { it.attr("name") == "com.yaz.store.data.door.DoorProvider" }
        assertTrue(door.attr("permission").endsWith(".permission.DOOR"))
        // The debug build adds the test libraries' exported activities (ui-tooling, ui-test-manifest, androidx.test's bootstrap), never
        // in a release: the libraries' components are checked on the release manifest below.
        // The unarchive receiver is reached by the system only.
        val receivers = application.getElementsByTagName("receiver")
        val unarchive = (0 until receivers.length).map { receivers.item(it) as Element }
            .single { it.attr("name") == "com.yaz.store.data.install.UnarchiveRequestBroadcastReceiver" }
        assertEquals("false", unarchive.attr("exported"))
    }

    // The release build's merged manifest, read the same way when build.sh has built it; Accrescent's manifest is the model
    // (https://github.com/accrescent/accrescent/blob/main/app/src/main/AndroidManifest.xml).
    @Test
    fun `the release manifest when built exports only MainActivity and the door`() {
        val props = Properties()
        javaClass.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")!!.use { props.load(it) }
        val debug = props.getProperty("android_merged_manifest")
        val build = debug.substring(0, debug.indexOf("/build/") + "/build/".length)
        val release = File(build, "intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml")
        if (!release.isFile) return
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val application = factory.newDocumentBuilder().parse(release).documentElement.getElementsByTagName("application").item(0) as Element
        assertEquals("enforceIntentFilter", application.attr("intentMatchingFlags"))
        val exported = listOf("activity", "activity-alias", "service", "receiver", "provider").flatMap { tag ->
            val nodes = application.getElementsByTagName(tag)
            (0 until nodes.length).map { nodes.item(it) as Element }.filter { it.attr("exported") == "true" }
        }
        val open = exported.filter { it.attr("permission").isEmpty() }.map { it.attr("name") }.toSet()
        assertEquals(setOf("com.yaz.store.MainActivity"), open)
        assertEquals(
            setOf("com.yaz.store.MainActivity", "com.yaz.store.data.door.DoorProvider"),
            exported.map { it.attr("name") }.filter { it.startsWith("com.yaz.store.") }.toSet()
        )
    }

    // isAdvancedProtectionEnabled and registerAdvancedProtectionCallback are @RequiresPermission(QUERY_ADVANCED_PROTECTION_MODE)
    // (data/install/AdvancedProtection):
    // https://github.com/LineageOS/android_frameworks_base/blob/lineage-23.0/core/java/android/security/advancedprotection/AdvancedProtectionManager.java#isAdvancedProtectionEnabled
    @Test
    fun `Store may ask whether Advanced Protection is on`() {
        val uses = merged().getElementsByTagName("uses-permission")
        val names = (0 until uses.length).map { (uses.item(it) as Element).attr("name") }
        assertTrue("android.permission.QUERY_ADVANCED_PROTECTION_MODE" in names)
    }

    @Test
    fun `MainActivity answers Android's App details`() {
        val activities = merged().getElementsByTagName("activity")
        val main = (0 until activities.length).map { activities.item(it) as Element }.single { it.attr("name") == "com.yaz.store.MainActivity" }
        val actions = main.getElementsByTagName("action")
        val names = (0 until actions.length).map { (actions.item(it) as Element).attr("name") }
        assertTrue("android.intent.action.SHOW_APP_INFO" in names)
    }
}
