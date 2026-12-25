package dev.otmgram.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.core.content.IntentCompat

/** Only content providers. Never accept file paths or re-share our own private files. */
data class IncomingShare(val text: String, val items: List<Uri>)

/** True for a share another app sent, whether or not [incomingShare] accepts it. */
fun Intent.isShare(): Boolean = action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE

/** A closed app reopened from Recents is handed its last intent again, by then without its read grants. */
fun Intent.isReplayed(): Boolean = flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

/** Null for anything but a share, and for one the app must not read. */
fun Context.incomingShare(intent: Intent): IncomingShare? {
    if (!intent.isShare()) return null
    val items = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
        // Another app fills this list: it may hold nulls, whatever the declared type says.
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterIsInstance<Uri>()
    } else {
        listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
    }
    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
    if (items.isEmpty() && text.isBlank()) return null
    for (uri in items) {
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() || uri.authority?.substringAfterLast('@') == "$packageName.files") return null
        // Use the sender's explicit grant. The receiver may have broader access than the sender.
        val read = checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (read != PackageManager.PERMISSION_GRANTED) return null
    }
    return IncomingShare(text, items)
}
