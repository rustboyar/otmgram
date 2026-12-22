package dev.otmgram.ui.chat

import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.MainActivity
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.ui.ChatRoute
import dev.otmgram.ui.ChatsRoute
import dev.otmgram.ui.IncomingShare
import dev.otmgram.ui.LocalCalls
import dev.otmgram.ui.media.FullVideo
import dev.otmgram.ui.media.LocalFileRepository
import dev.otmgram.ui.media.ViewerContent
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test

class ChatNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    companion object {
        // The real activity and chat view model use TDLib. Run only on a disposable emulator.
        @JvmStatic
        @BeforeClass
        fun requireTestEmulator() {
            assumeTrue(InstrumentationRegistry.getArguments().getString("virtualDevices") == "yes" && Build.HARDWARE.startsWith("ranchu"))
        }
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

    private fun openChat(route: ChatRoute, share: IncomingShare? = null) {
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
                                ChatScreen(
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
