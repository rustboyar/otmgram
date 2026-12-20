package dev.otmgram.ui.chat

import dev.otmgram.data.ChatHistory
import dev.otmgram.data.summary
import dev.otmgram.testing.TestStrings
import dev.otmgram.testing.message
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichMessageTest {
    private fun rich(vararg blocks: TdApi.PageBlock) = TdApi.MessageRichMessage(TdApi.RichMessage(blocks, false, true))

    private fun item(content: TdApi.MessageContent) = ChatHistory(listOf(message(1, content))).toItems(true, TestStrings).single()

    @Test
    fun `a rich paragraph shows as copyable text in chat and in both kinds of reply preview`() {
        val content = rich(TdApi.PageBlockParagraph(TdApi.RichTextPlain("See you soon")))
        val original = message(1, content)
        val embedded = message(3, replyTo = 99).apply { (replyTo as TdApi.MessageReplyToMessage).content = content }
        val items = ChatHistory(listOf(embedded, message(2, replyTo = 1), original)).toItems(true, TestStrings)
        assertEquals("See you soon", items.last().text)
        assertFalse(items.last().isMediaPlaceholder)
        assertFalse(items.last().hasEditableText)
        assertEquals("See you soon", items.first().replyTo?.text)
        assertEquals("See you soon", items[1].replyTo?.text)
        assertEquals("See you soon", original.summary(TestStrings))
    }

    @Test
    fun `nested spans use UTF-16 offsets after emoji and block breaks and preserve link checks`() {
        val content = rich(
            TdApi.PageBlockParagraph(TdApi.RichTextCustomEmoji(42, "🌞")),
            TdApi.PageBlockParagraph(
                TdApi.RichTexts(
                    arrayOf(
                        TdApi.RichTextBold(TdApi.RichTextItalic(TdApi.RichTextPlain("Hi"))),
                        TdApi.RichTextUrl(TdApi.RichTextPlain(" link"), "https://example.org", false),
                        TdApi.RichTextUrl(TdApi.RichTextPlain(" unsafe"), "javascript:void(0)", false),
                    ),
                ),
            ),
        )
        val row = item(content)
        assertEquals("🌞\nHi link unsafe", row.text)
        assertEquals("🌞 Hi link unsafe", row.previewText)
        assertEquals(
            listOf(TextSpan(0, 2, SpanKind.Emoji(42)), TextSpan(3, 5, SpanKind.Italic), TextSpan(3, 5, SpanKind.Bold), TextSpan(5, 10, SpanKind.Link("https://example.org", hidden = true))),
            row.spans,
        )
    }

    @Test
    fun `spoilers stay hidden in summaries and composer previews`() {
        val content = rich(TdApi.PageBlockParagraph(TdApi.RichTextSpoiler(TdApi.RichTextPlain("secret"))))
        val row = item(content)
        assertEquals("secret", row.text)
        assertEquals(listOf(TextSpan(0, 6, SpanKind.Spoiler)), row.spans)
        assertEquals("••••••", row.previewText)
        assertEquals(row.previewText, content.summary(TestStrings))
    }

    @Test
    fun `lists quotes and media captions retain their order around unsupported blocks`() {
        val entry = TdApi.PageBlockListItem().apply {
            label = ""
            blocks = arrayOf(TdApi.PageBlockParagraph(TdApi.RichTextPlain("item")))
        }
        val photo = TdApi.PageBlockPhoto().apply { caption = TdApi.PageBlockCaption(TdApi.RichTextPlain("lake"), null) }
        val row = item(
            rich(
                TdApi.PageBlockList(arrayOf(entry)),
                TdApi.PageBlockUnsupported(),
                TdApi.PageBlockBlockQuote(arrayOf(TdApi.PageBlockParagraph(TdApi.RichTextPlain("quote"))), null),
                photo,
            ),
        )
        assertEquals("• item\nquote\nPhoto\nlake", row.text)
        val unsupported = item(rich(TdApi.PageBlockUnsupported()))
        assertTrue(unsupported.isMediaPlaceholder)
        assertEquals("Rich message", unsupported.text)
    }
}
