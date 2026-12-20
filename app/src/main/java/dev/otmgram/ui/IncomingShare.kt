package dev.otmgram.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.core.content.IntentCompat

/** Only content providers. Never accept file paths or re-share our own private files. */
data class IncomingShare(val text: String, val items: List<Uri>)

fun Context.incomingShare(intent: Intent): IncomingShare? {
    if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null
    val items = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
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
