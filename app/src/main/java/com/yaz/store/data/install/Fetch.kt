package com.yaz.store.data.install

// The steps that bring a release's APK to the point where it may be installed, taken out of InstallQueue.run so the queue and the door's
// staging (data/door/Staging) run the very same checks. Sources, as in InstallQueue and StoreChecks: the order of the update kit's
// Updates.stage (Modules shared/update: the sum of the exact APK first, then the file, then its sum, and only then the file opened), and
// GrapheneOS' App Store, which checks package, version and certificate digests of the downloaded file before the session is committed
// (https://github.com/GrapheneOS/AppStore, app/src/main/java/app/grapheneos/apps/core/InstallTask.kt, findPackage).
import android.content.pm.Checksum
import com.yaz.store.data.catalog.StoreEntry
import com.yaz.store.data.catalog.SumsDigest
import com.yaz.store.data.net.NetError
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job

/** A reason that stops an entry; its words are what the person reads. */
class Refused(val why: String) : Exception(why)

object Fetch {

    /**
     * Downloads [entry]'s APK into [file] and checks it: the sum, the isolated inspector's reading, the package, version, signers and
     * Android level (StoreChecks.refusal). Throws [Refused] with the reason, or NetError; a cancel stops the download at its next read.
     * [onChecking] runs when the download has ended. The file is left in place for the caller to keep or delete.
     * Returns the file's SHA-512 when it was checked against the release's SHA512SUMS.txt, else null.
     */
    @Suppress("DEPRECATION")
    suspend fun checked(backend: InstallBackend, entry: StoreEntry, file: File, onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }, onChecking: () -> Unit = {}): ByteArray? {
        val apkName = entry.apkName ?: throw Refused("No APK for this phone.")
        // 1. The sum of this exact APK, then the file, then the sum of the file. The sum is the strongest the release has (SumsDigest's
        // order), read as Catalog.fromApk reads its sums file:
        // https://github.com/213YaZ786/Store/blob/main/app/src/main/java/com/yaz/store/data/catalog/Catalog.kt#L550-L556
        var digest: SumsDigest? = null
        var sums = ""
        for (candidate in SumsDigest.entries) {
            sums = try {
                backend.sums(entry.repo, entry.tag, candidate)
            } catch (e: NetError) {
                if (e.kind == NetError.Kind.NOT_FOUND) continue
                throw e
            }
            digest = candidate
            break
        }
        if (digest == null) throw Refused(StoreChecks.SUM_MISSING)
        // Never weaker than the digest this app's APKs were checked with before (no downgrade).
        val strongest = backend.maybeGetStrongestSums(entry.repo)
        if (strongest != null && strongest.ordinal < digest.ordinal) throw Refused(StoreChecks.SUM_WEAKER)
        val expected = StoreChecks.expectedSum(sums, apkName, digest) ?: throw Refused(StoreChecks.SUM_MISSING)
        val self = currentCoroutineContext().job
        backend.download(entry.repo, entry.tag, apkName, file, onProgress = onProgress, beforeRead = { self.ensureActive() })
        self.ensureActive()
        onChecking()
        // The digest of the file by blocks, ReleaseNet.sha256's loop with the table's algorithm.
        val md = MessageDigest.getInstance(digest.algorithm)
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        val value = md.digest()
        if (value.joinToString("") { "%02x".format(it) } != expected) throw Refused(StoreChecks.SUM_WRONG)
        // 2. Only now is the file opened, by the kit's isolated inspector.
        val info = backend.inspect(file) ?: throw Refused(StoreChecks.UNREADABLE)
        StoreChecks.refusal(entry, info, backend.installedSigners(entry.packageName), backend.sdk)?.let { throw Refused(it) }
        // Checked: the digest is kept when it is the strongest this app has had, and a SHA-512 goes to Android with the session.
        if (strongest == null || digest.ordinal < strongest.ordinal) backend.setStrongestSums(entry.repo, digest)
        return if (digest.type == Checksum.TYPE_WHOLE_SHA512) value else null
    }
}
