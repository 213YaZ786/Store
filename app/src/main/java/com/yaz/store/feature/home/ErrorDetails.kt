package com.yaz.store.feature.home

// The details of an install that failed, copied at once by the row's "Copy details", as GrapheneOS' App Store's ErrorDialog copies its title
// and whole message with its neutral Copy button.
// Ported from GrapheneOS' App Store (MIT, https://github.com/GrapheneOS/AppStore), ui/ErrorDialog.kt:
// https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/ErrorDialog.kt#ErrorDialog
// Changes: no dialog (the row shows the plain line itself, ui-rules 2 and 4): only the neutral button's copy is kept. The source's message holds the
// line, then "Details:" and the system's text (Errors.kt, InstallErrorBase.message, appendDetailsPrefix); it is copied whole.
// Android 13 and later show their own confirmation of a copy (Android's clipboard guide, "Copy and paste"), so the short toast is for older Androids only.
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.core.content.getSystemService
import com.yaz.store.R

// not ported: onCreateDialog's MaterialAlertDialogBuilder, setTitle, setMessage and setPositiveButton (no dialog: the row draws the line)
// not ported: createArgs (the navigation arguments of the source's nav graph; the failed entry of the queue is the template's data)
// not ported: createPendingDialog (the source's PendingDialog action; InstallNotices has its own pending action)
// not ported: show (fragment.findNavController().navigate; nothing opens)
// not ported: createPendingIntent (NavDeepLinkBuilder to the error dialog; the notification of a failure opens Home, see InstallNotices)

// The source's ErrorTemplate: the title and the message of an error, made from a Context, and the technical text its message appends
// after appendDetailsPrefix (null when there is none).
class ErrorTemplate(val title: (Context) -> String, val message: (Context) -> String, val details: (Context) -> String? = { null })

// https://github.com/GrapheneOS/AppStore/blob/main/app/src/main/java/app/grapheneos/apps/ui/ErrorDialog.kt#ErrorDialog
// onCreateDialog's neutral button: setNeutralButton(R.string.btn_copy) { ClipData.newPlainText(title, message), setPrimaryClip(cd) }.
fun copyError(ctx: Context, template: ErrorTemplate) {
    val title = template.title(ctx)
    val shown = template.message(ctx)
    // appendDetailsPrefix: "\n\n", "Details:", then the system's text.
    val message = template.details(ctx)?.takeIf { it.isNotBlank() }?.let { "$title\n$shown\n\nDetails:\n$it" } ?: "$title\n$shown"
    val cd = ClipData.newPlainText(title, message)
    ctx.getSystemService<ClipboardManager>()?.setPrimaryClip(cd)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(ctx, R.string.copied, Toast.LENGTH_SHORT).show()
}
