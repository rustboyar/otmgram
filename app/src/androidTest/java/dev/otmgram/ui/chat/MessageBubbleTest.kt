package dev.otmgram.ui.chat

import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.core.AndroidStrings
import dev.otmgram.data.ChatHistory
import dev.otmgram.data.StickerKind
import dev.otmgram.ui.theme.OtmgramTheme
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Bubble states as the user sees them: delivery, failure, selection. */
@RunWith(AndroidJUnit4::class)
class MessageBubbleTest {

    @get:Rule
    val compose = createComposeRule()

    private fun item(status: MessageStatus? = MessageStatus.Sent, text: String = "see you all on saturday?") = MessageItem(
        id = 1, isOutgoing = status != null, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
        text = text, media = null, isMediaPlaceholder = false, date = 1_792_756_800, isEdited = false, status = status, reactions = emptyList(),
    )

    private fun show(
        message: MessageItem,
        selecting: Boolean = false,
        selected: Boolean = false,
        onToggle: () -> Unit = {},
        onRetry: () -> Unit = {},
        onDiscard: () -> Unit = {},
        onMenu: (Offset?) -> Unit = {},
        onSelect: () -> Unit = {},
        reactions: () -> List<ReactionChip> = { message.reactions },
    ) = compose.setContent {
        OtmgramTheme {
            MessageBubble(
                message.copy(reactions = reactions()), audio = { null }, onClick = onMenu, onLongClick = onSelect, onReactionClick = {}, onOpenMedia = {}, onPlayVoice = VoiceActions.None,
                onVideoNoteSound = {}, selecting = selecting, selected = selected, onToggleSelected = onToggle,
                onRetry = onRetry, onDiscard = onDiscard,
            )
        }
    }

    @Test
    fun incomingRichParagraphShowsItsText() {
        val strings = AndroidStrings(InstrumentationRegistry.getInstrumentation().targetContext)
        val message = TdApi.Message().apply {
            id = 1
            senderId = TdApi.MessageSenderUser(2)
            content = TdApi.MessageRichMessage(TdApi.RichMessage(arrayOf(TdApi.PageBlockParagraph(TdApi.RichTextPlain("See you soon"))), false, true))
        }
        show(ChatHistory(listOf(message)).toItems(true, strings).single())
        compose.onNodeWithText("See you soon").assertIsDisplayed()
        compose.onNodeWithText("Message").assertDoesNotExist()
    }

    @Test
    fun aTapOpensTheMenuAndALongPressSelects() {
        var menus = 0
        var selects = 0
        var origin: Offset? = null
        show(item(), onMenu = { menus++; origin = it }, onSelect = { selects++ })
        val node = compose.onNodeWithTag("message-1")
        assertEquals("Message actions", node.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        assertEquals("Select", node.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
        node.performClick()
        node.performTouchInput { longClick() }
        assertTrue(node.fetchSemanticsNode().boundsInWindow.contains(checkNotNull(origin)))
        assertEquals(1, menus)
        assertEquals(1, selects)
    }

    @Test
    fun emojiStaysVisibleWithoutAStickerPreview() {
        val sticker = MessageMedia.Sticker(7, StickerKind.Video, 100, 100, thumbnailFileId = null)
        show(item(text = "🔥").copy(animatedEmoji = sticker))
        compose.onNodeWithText("🔥").assertIsDisplayed()
        compose.onNodeWithContentDescription("🔥").assertIsDisplayed()
    }

    @Test
    fun reactionAppearsChangesAndDisappearsOnTheSameMessage() {
        val reactions = mutableStateOf(emptyList<ReactionChip>())
        show(item(), reactions = { reactions.value })
        val chip = compose.onNodeWithTag("reaction-🔥")
        chip.assertDoesNotExist()
        compose.runOnIdle { reactions.value = listOf(ReactionChip("🔥", "🔥", 1, true)) }
        chip.assertIsDisplayed()
        compose.runOnIdle { reactions.value = listOf(ReactionChip("🔥", "🔥", 2, false)) }
        compose.onNodeWithText(" 2").assertIsDisplayed()
        compose.runOnIdle { reactions.value = emptyList() }
        chip.assertDoesNotExist()
    }

    @Test
    fun deliveryMarks() {
        show(item(MessageStatus.Read))
        compose.onNodeWithContentDescription("Read").assertIsDisplayed()
    }

    @Test
    fun sendingShowsAClock() {
        show(item(MessageStatus.Sending))
        compose.onNodeWithContentDescription("Sending").assertIsDisplayed()
    }

    @Test
    fun failedMessageOffersRetryAndDelete() {
        var retried = 0
        var discarded = 0
        show(item(MessageStatus.Failed), onRetry = { retried++ }, onDiscard = { discarded++ })
        compose.onNodeWithText("Not sent.").assertIsDisplayed()
        compose.onNodeWithTag("retry").performClick()
        compose.onNodeWithTag("discard").performClick()
        assertEquals(1, retried)
        assertEquals(1, discarded)
    }

    @Test
    fun selectingTogglesOnTap() {
        var toggled = 0
        show(item(), selecting = true, selected = true, onToggle = { toggled++ })
        compose.onNodeWithContentDescription("Selected").assertIsDisplayed()
        compose.onNodeWithText("see you all on saturday?").performClick()
        assertEquals(1, toggled)
    }

    @Test
    fun noRetryWhileSelecting() {
        show(item(MessageStatus.Failed), selecting = true)
        compose.onNodeWithTag("retry").assertDoesNotExist()
    }

    @Test
    fun choosingAReactionBrieflyEnlargesItsChip() {
        val chip = ReactionChip("🔥", "🔥", 1, false)
        val reactions = mutableStateOf(listOf(chip))
        show(item(), reactions = { reactions.value })
        val node = compose.onNodeWithTag("reaction-🔥")
        val normal = node.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { reactions.value = listOf(chip.copy(isChosen = true)) }
        compose.mainClock.advanceTimeBy(110)
        assertTrue(node.fetchSemanticsNode().boundsInRoot.width > normal)
        compose.mainClock.advanceTimeBy(300)
        assertEquals(normal, node.fetchSemanticsNode().boundsInRoot.width, 1f)
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun compactMenuKeepsActionsVisibleAndShowsReactorsOnTap() {
        val menu = MessageMenu(
            message = item(text = "Long message ".repeat(50)), reactions = listOf("🔥", "❤️"),
            canReply = true, canEdit = true, canCopy = true, canForward = true, canSave = false,
            canDeleteForSelf = true, canDeleteForEveryone = true, canPin = true, isPinned = false,
            reactedBy = listOf(Reactor(MessageSender(1L, "Lea", null, null), "🔥")),
        )
        var deleted = false
        compose.setContent {
            OtmgramTheme {
                MessageMenuOverlay(
                    menu, Offset(150f, 450f), onReact = {}, onReply = {}, onEdit = {}, onCopy = {}, onForward = {},
                    onSave = {}, onSelect = {}, onPin = {}, onDelete = { deleted = true }, onDismiss = {},
                    modifier = Modifier.heightIn(max = 640.dp),
                )
            }
        }
        compose.onNodeWithTag("select").assertIsDisplayed()
        compose.onNodeWithTag("delete").assertIsDisplayed()
        val who = compose.onNodeWithTag("toggleReactors")
        who.performClick()
        compose.onNodeWithText("Lea").assertIsDisplayed()
        who.performClick()
        compose.onNodeWithTag("delete").performClick()
        assertTrue(deleted)
    }
}
