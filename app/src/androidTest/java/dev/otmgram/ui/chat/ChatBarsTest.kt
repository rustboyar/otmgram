package dev.otmgram.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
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
    fun copyAppearsOnlyWhenSelectionContainsText() {
        val photo = first.copy(text = "", media = MessageMedia.Photo(1, 80, 80, null))
        val caption = first.copy(id = 2L)
        val messages = listOf(photo, caption)
        val selection = ChatSelection({ TdApi.MessageProperties() }, { messages })
        selection.start(photo)
        compose.setContent {
            OtmgramTheme {
                SelectionBar(selection, messages.map { ListRow.Message(it) }, onReply = {}, onCopy = {})
            }
        }
        compose.onNodeWithTag("copySelected").assertDoesNotExist()
        compose.runOnIdle { selection.toggle(caption) }
        compose.onNodeWithTag("copySelected").assertIsDisplayed()
        compose.runOnIdle { selection.toggle(caption) }
        compose.onNodeWithTag("copySelected").assertDoesNotExist()
    }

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
    fun paperclipIsInsideTheEmptyFieldAndAnyCharacterMakesRoomForTyping() {
        val text = mutableStateOf("")
        val open = mutableStateOf(false)
        val focus = FocusRequester()
        var attached = false
        var recordings = 0
        compose.setContent {
            OtmgramTheme {
                InputBar(
                    readText = { text.value }, onTextChange = {}, mentions = { emptyList() }, onMention = {},
                    composer = Composer.Reply(first), chatTitle = "Maya", stickersOpen = open.value,
                    onCancel = {}, onSend = {}, onSendLater = {}, onStickers = { open.value = !open.value },
                    onAttach = { attached = true }, onRecordVoice = { recordings++ }, onRecordVideoNote = {}, focus = focus,
                )
            }
        }
        val mic = compose.onNodeWithTag("recordVoice")
        mic.assertIsDisplayed().performClick()
        compose.runOnIdle { text.value = "unsent draft" }
        mic.assertIsDisplayed().performClick()
        assertEquals(2, recordings)
        compose.onNodeWithTag("send").assertIsDisplayed()
        compose.runOnIdle { text.value = "" }
        val stickers = compose.onNodeWithTag("stickers")
        val attach = compose.onNodeWithTag("attach")
        val input = compose.onNodeWithTag("input").fetchSemanticsNode().boundsInRoot
        assertTrue(stickers.fetchSemanticsNode().boundsInRoot.right <= input.left)
        assertTrue(input.contains(attach.fetchSemanticsNode().boundsInRoot.center))
        attach.performClick()
        assertTrue(attached)
        compose.runOnIdle { text.value = " " }
        attach.assertDoesNotExist()
        compose.runOnIdle { text.value = "A draft" }
        attach.assertDoesNotExist()
        assertEquals(input, compose.onNodeWithTag("input").fetchSemanticsNode().boundsInRoot)
        stickers.performClick()
        assertTrue(open.value)
        compose.onNodeWithTag("cancelComposer").assertIsDisplayed()
        attached = false
        stickers.performTouchInput { longClick() }
        assertTrue(attached)
        compose.runOnIdle { text.value = "" }
        attach.assertIsDisplayed()
    }

    private fun showPanels(text: MutableState<String> = mutableStateOf(""), mode: () -> Composer = { Composer.New }, onFile: () -> Unit = {}) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val stickers = remember { StickerPanel(scope, { emptyList() }, { emptyList() }, { throw it }) }
            OtmgramTheme {
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.weight(1f))
                    ComposerPanels(
                        stickers = stickers, hasDraft = { text.value.isNotEmpty() }, onSendSticker = {},
                        onGallery = {}, onFile = onFile, onLocation = {}, onVoice = {},
                    ) { focus, toggle, attach ->
                        InputBar(
                            readText = { text.value }, onTextChange = { text.value = it }, mentions = { emptyList() }, onMention = {},
                            composer = mode(), chatTitle = "Maya", stickersOpen = stickers.isOpen,
                            onCancel = {}, onSend = {}, onSendLater = {}, onStickers = toggle, onAttach = attach,
                            onRecordVoice = {}, onRecordVideoNote = {}, focus = focus,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun panelsAnimateInOneSpaceAndTheStickerPickerCanOpenAttachments() {
        var picked = false
        showPanels(mutableStateOf("Meet me")) { picked = true }
        val slot = compose.onNodeWithTag("composerPanels")
        fun height() = slot.fetchSemanticsNode().boundsInRoot.height
        val closed = height()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("stickers").performClick()
        compose.mainClock.advanceTimeBy(110)
        val opening = height()
        compose.mainClock.advanceTimeBy(300)
        val full = height()
        assertTrue(closed < opening && opening < full)
        compose.onNodeWithTag("stickerAttach").performClick()
        compose.mainClock.advanceTimeBy(110)
        val switching = height()
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("attachFile").assertIsDisplayed()
        assertTrue(height() < switching && switching < full)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("attachFile").performClick()
        assertTrue(picked)
        assertEquals(closed, height())
    }

    @Test
    fun attachmentToggleReversesAnOpeningPanel() {
        showPanels()
        val attach = compose.onNodeWithTag("attach")
        compose.mainClock.autoAdvance = false
        attach.performClick()
        compose.mainClock.advanceTimeBy(80)
        attach.performClick()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("attachFile").assertDoesNotExist()
        compose.onNodeWithTag("stickers").performClick()
        compose.onNodeWithTag("stickerAttach").assertDoesNotExist()
        attach.assertIsDisplayed()
    }

    @Test
    fun stickerHeightCanBeChangedByTappingWithoutLosingTheDraft() {
        showPanels(mutableStateOf("still here"))
        compose.onNodeWithTag("stickers").performClick()
        val slot = compose.onNodeWithTag("composerPanels")
        val normal = slot.fetchSemanticsNode().boundsInRoot.height
        val resize = compose.onNodeWithTag("resizeStickers")
        resize.assertIsDisplayed().performClick()
        assertTrue(slot.fetchSemanticsNode().boundsInRoot.height > normal)
        resize.assertIsDisplayed().performClick()
        assertEquals(normal, slot.fetchSemanticsNode().boundsInRoot.height)
        compose.onNodeWithTag("input").assertTextContains("still here")
    }

    @Test
    fun replyBannerOpensAndClosesGraduallyAndTheActionStaysInPlace() {
        val mode = mutableStateOf<Composer>(Composer.New)
        // Change the draft directly to isolate the button animation from the system IME.
        val text = mutableStateOf("")
        showPanels(text, mode = { mode.value })
        val camera = compose.onNodeWithTag("recordVideoNote").fetchSemanticsNode().boundsInRoot
        val banner = compose.onNodeWithTag("composerBanner")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { mode.value = Composer.Reply(first) }
        compose.mainClock.advanceTimeBy(80)
        val opening = banner.fetchSemanticsNode().boundsInRoot.height
        compose.mainClock.advanceTimeBy(220)
        val full = banner.fetchSemanticsNode().boundsInRoot.height
        assertTrue(opening > 0 && opening < full)
        compose.runOnIdle { mode.value = Composer.New }
        compose.mainClock.advanceTimeBy(80)
        val closing = banner.fetchSemanticsNode().boundsInRoot.height
        assertTrue(closing > 0 && closing < full)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("cancelComposer").assertDoesNotExist()
        compose.runOnIdle { text.value = "hi" }
        compose.onNodeWithTag("recordVideoNote").assertDoesNotExist()
        assertEquals(camera, compose.onNodeWithTag("send").fetchSemanticsNode().boundsInRoot)
    }
}
