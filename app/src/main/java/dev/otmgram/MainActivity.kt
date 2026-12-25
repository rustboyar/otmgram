package dev.otmgram

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.core.AppClock
import dev.otmgram.data.FileRepository
import dev.otmgram.data.StickerRepository
import dev.otmgram.sync.Calls
import dev.otmgram.ui.AppRoot
import dev.otmgram.ui.CallOverlay
import dev.otmgram.ui.LocalCalls
import dev.otmgram.ui.chat.LocalStickers
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.incomingShare
import dev.otmgram.ui.isReplayed
import dev.otmgram.ui.isShare
import dev.otmgram.ui.media.LocalFileRepository
import dev.otmgram.ui.theme.AppAppearance
import dev.otmgram.ui.theme.setThemedContent
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var clock: AppClock

    @Inject
    lateinit var calls: Calls

    @Inject
    lateinit var appearance: AppAppearance

    @Inject
    lateinit var stickers: StickerRepository

    @Inject
    lateinit var files: FileRepository

    /** Cold and warm launches both wait for folder validation in the navigation host. */
    internal var pendingChatId by mutableStateOf<Long?>(null)
        private set

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_CALL) calls.minimize(false)
        val chatId = requestedChat(intent)
        if (chatId != 0L) {
            setIntent(intent)
            pendingChatId = chatId
        }
    }

    /** The chat an intent asks for, if the app itself built it; another app's request is not followed. */
    private fun requestedChat(intent: Intent): Long = if (LaunchKey.signed(this, intent)) intent.getLongExtra(EXTRA_OPEN_CHAT, 0) else 0L

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(EXTRA_OPEN_CHAT, pendingChatId ?: 0L)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == ACTION_CALL) calls.minimize(false)
        // Restoring after the process was stopped keeps the share; a fresh start from Recents must not offer it again.
        val replayed = savedInstanceState == null && intent.isReplayed()
        val share = if (replayed) null else incomingShare(intent)
        // Say so once, rather than opening the chat list as if nothing had been shared.
        if (share == null && intent.isShare() && !replayed && savedInstanceState == null) {
            Toast.makeText(this, R.string.share_rejected, Toast.LENGTH_LONG).show()
        }
        if (share == null) {
            val chatId = savedInstanceState?.getLong(EXTRA_OPEN_CHAT) ?: requestedChat(intent)
            pendingChatId = chatId.takeIf { it != 0L }
        }
        setThemedContent(appearance) {
            CompositionLocalProvider(
                LocalFileRepository provides files,
                LocalStickers provides stickers,
                LocalCalls provides calls,
                LocalClockFormat provides clock.format.collectAsStateWithLifecycle().value,
            ) {
                // Exposes test tags as view ids to UI Automator, for driving the app via adb.
                Box(Modifier.semantics { testTagsAsResourceId = true }) {
                    AppRoot(openChatId = pendingChatId, onChatHandled = { if (pendingChatId == it) pendingChatId = null }, share = share)
                    CallOverlay(calls)
                }
            }
        }
    }

    companion object {
        const val ACTION_CALL = "dev.otmgram.CALL"

        /** A chat to open at start, by id. Followed only on an intent signed with [LaunchKey]. */
        const val EXTRA_OPEN_CHAT = "dev.otmgram.extra.OPEN_CHAT"
    }
}
