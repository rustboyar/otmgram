package dev.otmgram.ui.chat

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.otmgram.data.SendQuality
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SendPreviewTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cancellingMediaKeepsTheOriginalDraftForTheNextPreview() {
        val media = mutableStateOf(true)
        var sent: String? = null
        compose.setContent {
            OtmgramTheme {
                if (media.value) {
                    MediaPreviewScreen(
                        listOf(Uri.EMPTY), "Maya", SendQuality.HD, sizes = null, initialCaption = "Draft",
                        onSend = { text, _, _ -> sent = text }, onDismiss = { media.value = false },
                    )
                } else {
                    FilesPreviewScreen(
                        listOf(Uri.EMPTY), "Maya", initialCaption = "Draft",
                        onSend = { sent = it }, onDismiss = {},
                    )
                }
            }
        }
        compose.onNodeWithTag("caption").assertTextContains("Draft").performTextReplacement("Discard me")
        compose.onNodeWithTag("cancelSend").performClick()
        compose.onNodeWithTag("fileCaption").assertTextContains("Draft").performTextReplacement("Send me")
        assertNull(sent)
        compose.onNodeWithTag("sendFiles").performClick()
        assertEquals("Send me", sent)
    }
}
