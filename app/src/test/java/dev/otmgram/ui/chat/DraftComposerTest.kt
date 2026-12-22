package dev.otmgram.ui.chat

import dev.otmgram.data.ChatHistory
import dev.otmgram.testing.TestStrings
import dev.otmgram.testing.message
import dev.otmgram.testing.text
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DraftComposerTest {

    private val kept = mutableListOf<String>()
    private val savedToTelegram = mutableListOf<TdApi.DraftMessage?>()
    private val sent = mutableListOf<Pair<Composer, String>>()
    private val sentFormatted = mutableListOf<TdApi.FormattedText>()
    private val errors = mutableListOf<Exception>()
    private var refuse = false

    private fun TestScope.composer(initial: String = "", replyId: Long? = null) = DraftComposer(
        backgroundScope,
        initialText = initial,
        initialReplyId = replyId,
        keep = { kept += it },
        saveToTelegram = { savedToTelegram += it },
        send = { mode, text, _ ->
            if (refuse) error("MESSAGE_EDIT_TIME_EXPIRED")
            sent += mode to text.text
            sentFormatted += text
        },
        onError = { errors += it },
    )

    private fun item(id: Long, text: String, media: MessageMedia? = null) = MessageItem(
        id = id, isOutgoing = true, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
        text = text, media = media, isMediaPlaceholder = false, date = 0, isEdited = false, status = null, reactions = emptyList(),
    )

    private fun telegramDraft(text: String, replyTo: Long? = null) = TdApi.DraftMessage(
        replyTo?.let { TdApi.InputMessageReplyToMessage(it, null, 0, "") }, 0,
        TdApi.DraftMessageContentText(TdApi.FormattedText(text, emptyArray()), null), 0, null,
    )

    @Test
    fun `separate corrections around a link and a mention keep the original targets even on retry`() = runTest {
        val content = text("Hi Lea see site now")
        content.text.entities = arrayOf(
            TdApi.TextEntity(3, 3, TdApi.TextEntityTypeMentionName(7)),
            TdApi.TextEntity(7, 3, TdApi.TextEntityTypeBold()),
            TdApi.TextEntity(11, 4, TdApi.TextEntityTypeTextUrl("https://example.org")),
        )
        val original = ChatHistory(listOf(message(5, content))).toItems(false, TestStrings).single()
        val composer = composer()
        composer.edit(original)
        composer.type("  Hello Lea see site now")
        composer.type("  Hello Lea see site today ")
        refuse = true
        composer.send()
        runCurrent()
        refuse = false
        composer.type("  Hello Lea see site today! ")
        composer.send()
        runCurrent()
        val result = sentFormatted.single()
        assertEquals("Hello Lea see site today!", result.text)
        assertEquals(listOf(6, 10, 14), result.entities.map { it.offset })
        assertEquals(7L, (result.entities[0].type as TdApi.TextEntityTypeMentionName).userId)
        assertTrue(result.entities[1].type is TdApi.TextEntityTypeBold)
        assertEquals("https://example.org", (result.entities[2].type as TdApi.TextEntityTypeTextUrl).url)
    }

    @Test
    fun `reply-only drafts survive leaving before the preview and an edit cannot leak its formatting into a reply`() = runTest {
        val composer = composer()
        composer.restore(telegramDraft("", 7)) { null }
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        assertEquals(7L, composer.pendingReplyId)
        composer.type("answer")
        composer.edit(item(5, "answer").copy(editEntities = listOf(TdApi.TextEntity(0, 6, TdApi.TextEntityTypeBold()))))
        composer.type("answer in the old message")
        composer.reply(item(9, "later"))
        composer.replyTo(item(7, "earlier"))
        composer.send()
        runCurrent()
        assertEquals(9L, (sent.single().first as Composer.Reply).messageId)
        assertEquals("answer", sentFormatted.single().text)
        assertTrue(sentFormatted.single().entities.isEmpty())
    }

    @Test
    fun `a member mentioned by name is linked to them when sent, by username it's left to Telegram`() = runTest {
        val composer = composer()
        composer.type("hi @le")
        composer.mention(MentionCandidate(7, "Lea Berg", null, null, null))
        assertEquals("hi Lea Berg ", composer.text)
        composer.type(composer.text + "and @to")
        composer.mention(MentionCandidate(8, "Tom", "tom_k", null, null))
        assertEquals("hi Lea Berg and @tom_k ", composer.text)
        composer.send()
        runCurrent()
        val entity = sentFormatted.single().entities.single()
        assertEquals(3 to 8, entity.offset to entity.length)
        assertEquals(7L, (entity.type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun `what's typed is kept, except an edit's text`() = runTest {
        val composer = composer()
        composer.type("hel")
        composer.edit(item(5, "old"))
        composer.type("new")
        assertEquals(listOf("hel"), kept)
    }

    @Test
    fun `an edit sets the draft aside, and cancelling brings it back`() = runTest {
        val composer = composer()
        composer.type("half a thought")
        composer.edit(item(5, "old text"))
        assertEquals("old text", composer.text)
        composer.cancel()
        assertEquals(Composer.New, composer.mode)
        assertEquals("half a thought", composer.text)
    }

    @Test
    fun `sending trims, clears, and sends as the mode says`() = runTest {
        val composer = composer()
        val replied = item(7, "question")
        composer.reply(replied)
        composer.type("  answer ")
        composer.send()
        runCurrent()
        assertEquals(listOf(Composer.Reply(replied) to "answer"), sent)
        assertEquals("", composer.text)
        assertEquals(Composer.New, composer.mode)
    }

    @Test
    fun `a caption preview leaves the reply draft intact until send and carries mentions`() = runTest {
        val composer = composer()
        val message = item(7, "question")
        composer.reply(message)
        composer.type("hi @le")
        composer.mention(MentionCandidate(8, "Lea", null, null, null))
        composer.save()
        assertEquals("hi Lea ", composer.initialCaption)
        assertEquals("hi Lea ", composer.text)
        assertEquals(Composer.Reply(message), composer.mode)
        val caption = composer.takeCaption("hi Lea again")
        assertEquals("hi Lea again", caption.text.text)
        assertEquals(8L, (caption.text.entities.single().type as TdApi.TextEntityTypeMentionName).userId)
        assertEquals(7L, caption.replyTo)
        assertEquals("", composer.text)
        assertEquals(Composer.New, composer.mode)
        assertNull(savedToTelegram.last())
        caption.restore()
        assertEquals("hi Lea again", composer.text)
        assertEquals(Composer.Reply(message), composer.mode)
        val another = composer.takeCaption("second attempt")
        composer.type("newer draft")
        another.restore()
        assertEquals("newer draft", composer.text)
    }

    @Test
    fun `clearing a caption keeps unsent text and attaching during an edit leaves the edit alone`() = runTest {
        val composer = composer("draft")
        composer.takeCaption("")
        assertEquals("draft", composer.text)
        composer.edit(item(9, "original"))
        assertEquals("", composer.initialCaption)
        composer.takeCaption("new caption")
        assertEquals("original", composer.text)
        composer.cancel()
        assertEquals("draft", composer.text)
    }

    @Test
    fun `a sticker consumes the reply once and keeps the text and mentions`() = runTest {
        val composer = composer()
        val replies = mutableListOf<Long?>()
        composer.reply(item(7, "question"))
        composer.type("hi @le")
        composer.mention(MentionCandidate(8, "Lea", null, null, null))
        composer.sendWithReply { replies += it }
        assertEquals(Composer.New, composer.mode)
        assertEquals("hi Lea ", composer.text)
        composer.sendWithReply { replies += it }
        composer.send()
        runCurrent()
        assertEquals(listOf(7L, null), replies)
        assertEquals(Composer.New to "hi Lea", sent.single())
        assertEquals(8L, (sentFormatted.single().entities.single().type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun `a refused sticker restores its reply unless the composer has moved on`() = runTest {
        val composer = composer()
        val first = item(7, "question")
        val next = item(8, "another")
        composer.reply(first)
        composer.sendWithReply { error("refused") }
        runCurrent()
        assertEquals(Composer.Reply(first), composer.mode)
        composer.sendWithReply { error("refused") }
        composer.reply(next)
        runCurrent()
        assertEquals(Composer.Reply(next), composer.mode)
        assertEquals(2, errors.size)
    }

    @Test
    fun `nothing is sent blank, but a caption can be removed`() = runTest {
        val composer = composer()
        composer.type("   ")
        composer.send()
        composer.edit(item(5, "caption", media = MessageMedia.Photo(1, 10, 10, null)))
        composer.type("")
        composer.send()
        runCurrent()
        assertEquals(1, sent.size)
        assertEquals("", sent.single().second)
    }

    @Test
    fun `a refused edit gives the text and the edit back, with the draft still set aside`() = runTest {
        val composer = composer()
        composer.type("draft")
        val message = item(5, "old")
        composer.edit(message)
        composer.type("too late")
        refuse = true
        composer.send()
        runCurrent()
        assertEquals(1, errors.size)
        assertEquals(Composer.Edit(message), composer.mode)
        assertEquals("too late", composer.text)
        composer.cancel()
        assertEquals("draft", composer.text)
    }

    @Test
    fun `a refusal doesn't overwrite what was typed meanwhile`() = runTest {
        val composer = composer()
        composer.type("first")
        refuse = true
        composer.send()
        composer.type("second")
        runCurrent()
        assertEquals("second", composer.text)
    }

    @Test
    fun `the draft goes to Telegram only when it changed, with its reply`() = runTest {
        val composer = composer()
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        val replied = item(7, "question")
        composer.reply(replied)
        composer.type("later ")
        composer.save()
        composer.save()
        val draft = savedToTelegram.single()
        assertEquals("later", (draft?.content as TdApi.DraftMessageContentText).text.text)
        assertEquals(7L, (draft.replyTo as TdApi.InputMessageReplyToMessage).messageId)
    }

    @Test
    fun `while editing, the draft saved is the one set aside`() = runTest {
        val composer = composer()
        composer.type("draft")
        composer.edit(item(5, "old"))
        composer.save()
        assertEquals("draft", (savedToTelegram.single()?.content as TdApi.DraftMessageContentText).text.text)
    }

    @Test
    fun `Telegram's draft comes back only if nothing's typed, with its reply if loaded`() = runTest {
        val replied = item(7, "question")
        val empty = composer()
        empty.restore(telegramDraft("from the phone", replyTo = 7)) { if (it == 7L) replied else null }
        assertEquals("from the phone", empty.text)
        assertEquals(Composer.Reply(replied), empty.mode)

        val typed = composer(initial = "typed here")
        typed.restore(telegramDraft("from the phone")) { null }
        assertEquals("typed here", typed.text)
        // Restored as Telegram has it: saving it again sends nothing.
        empty.save()
        assertTrue(savedToTelegram.isEmpty())
    }

    @Test
    fun `a draft's reply waits for its message instead of being saved away`() = runTest {
        val composer = composer()
        composer.restore(telegramDraft("from the phone", replyTo = 7)) { null }
        assertEquals(Composer.Reply(7), composer.mode)
        assertEquals(7L, composer.pendingReplyId)
        // Leaving before the message loads keeps Telegram's draft as it is.
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        composer.type("from the phone, and more")
        composer.save()
        assertEquals(7L, (savedToTelegram.single()?.replyTo as TdApi.InputMessageReplyToMessage).messageId)

        val replied = item(7, "question")
        composer.replyTo(item(8, "another"))
        assertEquals(Composer.Reply(7), composer.mode)
        composer.replyTo(replied)
        assertEquals(Composer.Reply(replied), composer.mode)
        assertNull(composer.pendingReplyId)
    }

    @Test
    fun `a name picked in a draft stays there and does not tag the same words in an edit`() = runTest {
        val composer = composer()
        composer.type("hi @le")
        composer.mention(MentionCandidate(7, "Lea", null, null, null))
        composer.edit(item(5, "old"))
        composer.type("hello Lea")
        composer.send()
        runCurrent()
        assertTrue(sentFormatted.single().entities.isEmpty())
        composer.send()
        runCurrent()
        assertEquals(7L, (sentFormatted.last().entities.single().type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun `a recreated local reply wins over an older cloud draft and is not cleared on early stop`() = runTest {
        val composer = composer(initial = "newer answer", replyId = 7)
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        composer.restore(telegramDraft("old answer", 5)) { null }
        composer.save()
        assertEquals(7L, (savedToTelegram.single()?.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        assertEquals("newer answer", composer.text)
    }

    @Test
    fun `a late reply draft goes behind an active edit and its preview never interrupts editing`() = runTest {
        val composer = composer()
        val editing = item(5, "old caption")
        composer.edit(editing)
        composer.type("")
        composer.restore(telegramDraft("later", 7)) { null }
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        val target = item(7, "question")
        composer.replyTo(target)
        assertEquals(Composer.Edit(editing), composer.mode)
        assertEquals("", composer.text)
        composer.cancel()
        assertEquals(Composer.Reply(target), composer.mode)
        assertEquals("later", composer.text)
    }

    @Test
    fun `a pending reply can be sent or cancelled before its preview loads`() = runTest {
        val composer = composer()
        composer.restore(telegramDraft("answer", replyTo = 7)) { null }
        composer.send()
        runCurrent()
        assertEquals(Composer.Reply(7), sent.single().first)
        composer.restore(telegramDraft("another", replyTo = 8)) { null }
        composer.cancel()
        composer.replyTo(item(8, "question"))
        assertNull(composer.replyId)
        assertEquals(Composer.New, composer.mode)
    }

    @Test
    fun `sending before a restored reply loads uses its target for media and stickers`() = runTest {
        val composer = composer()
        composer.restore(telegramDraft("from the phone", replyTo = 7)) { null }
        val caption = composer.takeCaption("from the phone")
        assertEquals(7L, caption.replyTo)
        caption.restore()
        var target: Long? = null
        composer.sendWithReply { target = it }
        runCurrent()
        assertEquals(7L, target)
        assertNull(composer.replyId)
        composer.replyTo(item(7, "question"))
        assertEquals(Composer.New, composer.mode)
    }

    @Test
    fun `the same text kept across a restart is still Telegram's draft, with its reply`() = runTest {
        val replied = item(7, "question")
        val composer = composer(initial = "from the phone")
        composer.restore(telegramDraft("from the phone", replyTo = 7)) { replied }
        assertEquals(Composer.Reply(replied), composer.mode)
    }

    @Test
    fun `replying while editing leaves the edit, back at the draft`() = runTest {
        val composer = composer()
        composer.type("half a thought")
        composer.edit(item(5, "old text"))
        val replied = item(7, "question")
        composer.reply(replied)
        assertEquals(Composer.Reply(replied), composer.mode)
        assertEquals("half a thought", composer.text)
        composer.send()
        runCurrent()
        assertEquals(listOf<Pair<Composer, String>>(Composer.Reply(replied) to "half a thought"), sent)
    }

    @Test
    fun `an edit sets a reply aside with its draft, and both come back`() = runTest {
        val composer = composer()
        val replied = item(7, "question")
        composer.reply(replied)
        composer.type("answer so far")
        composer.edit(item(5, "old"))
        // Leaving mid-edit saves the draft with its reply.
        composer.save()
        assertEquals(7L, (savedToTelegram.single()?.replyTo as TdApi.InputMessageReplyToMessage).messageId)
        composer.type("new")
        composer.send()
        runCurrent()
        assertEquals(Composer.Reply(replied), composer.mode)
        assertEquals("answer so far", composer.text)

        composer.edit(item(5, "new"))
        composer.cancel()
        assertEquals(Composer.Reply(replied), composer.mode)
        composer.cancel()
        assertEquals(Composer.New, composer.mode)
        assertEquals("answer so far", composer.text)
    }

    @Test
    fun `sending forgets the draft on Telegram, so it isn't saved again`() = runTest {
        val composer = composer()
        composer.restore(telegramDraft("from the phone")) { null }
        composer.send()
        runCurrent()
        composer.save()
        assertTrue(savedToTelegram.isEmpty())
        assertNull(errors.firstOrNull())
    }
}
