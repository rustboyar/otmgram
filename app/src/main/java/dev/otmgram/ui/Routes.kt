package dev.otmgram.ui

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import kotlinx.serialization.Serializable

// The app's screens and their arguments, for navigation. As classes, a missing or renamed
// argument is a compile error rather than a crash; view models read theirs with toRoute().

@Serializable
data object ChatsRoute

@Serializable
data object SettingsRoute

@Serializable
data object FolderRoute

@Serializable
data class ChatRoute(
    val chatId: Long,
    /** A message to open the chat at, e.g. one found; 0 for none. */
    val messageId: Long = 0,
    val viewerAction: String? = null,
)

@Serializable
data class MediaRoute(val chatId: Long, val messageId: Long)

@Serializable
data class MapRoute(val chatId: Long, val messageId: Long)

@Serializable
data class VideoNoteRoute(val chatId: Long, val replyId: Long? = null)

// The back stack handle also contains route arguments, including ChatRoute.viewerAction.
// Returning to an existing chat must never read or overwrite that launch argument.
private const val MEDIA_RESULT = "chat.mediaResult"

internal fun SavedStateHandle.returnViewerAction(messageId: Long, action: String) {
    this[MEDIA_RESULT] = Bundle().apply {
        putLong("messageId", messageId)
        putString("action", action)
    }
}

internal suspend fun SavedStateHandle.collectViewerActions(onAction: (Long, String) -> Unit) {
    getStateFlow<Bundle?>(MEDIA_RESULT, null).collect { result ->
        if (result == null) return@collect
        this[MEDIA_RESULT] = null
        val action = result.getString("action") ?: return@collect
        val id = result.getLong("messageId")
        if (id != 0L) onAction(id, action)
    }
}

/** A person's profile ([userId]) or a group's ([chatId]): one of the two is set. */
@Serializable
data class ProfileRoute(val userId: Long = 0, val chatId: Long = 0)

/** A YouTube, Instagram or TikTok link, played in the app. */
@Serializable
data class EmbedRoute(val url: String)
