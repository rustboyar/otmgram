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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_CALL) calls.minimize(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == ACTION_CALL) calls.minimize(false)
        // The user can override the system theme after the first frame.
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        // From a notification about one chat: that chat, over the chat list.
        val openChatId = intent.getLongExtra(EXTRA_OPEN_CHAT, 0).takeIf { it != 0L }
        val share = incomingShare(intent)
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
                        AppRoot(openChatId = if (share == null) openChatId else null, share = share)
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
