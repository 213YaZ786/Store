package com.yaz.store.screenshot

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.os.Binder
import android.os.Build
import android.os.Parcel
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoboVideoOptions
import com.github.takahirom.roborazzi.RoboVideoRecorderScope
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.recordScreenRoboVideo
import com.yaz.store.BuildConfig
import com.yaz.store.core.apk.ApkInfo
import com.yaz.store.core.install.InstallRequest
import com.yaz.store.core.install.InstallState
import com.yaz.store.core.security.DecoderService
import com.yaz.store.core.security.MediaCheck
import com.yaz.store.data.catalog.AppState
import com.yaz.store.data.catalog.AppStatus
import com.yaz.store.data.catalog.Installed
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.install.InstallBackend
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.InstallQueue
import com.yaz.store.data.install.InstallService
import com.yaz.store.data.install.JobStep
import com.yaz.store.data.net.ReleaseNet
import com.yaz.store.data.settings.SettingsStore
import com.yaz.store.data.settings.ThemeMode
import com.yaz.store.data.trust.OurKeys
import com.yaz.store.di.DOWNLOADS
import com.yaz.store.di.appModule
import com.yaz.store.feature.home.HomeViewModel
import com.yaz.store.navigation.StoreApp
import com.yaz.store.ui.glass.LocalGlass
import com.yaz.store.ui.glass.glassGround
import com.yaz.store.ui.glass.rememberGlassLook
import com.yaz.store.ui.theme.AppTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Store's page in a store and in its README: six phone pictures and a demo, drawn on the JVM from the real app (StoreApp, its
 * navigation, HomeViewModel, Catalog, ReleaseNet, RepoDescriptions, IconStore, SafeImages and the install queue) over a
 * fixed suite of our apps. Nothing is compared: the files are outputs, written only when asked, so build.sh's verify run skips
 * this class. To write them:
 *
 *     Modules/tools/gradle.sh Store recordRoborazziDebug --tests '*ListingScreenshotTest*' -Proborazzi.listing=true
 *
 * On a Roborazzi task its Gradle plugin hands every `roborazzi.`-prefixed Gradle property to the tests as a system property.
 * Into fastlane/metadata/android/en-US/images: phoneScreenshots/1.png to 6.png (1080 x 2400) and demo.gif (360 x 800, 10 fps).
 * Frontr's ListingScreenshotTest is the pattern (its frame, its clock held, its capped waits).
 *
 * GitHub is never reached: ReleaseNet opens every address with java.net.URL, so a URL stream handler answers https here with the
 * pages GitHub gives (the repo list, the latest release's redirect, app.json, the sums, the repo's words and icon, the release's
 * date and sizes, the notes, the APK by its bytes). The whole data path of the app runs on them: Catalog, RepoDescriptions,
 * IconStore, ReleaseNotes and the queue's download and sum check. Any other address fails the test. The debug seams (Seeded.kt,
 * DebugMeta) are not used: Seeded builds its entries without the repo list, the words or the release's sizes, so Home would not go
 * the same way. Three things cannot run on the JVM and are stood in for, said where they are: the isolated decoder's process
 * (bindDecoder answers its DECODE call in this process, as DecoderService.decode does), the certificate digest of an
 * installed app (Robolectric's package manager keeps no signing certificate whose SHA-256 is one of OurKeys, so HomeViewModel's
 * statusesOf gives the installed apps our first digest) and Android's installer (the queue's backend inspects and installs
 * nothing, it answers as Android does once the package manager holds the new version).
 *
 * Ports:
 * https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/ComposeVideoRecordingTest.kt#ComposeVideoRecordingTest
 * https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#recordScreenRoboVideo
 * https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureForDevice
 * not ported from ComposeVideoRecordingTest: recordVideoWithDelay, recordVideoAsApng and recordVideoSettlesWithoutDelay
 * (the node-scoped and APNG variants; a screen recording in GIF is what the page shows), AnimatedBoxContent (the app is the content)
 * not ported from RoboVideoRecording.kt: recordRoboVideo, recordVideo, recordUntilSettled, saveAnimatedImage, scaledDimension,
 * idleMainLooperFor, RoboVideoRecorderScope, RoboVideoOptions (Roborazzi 1.79.0's own, called from its jar)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36])
class ListingScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var model: HomeViewModel

    // Each update's install waits on its gate, opened by the test once the package manager holds the new version.
    private val installGates = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    // The pictures the isolated decoder has answered, so a capture waits for every icon of an app not installed.
    private val decoded = AtomicInteger()

    // Only when asked (-Proborazzi.listing=true): skipped, never compared, in every other run. Then the phone as the guide leaves
    // it set up (installs allowed, notifications on), the decoder bound in-process, the installed apps, GitHub's answers, and Koin
    // with the app's module, its queue on the listing's backend.
    @Before
    fun startKoinOnce() {
        assumeTrue(System.getProperty("roborazzi.listing") == "true")
        val app = compose.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        // SafeImages keeps its binding for 20 s of real time after a picture, and PhoneIcons the icons it drew for the life of the
        // process; both let go, so each test binds its own decoder and draws every icon through it.
        listOf("bound", "connection").forEach { name ->
            com.yaz.store.core.security.SafeImages::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, null)
        }
        bindDecoder(app)
        (com.yaz.store.feature.home.PhoneIcons::class.java.getDeclaredField("memory").apply { isAccessible = true }.get(null) as android.util.LruCache<*, *>).evictAll()
        SUITE.filter { it.state != AppState.NOT_INSTALLED }.forEach { installOnPhone(it, it.installedName, it.installedCode) }
        SUITE.filter { it.state == AppState.UPDATE }.forEach { installGates[it.pkg] = CompletableDeferred() }
        FakeGitHub.open()
        startKoin {
            allowOverride(true)
            androidContext(app)
            modules(appModule, module { single { listingQueue(app) } })
        }
    }

    @After
    fun stopKoinAgain() {
        stopKoin()
        val strays = FakeGitHub.close()
        check(strays.isEmpty()) { "Asked outside the fixed answers: $strays" }
    }

    // The listing's six pictures, each at the phone's full size, in the order the brief numbers them.
    @Test
    @Config(qualifiers = PHONE)
    fun listing() {
        showApp()
        setTheme(ThemeMode.LIGHT)
        waitReady()
        captureForDevice("6")

        shown(hasContentDescription("Start")).performClick()
        settle(2_500)
        captureForDevice("1")

        shown(hasText(SMS.label)).performClick()
        waitFor(hasText(WHATS_NEW_TITLE))
        settle(1_500)
        captureForDevice("2")

        back(gone = hasText(WHATS_NEW_TITLE))
        setTheme(ThemeMode.DARK)
        // SMS's download held at 45 % before it starts.
        FakeGitHub.gate(SMS).set(SMS.size * 45 / 100)
        shown(hasText(UPDATE_ALL)).performClick()
        waitUntil("Dialer installing") { jobOf(DIALER)?.step == JobStep.INSTALLING }
        waitUntil("SMS at 45 %") { (jobOf(SMS)?.bytesDone ?: 0) >= SMS.size * 44 / 100 }
        settle(1_500)
        captureForDevice("3")

        release(DIALER)
        FakeGitHub.gate(SMS).set(Long.MAX_VALUE)
        release(SMS)
        waitUntil("every update installed") { everythingUpToDate() }
        setTheme(ThemeMode.LIGHT)
        settle(2_000)
        captureForDevice("4")

        tab(SETTINGS)
        setTheme(ThemeMode.DARK)
        settle(1_500)
        shown(hasText(APPEARANCE)).performClick()
        settle(1_500)
        captureForDevice("5")
    }

    // The demo, as ComposeVideoRecordingTest#recordVideoScreen records a screen: the clock paused and stepped by
    // recordScreenRoboVideo, each interaction through the rule's semantics, delay() between them. 360 x 800 (the same phone at
    // mdpi) at 10 fps keeps the GIF under 10 MB, as Frontr's.
    // https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/ComposeVideoRecordingTest.kt#recordVideoScreen
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#recordScreenRoboVideo
    @Test
    @Config(qualifiers = DEMO_PHONE)
    fun demo() {
        showApp()
        setTheme(ThemeMode.LIGHT)
        waitReady()
        FakeGitHub.gate(SMS).set(0)
        recordScreenRoboVideo(
            composeRule = compose,
            file = File("$IMAGES/demo.gif"),
            videoOptions = RoboVideoOptions(fps = DEMO_FPS),
            roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record)
        ) {
            delay(1_200)
            shown(hasContentDescription("Start")).performClick()
            delay(2_000)
            shown(hasText(SMS.label)).performClick()
            waitFrames(hasText(WHATS_NEW_TITLE))
            delay(1_600)
            back()
            delay(800)
            shown(hasText(UPDATE_ALL)).performClick()
            waitReal("Dialer installing") { jobOf(DIALER)?.step == JobStep.INSTALLING }
            delay(300)
            // SMS's download in steps a frame and a half apart; Dialer's install ends a third of the way.
            val steps = 14
            for (i in 1..steps) {
                val target = SMS.size * i / steps
                FakeGitHub.gate(SMS).set(if (i == steps) Long.MAX_VALUE else target)
                waitReal("SMS at $i of $steps") { (jobOf(SMS)?.bytesDone ?: 0) >= target - SMS.size / 100 || jobOf(SMS)?.step != JobStep.DOWNLOADING }
                if (i == 5) release(DIALER)
                delay(150)
            }
            waitReal("SMS installing") { jobOf(SMS)?.step == JobStep.INSTALLING }
            delay(500)
            release(SMS)
            var frames = 0
            while (!everythingUpToDate() && frames++ < 30) {
                waitReal("the queue's next step") { true }
                delay(1_000L / DEMO_FPS)
            }
            delay(1_500)
        }
    }

    // MainActivity's frame, as AppSurface draws it: the theme from the settings, the quiet glass look, the page's ground, then
    // StoreApp. dynamicColor off so the pictures do not depend on the machine's palette; inspection mode on as captureForDevice sets
    // it. HomeViewModel is made first in the activity's store, under the key StoreApp's viewModel() asks for, with the listing's
    // statusesOf.
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/ui/theme/AppSurface.kt#AppSurface
    // not ported: enableEdgeToEdge and its bar styles (Robolectric draws no system bar)
    private fun showApp() {
        val app = compose.activity.application
        val koin = GlobalContext.get()
        model = ViewModelProvider(compose.activity, viewModelFactory {
            initializer { HomeViewModel(app, koin.get(), koin.get(), koin.get(), koin.get(), statusesOf = { phoneStatuses(app, it) }) }
        })[HomeViewModel::class.java]
        compose.activity.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                val store: SettingsStore = GlobalContext.get().get()
                val settings by store.settings.collectAsState()
                val dark = when (settings.themeMode) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }
                AppTheme(darkTheme = dark, dynamicColor = false, pureBlack = settings.pureBlack, textScale = settings.textScale) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, settings.glass, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                            StoreApp()
                        }
                    }
                }
            }
        }
        // The clock held from the start, as recordVideo holds it (autoAdvance off): a running mark never keeps the rule from
        // idling; time moves only through settle.
        // https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#recordVideo
        compose.mainClock.autoAdvance = false
        settle(1_000)
    }

    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/feature/home/HomeViewModel.kt#refreshInstalled
    // Installed.statuses(app, entries), then each installed app whose signers Robolectric cannot give is read with our first digest
    // and its state taken again by Installed.stateOf and handOver, the app's own rules.
    private fun phoneStatuses(app: Application, entries: List<StoreEntry>): List<AppStatus> =
        Installed.statuses(app, entries).map { status ->
            val facts = status.installed
            if (facts == null || OurKeys.allOurs(facts.signers)) return@map status
            val ours = facts.copy(signers = setOf(OUR_DIGEST))
            status.copy(
                state = Installed.stateOf(status.entry, ours, Build.VERSION.SDK_INT, app.packageName),
                installed = ours,
                handOver = Installed.handOver(ours, app.packageName)
            )
        }

    // RoboVideoRecorderScope.delay without its captureFrame: the Compose clock and the main looper stepped together.
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#delay
    private fun settle(durationMillis: Long) {
        var remainingMillis = durationMillis
        while (remainingMillis > 0) {
            val stepMillis = minOf(STEP_MILLIS, remainingMillis)
            compose.mainClock.advanceTimeBy(stepMillis)
            ShadowLooper.idleMainLooper(stepMillis, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            remainingMillis -= stepMillis
        }
    }

    // A wait on what runs on IO threads in real time (the catalogue, the decoder, the queue): the clock stepped, a pause, the
    // check, and a failure rather than a hang after READ_TIMEOUT.
    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < until) { "Timed out waiting for $what" }
            settle(STEP_MILLIS)
            Thread.sleep(STEP_MILLIS)
        }
    }

    // Inside the recording: the same wait without moving the clock, only the main looper's tasks due now run, so no frame is
    // skipped while IO works; capped as waitUntil.
    private fun waitReal(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < until) { "Timed out waiting for $what" }
            ShadowLooper.idleMainLooper()
            Thread.sleep(5)
        }
        ShadowLooper.idleMainLooper()
    }

    // The catalogue read whole (every app, SMS's size), and every icon drawn: the installed ones from the package manager, the
    // others decoded by the isolated decoder; then a second of the clock for them to come in.
    private fun waitReady() {
        waitUntil("the catalogue") {
            val state = model.state.value
            state.loaded && !state.loading && state.apps.size == SUITE.size &&
                state.details.keys.any { it.startsWith("${SMS.repo}/") }
        }
        val drawnByDecoder = SUITE.count { it.state == AppState.NOT_INSTALLED }
        waitUntil("the icons") { decoded.get() >= drawnByDecoder }
        settle(1_000)
    }

    // The app's own setting, as Settings > Appearance writes it.
    private fun setTheme(mode: ThemeMode) {
        GlobalContext.get().get<SettingsStore>().update { it.copy(themeMode = mode) }
        settle(500)
    }

    private fun jobOf(app: FixtureApp): InstallJob? = GlobalContext.get().get<InstallQueue>().jobs.value.firstOrNull { it.entry.packageName == app.pkg }

    private fun everythingUpToDate(): Boolean {
        val state = model.state.value
        return state.jobs.none { it.step.active } && state.apps.none { it.state == AppState.UPDATE }
    }

    // Android's side of an update: the package manager holds the new version, then the install answers Done.
    private fun release(app: FixtureApp) {
        installOnPhone(app, RELEASE_NAME, RELEASE_CODE)
        installGates.getValue(app.pkg).complete(Unit)
    }

    // An app on the phone as the package manager lists it: its version, Store as its installer of record (Android's
    // InstallSourceInfo), its launcher icon from its repo's fastlane icon.png (Launcher, which has none yet, from its icon's render).
    private fun installOnPhone(app: FixtureApp, versionName: String, versionCode: Long) {
        val context = compose.activity.application
        val info = PackageInfo().apply {
            packageName = app.pkg
            this.versionName = versionName
            longVersionCode = versionCode
            applicationInfo = ApplicationInfo().apply {
                packageName = app.pkg
                nonLocalizedLabel = app.label
                enabled = true
            }
        }
        val pm = shadowOf(context.packageManager)
        pm.installPackage(info)
        pm.setInstallSourceInfo(app.pkg, context.packageName, context.packageName)
        pm.setApplicationIcon(app.pkg, BitmapDrawable(context.resources, BitmapFactory.decodeByteArray(icon(app), 0, icon(app).size)))
    }

    // The isolated decoder, bound in this process. Robolectric's pipes are temporary files and its Parcel hands over the same
    // FileDescriptor instead of a copy, so DecoderService's own binder cannot answer here: its reply is closed before SafeImages reads
    // it and its input is closed twice. This binder answers DECODE as DecoderService.decode does, the same steps and the same reply
    // (width, height, the ARGB pixels), the input read once the writer has put the whole picture in, the reply a file of its own.
    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/core/security/DecoderService.kt#decode
    // not ported: DECODE_FRAMES, DECODE_HDR and the region calls (Home and the page ask DECODE only), the isolated process
    private fun bindDecoder(app: Application) {
        // Robolectric's native graphics look up their NIO classes (JniConstants) at the first buffer copy; done first on an IO
        // thread, the lookup fails and aborts the JVM. One copy here, on the test's main thread.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsFromBuffer(ByteBuffer.wrap(ByteArray(4)))
        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != DecoderService.DECODE) return super.onTransact(code, data, reply, flags)
                data.enforceInterface(DecoderService.DESCRIPTOR)
                val input = data.readFileDescriptor()
                val maxSide = data.readInt()
                val output = input?.let { runCatching { decode(app, it, maxSide) }.getOrNull() }
                if (reply != null) {
                    if (output == null) {
                        reply.writeInt(0)
                    } else {
                        reply.writeInt(1)
                        reply.writeFileDescriptor(output.fileDescriptor)
                    }
                }
                decoded.incrementAndGet()
                return true
            }
        }
        shadowOf(app).setBindServiceCallsOnServiceConnectedDirectly(true)
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, DecoderService::class.java), binder)
    }

    // DecoderService.decode: the bytes, only a picture, decoded by ImageDecoder in software at most maxSide on its longest side, as
    // ARGB_8888, then its width, height and pixels (writePixels), here into a file the reply opens.
    private fun decode(app: Application, input: ParcelFileDescriptor, maxSide: Int): ParcelFileDescriptor? {
        val bytes = read(input) ?: return null
        if (MediaCheck.kind(bytes) != MediaCheck.Kind.IMAGE) return null
        val side = maxSide.coerceIn(DecoderService.MIN_SIDE, DecoderService.MAX_SIDE)
        val decodedPicture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1f, side.toFloat() / maxOf(w, h))
            if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
        val bitmap = if (decodedPicture.config == Bitmap.Config.ARGB_8888) decodedPicture else decodedPicture.copy(Bitmap.Config.ARGB_8888, false)
        val file = File.createTempFile("decoded", ".bin", app.cacheDir)
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(bitmap.width)
            out.writeInt(bitmap.height)
            val pixels = ByteBuffer.allocate(bitmap.byteCount)
            bitmap.copyPixelsToBuffer(pixels)
            out.write(pixels.array())
        }
        bitmap.recycle()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    // DecoderService.read, without closing the input (SafeImages closes its end) and reading on until the picture's last chunk has
    // come: a PNG ends with IEND (https://www.w3.org/TR/png-3/#11IEND), the only kind the suite's icons are. Capped as every wait.
    private fun read(input: ParcelFileDescriptor): ByteArray? {
        val stream = java.io.FileInputStream(input.fileDescriptor)
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
        while (!out.toByteArray().endsWith(PNG_END)) {
            if (System.nanoTime() > until) return null
            val n = stream.read(buffer)
            if (n < 0) Thread.sleep(2) else out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun ByteArray.endsWith(tail: ByteArray): Boolean = size >= tail.size && tail.indices.all { this[size - tail.size + it] == tail[it] }

    // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/di/AppModule.kt#appModule
    // The queue's single as appModule builds it, its backend the listing's.
    private fun listingQueue(app: Application) = InstallQueue(
        ListingBackend(app, GlobalContext.get().get()),
        File(app.cacheDir, DOWNLOADS),
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        ownPackage = BuildConfig.APPLICATION_ID,
        onQueued = { InstallService.onQueued(app) }
    )

    /**
     * The queue's phone and network for the listing. The sums and the download go through ReleaseNet as StoreBackend sends them (so the
     * download's progress and the sum check are the app's); the inspector's reading and Android's installer are stood in for: the
     * reading is the release's own package, version and our first digest, and the install answers Done once the test has put the new
     * version in the package manager.
     * https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#download
     * not ported: StoreBackend's network rule (getAutoUpdateJobNetworkTypePref, metered: any network here), inspectLock (one fake
     * reading), throwIfAppInstallationNotAllowed (installs allowed)
     */
    private inner class ListingBackend(private val app: Application, private val net: ReleaseNet) : InstallBackend {
        override val sdk: Int get() = Build.VERSION.SDK_INT

        override fun sums(repo: String, tag: String): String = net.getJson(ReleaseNet.downloadUrl(repo, tag, "SHA256SUMS.txt"))

        override fun download(repo: String, tag: String, apkName: String, into: File, onProgress: (done: Long, total: Long) -> Unit, beforeRead: () -> Unit) =
            net.download(ReleaseNet.downloadUrl(repo, tag, apkName), into, onProgress, beforeRead)

        override suspend fun inspect(file: File): ApkInfo? {
            val fixture = SUITE.firstOrNull { "${it.pkg}.apk" == file.name } ?: return null
            return ApkInfo(
                packageName = fixture.pkg, versionCode = RELEASE_CODE, versionName = RELEASE_NAME, splitName = null,
                isFeatureSplit = false, configForSplit = null, isSplitRequired = false, minSdk = MIN_SDK, permissions = emptyList(),
                abis = emptyList(), verified = true, signers = listOf(OUR_DIGEST), label = fixture.label
            )
        }

        override fun installedSigners(packageName: String): Set<String>? = Installed.read(app, packageName)?.let { setOf(OUR_DIGEST) }

        override suspend fun install(request: InstallRequest, onState: (InstallState) -> Unit): InstallState {
            onState(InstallState.Working)
            installGates.getValue(request.packageName).await()
            return InstallState.Done(request.packageName)
        }

        override fun cancelInstall() = Unit
    }

    // As captureForDevice takes its picture, the device already set (the test's qualifiers) and the content shown; the whole
    // screen, every window, at full size, recorded whatever the Roborazzi task.
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureForDevice
    // not ported: extractSpecs and setQualifiers (the @Config qualifiers do it), DeviceConfigurationOverride's DarkMode (the app's
    // own theme setting), the accessibility check (the screens' own tests run it where they are compared)
    private fun captureForDevice(screenshotName: String) {
        settle(STEP_MILLIS)
        captureScreenRoboImage("$IMAGES/phoneScreenshots/$screenshotName.png", roborazziOptions = listingOptions)
    }

    private val listingOptions = RoborazziOptions(
        taskType = RoborazziTaskType.Record,
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 1.0)
    )

    // The first node matching that lies whole on the screen: the pager keeps Settings composed beside Apps.
    private fun shown(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val node = onScreen(matcher).firstOrNull() ?: error("Nothing on screen matches ${matcher.description}")
        return compose.onNode(SemanticsMatcher("node ${node.id}") { it.id == node.id }, useUnmergedTree = true)
    }

    private fun onScreen(matcher: SemanticsMatcher): List<SemanticsNode> {
        val view = compose.activity.window.decorView
        return compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().filter {
            val at = it.boundsInWindow
            at.width > 0 && at.left >= 0 && at.right <= view.width && at.top >= 0 && at.bottom <= view.height
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        waitUntil(matcher.description) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    // Inside the recording: frames go on while the page comes (capped, so a slow read never runs the GIF long).
    private fun RoboVideoRecorderScope.waitFrames(matcher: SemanticsMatcher) {
        var frames = 0
        while (compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() && frames++ < 30) delay(1_000L / DEMO_FPS)
    }

    // A dock place by a touch on it (FloatingDock's clickable Box, role Tab, its Icon labelled), as a finger opens it.
    private fun tab(label: String) {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasAnyDescendant(hasContentDescription(label)),
            useUnmergedTree = true
        ).performClick()
        settle(STEP_MILLIS)
    }

    // Back, then the clock stepped until the page left is gone from the tree ([gone], one of its texts): its pop transition runs
    // over Home. Capped at BACK_MILLIS; null steps once, as the demo's frames run on.
    private fun back(gone: SemanticsMatcher? = null) {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        var waitedMillis = 0L
        do {
            settle(STEP_MILLIS)
            waitedMillis += STEP_MILLIS
        } while (gone != null && waitedMillis < BACK_MILLIS &&
            compose.onAllNodes(gone, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    /** One app of the suite: its repo, package and name, its words from its repo, its state on the phone, its APK's size. */
    class FixtureApp(
        val repo: String,
        val pkg: String,
        val label: String,
        val words: String?,
        val icon: String,
        val state: AppState,
        val size: Long,
        val installedName: String = RELEASE_NAME,
        val installedCode: Long = RELEASE_CODE,
        /** GitHub's API answers the release's date and sizes; false: its limit is reached for this one. */
        val sized: Boolean = true
    ) {
        val apk: String get() = "$repo-$RELEASE_NAME.apk"

        // The APK's bytes, the same at each read, and their SHA-256 for the release's sums.
        fun byteAt(index: Long): Byte = ((index * 2_654_435_761L) ushr 13).toByte()

        val sha256: String by lazy {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var at = 0L
            while (at < size) {
                val n = minOf(buffer.size.toLong(), size - at).toInt()
                for (k in 0 until n) buffer[k] = byteAt(at + k)
                digest.update(buffer, 0, n)
                at += n
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private fun icon(app: FixtureApp): ByteArray = FakeGitHub.resource(app.icon)

    /**
     * GitHub as ReleaseNet reads it, for the fixed suite: each address of ReleaseNet's allow-list (startAllowed) answered as GitHub
     * answers it, the latest release by its 302, a missing file by its 404, the API's limit by its 403. Installed once per JVM
     * (java.net.URL takes one factory), its answers read from the open test.
     * https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/net/ReleaseNet.kt#ReleaseNet
     */
    private object FakeGitHub {
        private val strays = ConcurrentLinkedQueue<String>()
        private val gates = ConcurrentHashMap<String, AtomicLong>()
        @Volatile private var opened = false

        fun open() {
            strays.clear()
            gates.clear()
            opened = true
            synchronized(URL::class.java) {
                if (System.getProperty(FACTORY_SET) == null) {
                    URL.setURLStreamHandlerFactory { protocol -> if (protocol == "https" || protocol == "http") Handler else null }
                    System.setProperty(FACTORY_SET, "true")
                }
            }
        }

        fun close(): List<String> {
            opened = false
            return strays.toList()
        }

        /** How many bytes of [app]'s APK may be served now; no limit unless a test sets one. */
        fun gate(app: FixtureApp): AtomicLong = gates.getOrPut(app.apk) { AtomicLong(Long.MAX_VALUE) }

        fun resource(name: String): ByteArray =
            ListingScreenshotTest::class.java.getResourceAsStream("/listing/$name.png")?.use { it.readBytes() } ?: error("no icon $name")

        private object Handler : URLStreamHandler() {
            override fun openConnection(u: URL) = Answer(u)
        }

        class Reply(val code: Int, val headers: Map<String, String> = emptyMap(), val length: Long = -1, val body: () -> InputStream? = { null })

        private class Answer(url: URL) : HttpURLConnection(url) {
            private var reply: Reply? = null
            private fun reply(): Reply = reply ?: answer(url, requestMethod).also { reply = it }
            override fun connect() { reply() }
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode(): Int = reply().code
            override fun getHeaderField(name: String?): String? = reply().headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            override fun getContentLengthLong(): Long = reply().length
            override fun getInputStream(): InputStream {
                val r = reply()
                if (r.code !in 200..299) throw FileNotFoundException(url.toString())
                return r.body() ?: throw IOException("no body")
            }
        }

        private fun text(body: String, etag: String? = null): Reply {
            val bytes = body.toByteArray()
            return Reply(200, listOfNotNull(etag?.let { "ETag" to it }).toMap(), bytes.size.toLong()) { bytes.inputStream() }
        }

        private fun bytes(body: ByteArray): Reply = Reply(200, emptyMap(), body.size.toLong()) { body.inputStream() }

        private val missing = Reply(404)

        // Every address the app asks, by host and path; anything else is a stray, answered 404 and failed at the end.
        fun answer(url: URL, method: String): Reply {
            val address = url.toString()
            if (!opened || url.protocol != "https") return stray(address)
            val parts = url.path.split('/')
            fun app(repo: String) = SUITE.firstOrNull { it.repo == repo }
            return when (url.host) {
                "api.github.com" -> when {
                    address == ReleaseNet.repoListUrl() -> text(repoList(), etag = "\"listing\"")
                    parts.size == 7 && parts[1] == "repos" && parts[2] == ReleaseNet.OWNER && parts[6] == TAG -> {
                        val fixture = app(parts[3]) ?: return stray(address)
                        if (fixture.sized) text(details(fixture))
                        else Reply(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "1796299200"))
                    }
                    else -> stray(address)
                }
                "github.com" -> {
                    val fixture = parts.getOrNull(2)?.let(::app) ?: return stray(address)
                    when {
                        address == ReleaseNet.latestSumsUrl(fixture.repo) && method == "HEAD" ->
                            Reply(302, mapOf("Location" to ReleaseNet.downloadUrl(fixture.repo, TAG, ReleaseNet.SUMS_FILE)))
                        address == ReleaseNet.downloadUrl(fixture.repo, TAG, "app.json") -> text(appJson(fixture))
                        address == ReleaseNet.downloadUrl(fixture.repo, TAG, "icon.png") -> missing
                        address == ReleaseNet.downloadUrl(fixture.repo, TAG, ReleaseNet.SUMS_FILE) -> text("${fixture.sha256}  ./${fixture.apk}\n")
                        address == ReleaseNet.downloadUrl(fixture.repo, TAG, fixture.apk) -> Reply(200, emptyMap(), fixture.size) { Paced(fixture, gate(fixture)) }
                        address == ReleaseNet.repoDescriptionUrl(fixture.repo, "en-US") -> fixture.words?.let { text("$it\n", etag = "\"words-${fixture.repo}\"") } ?: missing
                        address == ReleaseNet.repoIconUrl(fixture.repo) -> if (fixture.state == AppState.NOT_INSTALLED) bytes(resource(fixture.icon)) else missing
                        address == ReleaseNet.repoLayersUrl(fixture.repo) -> missing
                        else -> stray(address)
                    }
                }
                "raw.githubusercontent.com" -> {
                    val fixture = parts.getOrNull(2)?.let(::app) ?: return stray(address)
                    if (address == ReleaseNet.releaseNotesUrl(fixture.repo, TAG, "en-US", RELEASE_CODE)) {
                        if (fixture == SMS) text(SMS_NOTES) else missing
                    } else stray(address)
                }
                else -> stray(address)
            }
        }

        private fun stray(address: String): Reply {
            strays.add(address)
            return missing
        }

        private fun repoList(): String = SUITE.joinToString(",", "[", "]") {
            "{\"name\":\"${it.repo}\",\"archived\":false,\"fork\":false,\"owner\":{\"login\":\"${ReleaseNet.OWNER}\"},\"description\":null}"
        }

        // app.json as the shared CI wrote it until 2026-11-01 (Catalog's AppJsonDto): the words come from the repo.
        private fun appJson(app: FixtureApp): String =
            "{\"package\":\"${app.pkg}\",\"versionCode\":$RELEASE_CODE,\"versionName\":\"$RELEASE_NAME\",\"label\":\"${app.label}\"," +
                "\"minSdk\":$MIN_SDK,\"apks\":[\"${app.apk}\"]}"

        // GitHub's get a release by tag name, the fields Catalog reads.
        private fun details(app: FixtureApp): String =
            "{\"tag_name\":\"$TAG\",\"published_at\":\"$PUBLISHED\",\"assets\":[{\"name\":\"${app.apk}\",\"size\":${app.size}}," +
                "{\"name\":\"${ReleaseNet.SUMS_FILE}\",\"size\":${app.apk.length + 67}}]}"

        // The APK's bytes served as the network gives them, held at the gate the test sets; a read held past READ_TIMEOUT fails as a
        // lost network does, never hangs.
        private class Paced(private val app: FixtureApp, private val gate: AtomicLong) : InputStream() {
            private var position = 0L

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (position >= app.size) return -1
                val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
                while (gate.get() <= position) {
                    if (System.nanoTime() > until) throw IOException("held too long")
                    Thread.sleep(2)
                }
                val n = minOf(len.toLong(), app.size - position, gate.get() - position).toInt()
                for (k in 0 until n) b[off + k] = app.byteAt(position + k)
                position += n
                return n
            }
        }
    }

    private companion object {
        // 1080 x 2400 for the listing; the same phone at mdpi, 360 x 800, for the demo.
        const val PHONE = "w360dp-h800dp-xxhdpi"
        const val DEMO_PHONE = "w360dp-h800dp-mdpi"
        const val DEMO_FPS = 10
        const val IMAGES = "../fastlane/metadata/android/en-US/images"
        const val READ_TIMEOUT = 60_000L
        const val STEP_MILLIS = 50L
        const val BACK_MILLIS = 3_000L
        const val FACTORY_SET = "store.listing.urlFactory"

        // A PNG's last chunk: its length 0, "IEND", its CRC (https://www.w3.org/TR/png-3/#11IEND).
        val PNG_END = byteArrayOf(0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())

        // The calendar version of the suite's release (Suite U17), its tag and date.
        const val RELEASE_NAME = "2026.12.0"
        const val RELEASE_CODE = 20261200L
        const val TAG = "v$RELEASE_NAME"
        const val PUBLISHED = "2026-12-03T09:00:00Z"
        const val MIN_SDK = 31

        // The words on screen the test taps or waits for (res/values/strings.xml).
        const val WHATS_NEW_TITLE = "What's new"
        const val UPDATE_ALL = "Update all"
        const val SETTINGS = "Settings"
        const val APPEARANCE = "Appearance"

        // Our first pinned digest (the YAZ apps' key), the one the installed apps are read with.
        val OUR_DIGEST: String = OurKeys.DIGESTS.first()

        // The words of each app are its repo's fastlane short_description.txt as it stands (null: the repo has none yet).
        val SMS = FixtureApp("SMS", "com.yaz.sms", "SMS", null, "sms", AppState.UPDATE, 28_311_552, "0.16.25", 77)
        val DIALER = FixtureApp("Dialer", "com.yaz.dialer", "Dialer", "Calls and history", "dialer", AppState.UPDATE, 9_437_184, "0.15.14", 62, sized = false)
        val SUITE = listOf(
            FixtureApp("Store", "com.yaz.store", "Store", "Installs and updates our apps", "store", AppState.UP_TO_DATE, 12_582_912),
            DIALER,
            SMS,
            FixtureApp("Contacts", "com.yaz.contacts", "Contacts", "People and cards", "contacts", AppState.UP_TO_DATE, 10_485_760),
            FixtureApp("Calculator", "com.yaz.calculator", "Calculator", null, "calculator", AppState.UP_TO_DATE, 8_388_608),
            FixtureApp("Keyboard", "com.yaz.keyboard", "Keyboard", "Customizable open-source keyboard", "keyboard", AppState.UP_TO_DATE, 15_728_640),
            FixtureApp("Language", "com.yaz.language", "Language", "Speech and translation", "language", AppState.NOT_INSTALLED, 31_457_280),
            FixtureApp("Notes", "com.yaz.notes", "Notes", null, "notes", AppState.NOT_INSTALLED, 7_340_032),
            FixtureApp("Launcher", "com.yaz.launcher", "Launcher", null, "launcher", AppState.UP_TO_DATE, 6_291_456),
            FixtureApp("MTGA", "com.mtga.app", "MTGA", "X reader", "mtga", AppState.NOT_INSTALLED, 13_631_488),
            FixtureApp("LinkedOut", "com.linkedout.app", "LinkedOut", "LinkedIn reader", "linkedout", AppState.NOT_INSTALLED, 12_582_912),
            FixtureApp("Yid", "com.yid.app", "Yiḍ", "Bluesky reader", "yid", AppState.NOT_INSTALLED, 12_058_624),
            FixtureApp("Frontr", "com.frontr.app", "Frontr", "Reddit reader", "frontr", AppState.UP_TO_DATE, 11_534_336),
            FixtureApp("Mushaf", "org.mushaf.app", "Mushaf", null, "mushaf", AppState.NOT_INSTALLED, 47_185_920)
        )

        // SMS's What's new: the user-facing lines of its commits since its last release (its git log), as they read.
        const val SMS_NOTES = "Every setting at its most secure by default: screenshots blocked, picture messages on a tap, name, photo and " +
            "read receipts not sent, unknown media held, messages vanish after 4 weeks\n" +
            "Encrypted calls can run in the system WebView"
    }
}
