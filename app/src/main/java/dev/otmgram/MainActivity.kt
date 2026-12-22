package dev.otmgram

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.core.AppClock
import dev.otmgram.data.Appearance
import dev.otmgram.data.FileRepository
import dev.otmgram.data.StickerRepository
import dev.otmgram.sync.Calls
import dev.otmgram.ui.AppRoot
import dev.otmgram.ui.CallOverlay
import dev.otmgram.ui.LocalCalls
import dev.otmgram.ui.chat.LocalStickers
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.incomingShare
import dev.otmgram.ui.media.LocalFileRepository
import dev.otmgram.ui.theme.OtmgramTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var clock: AppClock

    @Inject
    lateinit var calls: Calls

    @Inject
    lateinit var settings: dev.otmgram.data.AppSettings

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
        val chatId = intent.getLongExtra(EXTRA_OPEN_CHAT, 0)
        if (chatId != 0L) {
            setIntent(intent)
            pendingChatId = chatId
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(EXTRA_OPEN_CHAT, pendingChatId ?: 0L)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == ACTION_CALL) calls.minimize(false)
        // The user can override the system theme after the first frame.
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        val share = incomingShare(intent)
        if (share == null) {
            val chatId = savedInstanceState?.getLong(EXTRA_OPEN_CHAT) ?: intent.getLongExtra(EXTRA_OPEN_CHAT, 0)
            pendingChatId = chatId.takeIf { it != 0L }
        }
        setContent {
            CompositionLocalProvider(
                LocalFileRepository provides files,
                LocalStickers provides stickers,
                LocalCalls provides calls,
                LocalClockFormat provides clock.format.collectAsStateWithLifecycle().value,
            ) {
                val appearance = settings.appearance.collectAsStateWithLifecycle(Appearance.System).value
                val dark = appearance == Appearance.Evening || (appearance == Appearance.System && isSystemInDarkTheme())
                DisposableEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else bars
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                OtmgramTheme(dark) {
                    // Exposes test tags as view ids to UI Automator, for driving the app via adb.
                    Box(Modifier.semantics { testTagsAsResourceId = true }) {
                        AppRoot(openChatId = pendingChatId, onChatHandled = { if (pendingChatId == it) pendingChatId = null }, share = share)
                        CallOverlay(calls)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_CALL = "dev.otmgram.CALL"

        /** A chat to open at start, by id. */
        const val EXTRA_OPEN_CHAT = "dev.otmgram.extra.OPEN_CHAT"
    }
}
