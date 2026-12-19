package dev.otmgram.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.otmgram.ui.theme.OtmgramTheme
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatBarsTest {
    @get:Rule
    val compose = createComposeRule()

    private val first = MessageItem(
        id = 1, isOutgoing = false, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
        text = "See you tomorrow?", media = null, isMediaPlaceholder = false, date = 0, isEdited = false, status = null, reactions = emptyList(),
    )

    @Test
    fun longPressOffersReplyOnlyForOneAllowedMessage() {
        val messages = listOf(first, first.copy(id = 2))
        val selection = ChatSelection({ id -> TdApi.MessageProperties().apply { canBeReplied = id == 1L } }, { messages })
        val rows = messages.map { ListRow.Message(it) }
        var replied: MessageItem? = null
        compose.setContent {
            OtmgramTheme {
                Column {
                    if (selection.isActive) SelectionBar(selection, rows, onReply = { replied = it }, onCopy = {})
                    messages.forEach { message ->
                        MessageBubble(
                            message, audio = { null }, onClick = {}, onLongClick = { selection.start(message) },
                            onReactionClick = {}, onOpenMedia = {}, onPlayVoice = VoiceActions.None, onVideoNoteSound = {},
                            selecting = selection.isActive, selected = message.id in selection.selected, onToggleSelected = { selection.toggle(message) },
                        )
                    }
                }
            }
        }
        val reply = compose.onNodeWithTag("replySelected")
        val one = compose.onNodeWithTag("message-1")
        val two = compose.onNodeWithTag("message-2")
        one.performTouchInput { longClick() }
        reply.assertIsDisplayed()
        two.performClick()
        reply.assertDoesNotExist()
        one.performClick()
        reply.assertDoesNotExist()
        two.performClick()
        one.performTouchInput { longClick() }
        reply.performClick()
        assertEquals(first, replied)
    }

    @Test
    fun stickerToggleAndAttachmentStayOutsideTheTextFieldWhileReplying() {
        val open = mutableStateOf(false)
        val focus = FocusRequester()
        var attached = false
        compose.setContent {
            OtmgramTheme {
                InputBar(
                    readText = { "A draft" }, onTextChange = {}, mentions = { emptyList() }, onMention = {},
                    composer = Composer.Reply(first), chatTitle = "Maya", stickersOpen = open.value,
                    onCancel = {}, onSend = {}, onSendLater = {}, onStickers = { open.value = !open.value },
                    onAttach = { attached = true }, onRecordVideoNote = {}, focus = focus,
                )
            }
        }
        val stickers = compose.onNodeWithTag("stickers")
        val attach = compose.onNodeWithTag("attach")
        val input = compose.onNodeWithTag("input").fetchSemanticsNode().boundsInRoot
        assertTrue(stickers.fetchSemanticsNode().boundsInRoot.right <= input.left)
        assertTrue(input.right <= attach.fetchSemanticsNode().boundsInRoot.left)
        stickers.performClick()
        assertTrue(open.value)
        compose.onNodeWithTag("cancelComposer").assertIsDisplayed()
        attach.performClick()
        assertTrue(attached)
    }
}
