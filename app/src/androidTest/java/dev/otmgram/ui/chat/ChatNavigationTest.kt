package dev.otmgram.ui.chat

import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.MainActivity
import dev.otmgram.ui.ChatRoute
import dev.otmgram.ui.ChatsRoute
import dev.otmgram.ui.LocalCalls
import dev.otmgram.ui.media.LocalFileRepository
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

    private fun openChat(route: ChatRoute) {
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
                                    share = null,
                                    onShareReviewed = {},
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
        compose.onNodeWithTag("messages").assertExists()
    }
}
