package dev.otmgram.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/** Only content providers. Never accept file paths or re-share our own private files. */
data class IncomingShare(val text: String, val items: List<Uri>, val visual: Boolean)

fun Context.incomingShare(intent: Intent): IncomingShare? {
    if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null
    val items = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    } else {
        listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
    }
    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
    if (items.isEmpty() && text.isBlank()) return null
    if (items.any { it.scheme != "content" || it.authority?.substringAfterLast('@') == "$packageName.files" }) return null
    return IncomingShare(
        text, items,
        items.all { uri ->
            val type = runCatching { contentResolver.getType(uri) }.getOrNull() ?: intent.type.orEmpty()
            type.startsWith("image/") || type.startsWith("video/")
        },
    )
}
