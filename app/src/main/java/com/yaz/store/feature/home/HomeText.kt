package com.yaz.store.feature.home

// The words of Home that depend on state, read from strings.xml (Android's string resources and plurals,
// https://developer.android.com/guide/topics/resources/string-resource): what an entry of the queue is doing, and the one title of a list
// that could not be read. The sizes of a download come from android.text.format.Formatter.formatShortFileSize
// (https://developer.android.com/reference/android/text/format/Formatter#formatShortFileSize(android.content.Context,%20long)).
import android.content.Context
import android.text.format.Formatter
import com.yaz.store.R
import com.yaz.store.data.catalog.CatalogError
import com.yaz.store.data.install.InstallJob
import com.yaz.store.data.install.JobStep

/** What an entry of the queue is doing, in words. A failed one: its plain line alone, no prefix. */
fun jobText(context: Context, job: InstallJob): String = when (job.step) {
    JobStep.QUEUED -> context.getString(R.string.job_waiting)
    JobStep.DOWNLOADING ->
        if (job.bytesTotal > 0) {
            // As Google Play: "12 MB of 39 MB", the sizes in the phone's units.
            context.getString(
                R.string.job_downloading_size,
                Formatter.formatShortFileSize(context, job.bytesDone.coerceIn(0L, job.bytesTotal)),
                Formatter.formatShortFileSize(context, job.bytesTotal)
            )
        } else {
            context.getString(R.string.job_downloading, (job.progress * 100).toInt().coerceIn(0, 100))
        }
    JobStep.CHECKING -> context.getString(R.string.job_checking)
    JobStep.INSTALLING -> context.getString(R.string.job_installing)
    JobStep.CONFIRM -> context.getString(R.string.job_confirm)
    JobStep.DONE -> context.getString(R.string.job_done)
    JobStep.FAILED -> job.why ?: context.getString(R.string.job_failed_default)
}

/**
 * The one title of a list that could not be read, as Frontr's ErrorPanel shows a failure's headline: offline, or GitHub not answering
 * (its limit reached or its answer refused); no second sentence, no time.
 */
fun errorTitle(context: Context, error: CatalogError): String = context.getString(
    when (error) {
        CatalogError.Offline -> R.string.error_offline
        is CatalogError.RateLimited, CatalogError.Refused -> R.string.error_not_answering
    }
)
