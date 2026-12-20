package dev.otmgram.data

import dev.otmgram.testing.TestStrings
import dev.otmgram.testing.message
import dev.otmgram.ui.chat.toItems
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompatibilityTest {
    @Test
    fun `every TDLib message and notification has an explicit rendering decision`() {
        val code = File("src/main/java/dev/otmgram/data/MessageSummary.kt").readText()
        val known = Regex("is TdApi[.](\\w+)").findAll(code).map { it.groupValues[1] }.toSet()
        val missing = TdApi::class.java.declaredClasses.filter {
            it.superclass == TdApi.MessageContent::class.java || it.superclass == TdApi.PushMessageContent::class.java
        }.map { it.simpleName }.filterNot { it in known }
        assertEquals(emptyList<String>(), missing)
    }

    private fun text(s: String) = TdApi.FormattedText(s, emptyArray())

    @Test
    fun `manual quote survives a missing original and overrides the whole original`() {
        val reply = message(3, replyTo = 1)
        (reply.replyTo as TdApi.MessageReplyToMessage).quote = TdApi.TextQuote().apply { text = text("selected") }
        for (chat in listOf(listOf(reply), listOf(reply, message(1)))) {
            assertEquals("selected", ChatHistory(chat).toItems(false, TestStrings).first().replyTo?.text)
        }
    }

    @Test
    fun `shuffled poll options keep server indices and a closed poll cannot be answered`() {
        val content = TdApi.MessagePoll().apply {
            poll = TdApi.Poll().apply {
                question = text("Where?")
                optionOrder = intArrayOf(1, 0)
                options = arrayOf("Lake", "Forest").map { label -> TdApi.PollOption().apply { text = text(label) } }.toTypedArray()
            }
        }
        fun panel() = ChatHistory(listOf(message(4, content))).toItems(true, TestStrings).single().choices!!
        assertEquals("Where?", content.summary(TestStrings))
        assertEquals(1, panel().rows.first().id)
        assertTrue(panel().enabled)
        content.poll.isClosed = true
        assertFalse(panel().enabled)
    }
}
