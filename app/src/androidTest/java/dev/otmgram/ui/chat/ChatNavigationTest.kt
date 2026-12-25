package dev.otmgram.ui.chat

import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.widget.TextView
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.LaunchKey
import dev.otmgram.MainActivity
import dev.otmgram.R
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.data.Appearance
import dev.otmgram.sync.CallPhase
import dev.otmgram.ui.ChatRoute
import dev.otmgram.ui.ChatsRoute
import dev.otmgram.ui.IncomingShare
import dev.otmgram.ui.LocalCalls
import dev.otmgram.ui.chats.ConversationWidget
import dev.otmgram.ui.media.FullVideo
import dev.otmgram.ui.media.LocalFileRepository
import dev.otmgram.ui.media.ViewerContent
import dev.otmgram.ui.theme.OtmgramTheme
import dev.otmgram.ui.theme.Palette
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test

class ChatNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchPaperAndSystemBarsFollowTheSavedAppearance() {
        val activity = compose.activity
        val appearance = activity.appearance
        compose.waitUntil(5000L) { appearance.mode.value != null }
        val original = checkNotNull(appearance.mode.value)
        val systemDark = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        fun checkMode(mode: Appearance, dark: Boolean) {
            runBlocking { appearance.set(mode) }
            compose.waitUntil(5000L) {
                appearance.mode.value == mode && compose.runOnUiThread {
                    val window = activity.window
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    val matches = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        activity.getColor(R.color.launch_paper) == Palette(dark).Paper.toArgb()
                    matches && bars.isAppearanceLightStatusBars == !dark && bars.isAppearanceLightNavigationBars == !dark
                }
            }
        }

        try {
            checkMode(Appearance.Day, false)
            checkMode(Appearance.Evening, true)
            checkMode(Appearance.System, systemDark)
        } finally {
            runBlocking { appearance.set(original) }
        }
    }

    companion object {
        // The real activity and chat view model use TDLib. Run only on a disposable emulator.
        @JvmStatic
        @BeforeClass
        fun requireTestEmulator() {
            assumeTrue(InstrumentationRegistry.getArguments().getString("virtualDevices") == "yes" && Build.HARDWARE.startsWith("ranchu"))
        }
    }

    @Test
    fun selectingInterceptsDocumentAndReactionTaps() {
        val activity = compose.activity
        val message = MessageItem(
            id = 1, isOutgoing = false, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
            text = "", media = MessageMedia.Document(1, "Notes.pdf", 1200, "application/pdf"), isMediaPlaceholder = false,
            date = 0, isEdited = false, status = null, reactions = listOf(ReactionChip("🔥", "🔥", 1, false)),
        )
        var toggles = 0
        compose.runOnUiThread {
            activity.setContent {
                CompositionLocalProvider(LocalFileRepository provides activity.files) {
                    OtmgramTheme {
                        MessageBubble(
                            message, audio = { null }, onClick = { error("Opened menu") }, onLongClick = {},
                            onReactionClick = { error("Reacted") }, onOpenMedia = { error("Opened media") }, onPlayVoice = VoiceActions.None,
                            onVideoNoteSound = {}, selecting = true, onToggleSelected = { toggles++ },
                        )
                    }
                }
            }
        }
        for (tag in listOf("document", "reaction-🔥")) {
            compose.onNodeWithTag(tag).assertDoesNotExist()
            compose.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals(2, toggles) }
    }

    @Test
    fun selectChatFromList() = openChat(ChatRoute(1234L))

    @Test
    fun openChatWithViewerAction() = openChat(ChatRoute(1234L, 99L, "reply"))

    @Test
    fun choosingAnotherChatKeepsTheShareUntilSend() {
        openChat(ChatRoute(1234L), IncomingShare("Review this", emptyList()))
        repeat(2) { index ->
            compose.onNodeWithTag("sharedText").assertTextContains("Review this")
            compose.onNodeWithText("Change chat").performClick()
            if (index == 0) compose.onNodeWithText("Test chat").performClick()
        }
        compose.onNodeWithText("Test chat").assertExists()
    }

    @Test
    fun localVideoCanRetryAfterAnUnreadableFileWithoutStreaming() {
        val activity = compose.activity
        val file = OutgoingFiles(activity).newFile("mp4")
        file.writeText("bad video")
        try {
            compose.runOnUiThread {
                activity.setContent {
                    CompositionLocalProvider(LocalFileRepository provides activity.files) {
                        OtmgramTheme {
                            FullVideo(
                                ViewerContent.Video(7, null, null, file.path),
                                videoSource = { error("Local video must not stream") },
                                download = { error("Local video must not download") },
                            )
                        }
                    }
                }
            }
            compose.waitUntil(15000) { compose.onAllNodesWithTag("retryVideo").fetchSemanticsNodes().isNotEmpty() }
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            assets.open("portrait.mp4").use { input -> file.outputStream().use { input.copyTo(it) } }
            compose.onNodeWithTag("retryVideo").performClick()
            compose.waitUntil(15000) {
                compose.onAllNodesWithTag("viewerVideo").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithTag("videoProgress").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("retryVideo").assertDoesNotExist()
        } finally {
            file.delete()
        }
    }

    @Test
    fun widgetRestoresItsTitleAndHandlesANewChatIntent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = compose.activity
        val tile = 903841
        fun label(): String = (ConversationWidget.restoredViews(activity, tile).apply(activity, null) as TextView).text.toString()
        assertTrue(runBlocking { ConversationWidget.configure(activity, tile, 1234L, "Hiking group") })
        compose.runOnUiThread {
            try {
                assertEquals("Hiking group", label())
                // Another app's request for a chat is not followed; the app's own, signed one is.
                instrumentation.callActivityOnNewIntent(activity, Intent(activity.intent).putExtra(MainActivity.EXTRA_OPEN_CHAT, -78L))
                assertNull(activity.pendingChatId)
                val own = LaunchKey.sign(activity, Intent(activity.intent).putExtra(MainActivity.EXTRA_OPEN_CHAT, -77L))
                instrumentation.callActivityOnNewIntent(activity, own)
                assertEquals(-77L, activity.pendingChatId)
            } finally {
                ConversationWidget().onDeleted(activity, intArrayOf(tile))
            }
            assertEquals(activity.getString(R.string.widget_empty), label())
        }
    }

    @Test
    fun chatHeaderOpensBookmarksWithoutStartingSearch() {
        openChat(ChatRoute(1234L))
        compose.onNodeWithTag("bookmarks").performClick()
        compose.onNodeWithText("No bookmarks in this chat").assertExists()
        compose.onNodeWithTag("query").assertDoesNotExist()
    }

    @Test
    fun chatViewModelRestoresTheDraftAndProtectsItFromFailedShareIntake() {
        lateinit var model: ChatViewModel
        openChat(ChatRoute(1234L)) { model = it }
        val target = MessageItem(
            id = 42, isOutgoing = false, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
            text = "Question", media = null, isMediaPlaceholder = false, date = 0, isEdited = false, status = null, reactions = emptyList(),
        )
        compose.runOnIdle {
            assertEquals(1234L, model.chatId)
            model.type("Private draft")
            model.edit(target.copy(id = 43, text = "Old message", isOutgoing = true))
            model.type("Edited message")
            model.search.open()
            model.selection.start(target)
            model.reply(target)
            assertFalse(model.search.isOpen)
            assertFalse(model.selection.isActive)
            assertEquals("Private draft", model.composer.text)
            assertEquals(42L, model.composer.replyId)
            model.reviewShare(IncomingShare("Shared", listOf("content://missing.example/item".toUri())))
        }
        compose.waitUntil(5000L) { model.shareFailed }
        compose.runOnIdle {
            assertEquals(0, model.copyingItem)
            assertNull(model.outgoing.draft)
            assertEquals("Private draft", model.composer.text)
            assertEquals(42L, model.composer.replyId)
            model.composer.cancel()
            model.type("")
        }
    }

    @Test
    fun callsKeepsOneConfirmationAndIgnoresStaleControlsWithoutDialing() {
        val calls = compose.activity.calls
        compose.runOnIdle {
            assertNull(calls.state.value)
            try {
                calls.offer(1L, "First", video = false)
                val first = checkNotNull(calls.state.value)
                assertEquals(CallPhase.Confirm, first.phase)
                calls.offer(2L, "Second", video = false)
                calls.minimize(true)
                assertSame(first, calls.state.value)
                calls.end()
                assertNull(calls.state.value)
                calls.offer(2L, "Second", video = false)
                calls.controls(first.copy(muted = true))
                val second = checkNotNull(calls.state.value)
                assertEquals(2L, second.userId)
                assertFalse(second.muted)
                assertFalse(second.active)
            } finally {
                calls.end(discard = false, dismiss = true)
            }
        }
    }

    private fun openChat(route: ChatRoute, share: IncomingShare? = null, onReady: (ChatViewModel) -> Unit = {}) {
        compose.runOnUiThread {
            val activity = compose.activity
            activity.setContent {
                CompositionLocalProvider(LocalFileRepository provides activity.files, LocalStickers provides activity.stickers, LocalCalls provides activity.calls) {
                    OtmgramTheme {
                        val nav = rememberNavController()
                        NavHost(nav, startDestination = ChatsRoute) {
                            composable<ChatsRoute> {
                                Text("Test chat", Modifier.clickable { nav.navigate(route) })
                            }
                            composable<ChatRoute> { entry ->
                                val model = hiltViewModel<ChatViewModel>()
                                SideEffect { onReady(model) }
                                ChatScreen(
                                    viewModel = model,
                                    resultsHandle = entry.savedStateHandle,
                                    share = share,
                                    onShareSent = { error("Opening a chat must not consume the share") },
                                    onBack = nav::popBackStack,
                                    onOpenMedia = { _, _ -> },
                                    onRecordVideoNote = { _, _ -> },
                                    onOpenMap = { _, _ -> },
                                    onOpenEmbed = {},
                                    onOpenProfile = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Test chat").performClick()
        if (share == null) compose.onNodeWithTag("messages").assertExists()
    }
}
