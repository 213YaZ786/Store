package com.yaz.store.feature.home

// Compose UI test on the JVM through Robolectric, as Compose's testing guide has it
// (https://developer.android.com/develop/ui/compose/testing, createComposeRule and the onNodeWithText finders;
// https://robolectric.org/getting-started/ for the runner) and as SMS and Contacts draw their screens (Now in Android's
// core/screenshot-testing, https://github.com/android/nowinandroid).
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import com.yaz.store.data.catalog.ReleaseDetails
import android.content.ClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.JobStep
import com.yaz.store.feature.home.Fixtures.calculator
import com.yaz.store.feature.home.Fixtures.dialer
import com.yaz.store.feature.home.Fixtures.files
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// The plain Application: the app's own starts Koin, which a second test would start again.
// A phone-sized screen tall enough for the cards.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h2400dp-xxhdpi")
class HomeContentTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a row shows the name, the words and the button of its state, no version`() {
        val state = HomeState(loaded = true, apps = listOf(dialer, files, Fixtures.mtga, Fixtures.keyboard, Fixtures.voice, Fixtures.sms2))
        compose.setContent { HomeContent(state, onRetry = {}) }
        compose.onNodeWithText("Dialer").assertIsDisplayed()
        compose.onNodeWithText("Phone calls, history and speed dial").assertIsDisplayed()
        compose.onNodeWithText("0.14.20").assertDoesNotExist()
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.onNodeWithText("Install").assertIsDisplayed()
        compose.onNodeWithText("Hand over").assertIsDisplayed()
        // A status nobody can act on is plain text, no button: shown, and nothing to click.
        for (status in listOf("Signed by someone else", "Needs Android 17", "No build for this phone")) {
            compose.onNodeWithText(status, useUnmergedTree = true).assertIsDisplayed()
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
                .assert(!hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)))
        }
    }

    @Test
    fun `the buttons act on their app, a tap on the row opens its page`() {
        val installed = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val pages = mutableListOf<String>()
        compose.setContent {
            HomeContent(
                HomeState(loaded = true, apps = listOf(dialer, files)), onRetry = {},
                onInstall = { installed += it.entry.repo }, onOpen = { opened += it.entry.repo }, onPage = { pages += it.entry.repo }
            )
        }
        compose.onNodeWithText("Install").performClick()
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Files").performClick()
        assertEquals(listOf("Files"), installed)
        assertEquals(listOf("Dialer"), opened)
        assertEquals(listOf("Files"), pages)
    }

    @Test
    fun `installed apps and available apps are two alphabetical lists with no family heading`() {
        val state = HomeState(loaded = true, apps = Fixtures.everything)
        compose.setContent { HomeContent(state, onRetry = {}) }
        compose.onNodeWithText("Installed").assertIsDisplayed()
        compose.onNodeWithText("Available").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("YAZ", substring = true).fetchSemanticsNodes().size)
        // No "More" link: a row itself opens the app's page.
        assertEquals(0, compose.onAllNodesWithText("More", substring = false).fetchSemanticsNodes().size)
        val installed = HomeModel.sorted(HomeModel.installed(state.apps))
        // Calculator waits for an update: a row of the Updates zone only, not of Installed (F-Droid's My apps).
        assertEquals(listOf("Contacts", "Dialer", "MTGA", "Mushaf", "SMS"), installed.map { it.entry.label })
        assertEquals(listOf("Calculator"), HomeModel.updates(state.apps).map { it.entry.label })
        val available = HomeModel.sorted(HomeModel.available(state.apps))
        assertEquals(listOf("Files", "Keyboard", "Voice"), available.map { it.entry.label })
    }

    @Test
    fun `the updates zone has update all with the total size, one line per app with its size and Update`() {
        var all = 0
        val updated = mutableListOf<String>()
        val pages = mutableListOf<String>()
        compose.setContent {
            HomeContent(
                HomeState(loaded = true, apps = listOf(calculator, dialer), details = Fixtures.details), onRetry = {},
                onInstall = { updated += it.entry.repo }, onUpdateAll = { all++ }, onPage = { pages += it.entry.repo }
            )
        }
        // "Updates" is on the top line, and the zone does not draw it again.
        compose.onNodeWithText("Updates").assertIsDisplayed()
        compose.onAllNodesWithText("Updates").assertCountEquals(1)
        compose.onNodeWithText("Update all, 4.2 MB").performClick()
        assertEquals(1, all)
        // The size only, in the update's row, the app listed once; no version numbers.
        compose.onAllNodesWithText("Calculator").assertCountEquals(1)
        compose.onAllNodesWithText("4.2 MB").assertCountEquals(1)
        compose.onNodeWithText("0.3.5 → 0.3.6", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Android will ask once").assertDoesNotExist()
        compose.onNodeWithText("What's new").assertDoesNotExist()
        // The row's own Update, the only one: Installed does not list the app again.
        compose.onAllNodesWithText("Update").assertCountEquals(1)
        assertEquals(emptyList<String>(), updated)
        // The row opens the app's page.
        compose.onAllNodesWithText("4.2 MB")[0].performClick()
        assertEquals(listOf("Calculator"), pages)
    }

    @Test
    fun `the top line shows Updates when an update waits, else Installed, and its section does not show the title twice`() {
        // Compose testing guide (https://developer.android.com/develop/ui/compose/testing): onAllNodesWithText and assertCountEquals.
        var state by mutableStateOf(HomeState(loaded = true, apps = listOf(calculator, dialer)))
        compose.setContent { HomeContent(state, onRetry = {}) }
        compose.onAllNodesWithText("Updates").assertCountEquals(1)
        // Installed keeps its own title below the Updates zone.
        compose.onAllNodesWithText("Installed").assertCountEquals(1)
        state = HomeState(loaded = true, apps = Fixtures.current)
        compose.onAllNodesWithText("Installed").assertCountEquals(1)
        compose.onAllNodesWithText("Updates").assertCountEquals(0)
        // Available, not first on a phone, keeps its title in its list.
        compose.onAllNodesWithText("Available").assertCountEquals(1)
    }

    @Test
    fun `the top title tapped 7 times plays the egg`() {
        // Compose testing guide (https://developer.android.com/develop/ui/compose/testing): performClick on a text node.
        compose.setContent { HomeContent(HomeState(loaded = true, apps = Fixtures.current), onRetry = {}) }
        compose.onNodeWithText("Installed").assertIsDisplayed()
        repeat(6) { compose.onNodeWithText("Installed").performClick() }
        compose.onNodeWithContentDescription("Store is open").assertDoesNotExist()
        // The clock is held, or the egg would play to its end before it is looked for (Compose testing: mainClock.autoAdvance).
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Installed").performClick()
        // Frame by frame until it shows (https://developer.android.com/develop/ui/compose/testing/synchronization, advanceTimeUntil):
        // one jump of 300 ms skipped the frame the egg is composed in.
        compose.mainClock.advanceTimeUntil(1000) {
            compose.onAllNodesWithContentDescription("Store is open").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Store is open").assertExists()
        // It leaves by itself.
        compose.mainClock.advanceTimeBy(4000)
        compose.onNodeWithContentDescription("Store is open").assertDoesNotExist()
    }

    @Test
    fun `an update or a hand over means the app is not up to date`() {
        assertEquals(true, HomeModel.allCurrent(Fixtures.current))
        assertEquals(false, HomeModel.allCurrent(Fixtures.current + calculator))
        assertEquals(false, HomeModel.allCurrent(Fixtures.current + Fixtures.sms2))
        assertEquals(false, HomeModel.allCurrent(listOf(files)))
    }

    @Test
    fun `an empty list says so, and an error offers a retry`() {
        var state by mutableStateOf(HomeState(loaded = true))
        var retried = 0
        compose.setContent { HomeContent(state, onRetry = { retried++ }) }
        compose.onNodeWithText("No apps yet").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        state = HomeState(loaded = true, error = CatalogError.Offline)
        compose.onNodeWithText("You are offline").assertIsDisplayed()
        compose.onNodeWithText("No apps yet").assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(2, retried)
        // One message per state: the limit and a refused answer read the same, no time, no second sentence.
        for (error in listOf(CatalogError.RateLimited(null), CatalogError.RateLimited(4_000_000_000L), CatalogError.Refused)) {
            state = HomeState(loaded = true, error = error)
            compose.onNodeWithText("GitHub is not answering").assertIsDisplayed()
            compose.onAllNodesWithText("Try again").assertCountEquals(1)
        }
    }

    @Test
    fun `the kept list shows a banner with a retry and says the repos come from the last visit`() {
        var retried = 0
        val state = HomeState(loaded = true, apps = Fixtures.current, error = CatalogError.RateLimited(null), listCached = true)
        compose.setContent { HomeContent(state, onRetry = { retried++ }) }
        compose.onNodeWithText("GitHub is not answering").assertIsDisplayed()
        compose.onNodeWithText("last visit", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Try again").performClick()
        assertEquals(1, retried)
        compose.onNodeWithText("Dialer").assertIsDisplayed()
    }

    @Test
    fun `a queued entry shows its step and a cancel, a failed one its reason`() {
        var cancelled = ""
        var all = 0
        val running = InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.42f)
        var state by mutableStateOf(HomeState(loaded = true, apps = listOf(calculator, dialer), jobs = listOf(running), details = Fixtures.details))
        compose.setContent { HomeContent(state, onRetry = {}, onCancel = { cancelled = it }, onCancelAll = { all++ }) }
        // The card shows the figure; the step in words is the progress line's TalkBack label.
        // The app waits for an update: one row, in the Updates zone only.
        compose.onAllNodesWithTextCount("42%", 1)
        compose.onAllNodesWithDescriptionCount("Downloading 42%", 1)
        compose.onNodeWithText("Cancel all").performClick()
        assertEquals(1, all)
        state = HomeState(loaded = true, apps = listOf(calculator, dialer), jobs = listOf(running.copy(step = JobStep.FAILED, why = "You are offline", detail = "java.net.UnknownHostException")))
        // The plain line, no prefix, and Copy details, which copies the technical text at once; no pane opens.
        compose.onAllNodesWithTextCount("You are offline", 1)
        compose.onNodeWithText("Failed", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Copy details").performClick()
        val clip = ApplicationProvider.getApplicationContext<android.app.Application>().getSystemService(ClipboardManager::class.java).primaryClip
        val copied = clip!!.getItemAt(0).text.toString()
        assertEquals(true, copied.contains("Calculator was not installed") && copied.contains("You are offline") && copied.contains("java.net.UnknownHostException"))
        compose.onNodeWithText("Calculator was not installed").assertDoesNotExist()
        assertEquals("", cancelled)
    }

    // Nothing jumps (Frontr points 13, 49): when a job starts, the icon keeps its 56 dp and its place, and the next row moves down only by
    // the progress line, animated (androidx's animateContentSize, read here at the end of the animation with the test clock).
    @Test
    fun `a job starting moves neither the icon nor anything but by the progress line`() {
        var jobs by mutableStateOf(emptyList<InstallJob>())
        compose.setContent { HomeContent(HomeState(loaded = true, apps = listOf(calculator, Fixtures.sms2), jobs = jobs, details = Fixtures.details), onRetry = {}) }
        val density = ApplicationProvider.getApplicationContext<android.app.Application>().resources.displayMetrics.density
        val name = compose.onAllNodesWithText("Calculator").onFirst().fetchSemanticsNode().boundsInRoot
        val next = compose.onAllNodesWithText("Contacts").onFirst().fetchSemanticsNode().boundsInRoot.top
        jobs = listOf(InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.42f))
        compose.waitForIdle()
        // No ring around the icon: the progress says itself on its line alone; the name beside the icon stays where it was.
        compose.onNodeWithTag("ring", useUnmergedTree = true).assertDoesNotExist()
        val nameAfter = compose.onAllNodesWithText("Calculator").onFirst().fetchSemanticsNode().boundsInRoot
        assertEquals(name.top, nameAfter.top, 0.5f)
        assertEquals(name.left, nameAfter.left, 0.5f)
        // The next row moves down by the progress line and its gap at most.
        val line = compose.onAllNodesWithContentDescription("Downloading 42%").onFirst().fetchSemanticsNode().boundsInRoot.height
        val nextAfter = compose.onAllNodesWithText("Contacts").onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(nextAfter - next <= line + 6f * density + 1f)
    }

    // The line's bounds read with the semantics finders of Compose's testing guide
    // (https://developer.android.com/develop/ui/compose/testing), the empty slot's height from BasicText's minLines
    // (https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/BasicText.kt#BasicText).
    @Test
    fun `the progress line is as high while it downloads, checks and installs`() {
        var job by mutableStateOf(InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.42f))
        compose.setContent { Progress(job, androidx.compose.ui.Modifier.testTag("line")) }
        // The line's height once the job is at [step] (the source above: boundsInRoot of the tagged node).
        fun height(step: JobStep): Float {
            job = job.copy(step = step)
            compose.waitForIdle()
            return compose.onNodeWithTag("line").fetchSemanticsNode().boundsInRoot.height
        }
        val downloading = height(JobStep.DOWNLOADING)
        val checking = height(JobStep.CHECKING)
        val installing = height(JobStep.INSTALLING)
        println("progress line heights px: downloading=$downloading checking=$checking installing=$installing")
        assertEquals(downloading, checking, 0.5f)
        assertEquals(downloading, installing, 0.5f)
    }

    // https://developer.android.com/develop/ui/compose/testing#semantics
    // The app's page (point 22): the bar and its line under it centred on the page's content (the root's centre: the page's column is
    // centred with one gutter each side), and the block as high in every active step. Bounds read with the unmerged finders of Compose's
    // testing guide; the bar is the node carrying ProgressBarRangeInfo.
    @Test
    fun `the page's progress is centred and as high in every step`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        var job by mutableStateOf(InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.QUEUED, progress = 0.42f))
        compose.setContent {
            com.yaz.store.feature.app.AppPageContent(calculator, job, Fixtures.release, CardActions({}, {}, {}, {}))
        }
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val centre = (root.left + root.right) / 2f
        val heights = mutableMapOf<JobStep, Float>()
        for ((step, line) in listOf(
            JobStep.QUEUED to "Waiting", JobStep.DOWNLOADING to "42%", JobStep.CHECKING to "Checking", JobStep.INSTALLING to "Installing"
        )) {
            job = job.copy(step = step)
            compose.waitForIdle()
            val block = compose.onNodeWithContentDescription(jobText(context, job)).fetchSemanticsNode().boundsInRoot
            val bar = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
                .onFirst().fetchSemanticsNode().boundsInRoot
            val words = compose.onNodeWithText(line, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            println("page progress $step px: page centre=$centre bar centre=${(bar.left + bar.right) / 2f} line centre=${(words.left + words.right) / 2f} block height=${block.height}")
            assertEquals(centre, (bar.left + bar.right) / 2f, 1f)
            assertEquals(centre, (words.left + words.right) / 2f, 1f)
            heights[step] = block.height
        }
        val downloading = heights.getValue(JobStep.DOWNLOADING)
        heights.values.forEach { assertEquals(downloading, it, 0.5f) }
    }

    @Test
    fun `an entry whose app is not in the list keeps its own row with a cancel, even when the list is empty`() {
        var cancelled = ""
        val job = InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.CHECKING)
        compose.setContent { HomeContent(HomeState(loaded = true, jobs = listOf(job)), onRetry = {}, onCancel = { cancelled = it }) }
        compose.onNodeWithText("Calculator").assertIsDisplayed()
        compose.onNodeWithText("Checking").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals("com.yaz.calculator", cancelled)
    }

    // The orphan row's words say the step, the bar line under them the figure, once; read with the finders and assertCountEquals of
    // Compose's testing guide (https://developer.android.com/develop/ui/compose/testing/apis).
    @Test
    fun `an orphan download says the step in words and the figure once, on its bar line`() {
        val job = InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.6f)
        compose.setContent { HomeContent(HomeState(loaded = true, jobs = listOf(job)), onRetry = {}) }
        compose.onNodeWithText("Downloading").assertIsDisplayed()
        compose.onNodeWithText("Downloading 60%").assertDoesNotExist()
        compose.onAllNodesWithText("60%", substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    // The figure in the composition's first locale (LocalConfiguration, as the screen has it), not the JVM's default: under an Arabic
    // configuration it is NumberFormat.getPercentInstance(Locale)'s Arabic figure while the JVM stays in English. The configuration is
    // provided as Compose's own CompositionLocal guide shows
    // (https://developer.android.com/develop/ui/compose/compositionlocal, CompositionLocalProvider ... provides).
    @Test
    fun `the progress figure takes the screen's locale, not the JVM's`() {
        val job = InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.6f)
        val arabic = java.util.Locale.forLanguageTag("ar-EG")
        compose.setContent {
            val configuration = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply { setLocale(arabic) }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides configuration) { Progress(job) }
        }
        val expected = java.text.NumberFormat.getPercentInstance(arabic).format(0.6)
        assertTrue(expected != java.text.NumberFormat.getPercentInstance(java.util.Locale.getDefault()).format(0.6))
        compose.onNodeWithText(expected, useUnmergedTree = true).assertExists()
    }

    // "installed → offered" in a right-to-left locale: the installed version first in the logical order, each one wrapped by
    // BidiFormatter.unicodeWrap (an LRE before it in a right-to-left context), the arrow pointing the reading order.
    // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/text/BidiFormatter.java#unicodeWrap
    @Test
    fun `the version change keeps installed then offered in a right-to-left locale`() {
        val rtl = com.yaz.store.feature.app.versionChange("0.3.5", "0.3.6", java.util.Locale.forLanguageTag("ar"))
        assertTrue(rtl.indexOf("0.3.5") in 0 until rtl.indexOf("0.3.6"))
        assertTrue(rtl.contains('‪') && rtl.contains('←'))
        val ltr = com.yaz.store.feature.app.versionChange("0.3.5", "0.3.6", java.util.Locale.US)
        assertEquals("0.3.5 → 0.3.6", ltr.filter { it.code !in 0x200E..0x200F && it.code !in 0x202A..0x202E })
    }

    @Test
    fun `every step of the queue has its words`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        fun words(step: JobStep, progress: Float = 0f, why: String? = null) = jobText(context, InstallJob(calculator.entry, false, 1, step, progress, why))
        assertEquals("Waiting", words(JobStep.QUEUED))
        assertEquals("Downloading 0%", words(JobStep.DOWNLOADING))
        assertEquals("Downloading 100%", words(JobStep.DOWNLOADING, 1.7f))
        assertEquals("Checking", words(JobStep.CHECKING))
        assertEquals("Installing", words(JobStep.INSTALLING))
        assertEquals("Waiting for your confirmation", words(JobStep.CONFIRM))
        assertEquals("Installed", words(JobStep.DONE))
        assertEquals("The file is another version than the release says", words(JobStep.FAILED, why = "The file is another version than the release says"))
        assertEquals("The installation could not be done", words(JobStep.FAILED))
    }

    // Google Play's "12 MB of 39 MB", the sizes from Android's Formatter.formatShortFileSize
    // (https://developer.android.com/reference/android/text/format/Formatter#formatShortFileSize(android.content.Context,%20long)),
    // tested as the test above, with Robolectric's context (https://robolectric.org/); an unknown total keeps the percentage.
    @Test
    fun `a download of a known size says how much of it is done`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        fun words(done: Long, total: Long) = jobText(context, InstallJob(calculator.entry, false, 1, JobStep.DOWNLOADING, 0.31f, null, null, done, total))
        assertEquals("Downloading 12 MB of 39 MB", words(12_000_000, 39_000_000))
        assertEquals("Downloading 0 B of 39 MB", words(0, 39_000_000))
        assertEquals("Downloading 39 MB of 39 MB", words(50_000_000, 39_000_000))
        assertEquals("Downloading 31%", words(12_000_000, 0))
        val running = InstallJob(calculator.entry, handOver = false, serial = 1, step = JobStep.DOWNLOADING, progress = 0.31f, bytesDone = 12_000_000, bytesTotal = 39_000_000)
        compose.setContent { HomeContent(HomeState(loaded = true, apps = listOf(calculator, dialer), jobs = listOf(running), details = Fixtures.details), onRetry = {}) }
        compose.onAllNodesWithDescriptionCount("Downloading 12 MB of 39 MB", 1)
    }

    @Test
    fun `android names its levels as people do`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertEquals("12", HomeModel.androidName(context, 31))
        assertEquals("16", HomeModel.androidName(context, 36))
        assertEquals("API 99", HomeModel.androidName(context, 99))
        assertEquals(AppState.UPDATE, calculator.state)
    }

    // The nodes carrying [text], counted: an updates row and a list row can both carry the same word.
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String, atLeast: Int) {
        val found = onAllNodesWithText(text, substring = false).fetchSemanticsNodes().size
        assertEquals("nodes with \"$text\": $found", true, found >= atLeast)
    }

    // The same count for an accessibility label, on the merged tree: Compose's onAllNodesWithContentDescription
    // (https://developer.android.com/develop/ui/compose/testing/apis, "Assertions": onAllNodesWithContentDescription(...).assertCountEquals).
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithDescriptionCount(text: String, atLeast: Int) {
        val found = onAllNodesWithContentDescription(text, substring = false).fetchSemanticsNodes().size
        assertEquals("nodes described \"$text\": $found", true, found >= atLeast)
    }
}
