package dev.otmgram.ui.chat

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

class EditedTextTest {

    private fun text(text: String, vararg entities: TdApi.TextEntity) = TdApi.FormattedText(text, arrayOf(*entities))

    private fun bold(offset: Int, length: Int) = TdApi.TextEntity(offset, length, TdApi.TextEntityTypeBold())

    private fun link(offset: Int, length: Int) = TdApi.TextEntity(offset, length, TdApi.TextEntityTypeTextUrl("https://example.org"))

    private fun carried(original: TdApi.FormattedText, edited: String, vararg typed: TdApi.TextEntity) =
        carryFormatting(original, text(edited, *typed)).entities.map { Triple(it.offset, it.length, it.type.javaClass.simpleName) }

    @Test
    fun `formatting before a change stays and formatting after it moves along`() {
        //              0123456789012345678
        val original = text("bold then a typo link", bold(0, 4), link(17, 4))
        assertEquals(
            listOf(Triple(0, 4, "TextEntityTypeBold"), Triple(19, 4, "TextEntityTypeTextUrl")),
            carried(original, "bold then a better link"),
        )
        // Nothing changed: nothing lost.
        assertEquals(2, carried(original, original.text).size)
    }

    @Test
    fun `formatting typed into grows or shrinks, and goes with its text`() {
        val original = text("a boldd word", bold(2, 5))
        assertEquals(listOf(Triple(2, 4, "TextEntityTypeBold")), carried(original, "a bold word"))
        assertEquals(listOf(Triple(2, 6, "TextEntityTypeBold")), carried(original, "a bolder word"))
        assertEquals(emptyList<Any>(), carried(original, "a word"))
        // Replaced from its middle on: what's left of it stays formatted.
        assertEquals(listOf(Triple(2, 2, "TextEntityTypeBold")), carried(original, "a bo!"))
    }

    @Test
    fun `a mention keeps its person, what Telegram detects itself is left to it, and new mentions are added`() {
        val mention = TdApi.TextEntity(3, 3, TdApi.TextEntityTypeMentionName(7))
        val url = TdApi.TextEntity(8, 11, TdApi.TextEntityTypeUrl())
        val original = text("hi Lea, example.org", mention, url)
        val typed = TdApi.TextEntity(21, 3, TdApi.TextEntityTypeMentionName(8))
        val result = carryFormatting(original, text("hi Lea, example.org, Tom", typed))
        assertEquals(listOf(3 to 7L, 21 to 8L), result.entities.map { it.offset to (it.type as TdApi.TextEntityTypeMentionName).userId })
    }

    @Test
    fun `replacing a link or mention must not carry the old target onto new text`() {
        val old = TdApi.TextEntity(3, 3, TdApi.TextEntityTypeMentionName(7))
        val next = TdApi.TextEntity(3, 3, TdApi.TextEntityTypeMentionName(8))
        val result = carryFormatting(text("hi Lea", old), text("hi Tom", next))
        assertEquals(8L, (result.entities.single().type as TdApi.TextEntityTypeMentionName).userId)
        val sameName = carryFormatting(text("hi Lea", old), text("hi Lea", next))
        assertEquals(8L, (sameName.entities.single().type as TdApi.TextEntityTypeMentionName).userId)
        assertEquals(emptyList<Any>(), carried(text("go now", link(3, 3)), "go out"))
        assertEquals(emptyList<Any>(), carried(text("hi Lea", old), "hi Leo"))
    }

    @Test
    fun `a custom emoji survives a change elsewhere, never half of one`() {
        val emoji = TdApi.TextEntity(3, 2, TdApi.TextEntityTypeCustomEmoji(5))
        val original = text("hi \uD83D\uDE00 there", emoji)
        assertEquals(listOf(Triple(6, 2, "TextEntityTypeCustomEmoji")), carried(original, "hello \uD83D\uDE00 there"))
        // Another emoji typed over it shares the high surrogate: the old one still goes whole.
        assertEquals(emptyList<Any>(), carried(original, "hi \uD83D\uDE01 there"))
    }

    @Test
    fun `fixing a typo inside a link keeps where it leads`() {
        //                   0123456789012
        val original = text("see the lnik now", link(8, 4))
        assertEquals(listOf(Triple(8, 4, "TextEntityTypeTextUrl")), carried(original, "see the link now"))
        assertEquals(listOf(Triple(8, 5, "TextEntityTypeTextUrl")), carried(original, "see the lnxik now"))
        // Trimmed from outside: what's left of its text still leads there.
        assertEquals(listOf(Triple(8, 2, "TextEntityTypeTextUrl")), carried(original, "see the ln!"))
    }

    @Test
    fun `a repeated letter typed or deleted beside formatting stays outside it`() {
        val original = text("see link", link(4, 4))
        assertEquals(listOf(Triple(5, 4, "TextEntityTypeTextUrl")), carried(original, "see llink"))
        assertEquals(listOf(Triple(2, 4, "TextEntityTypeTextUrl")), carried(text("a llink", link(3, 4)), "a link"))
        val mention = TdApi.TextEntity(3, 4, TdApi.TextEntityTypeMentionName(7))
        assertEquals(listOf(Triple(4, 4, "TextEntityTypeMentionName")), carried(text("hi Anna", mention), "hi AAnna"))
        // Typed into a name, the mention grows; with part of the name removed it goes.
        assertEquals(listOf(Triple(3, 5, "TextEntityTypeMentionName")), carried(text("hi Anna", mention), "hi Annna"))
        assertEquals(emptyList<Any>(), carried(text("hi Anna", mention), "hi Ana"))
    }
}
