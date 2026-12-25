package dev.otmgram.data

import dev.otmgram.R
import dev.otmgram.testing.TestStrings
import dev.otmgram.testing.message
import dev.otmgram.ui.chat.choices
import dev.otmgram.ui.chat.toItems
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompatibilityTest {
    @Test
    fun `every TDLib message and notification has an explicit rendering decision`() {
        val code = File("src/main/java/dev/otmgram/data/MessageSummary.kt").readText().substringAfter("fun TdApi.MessageContent.summary")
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

    @Test
    fun `group events use notes without a sender or an avatar`() {
        val chat = ChatHistory(
            listOf(
                message(5, TdApi.MessageChatDeletePhoto()),
                message(4, TdApi.MessageForumTopicCreated()),
                message(3, TdApi.MessageChecklistTasksDone()),
                message(2, TdApi.MessagePollOptionAdded()),
                message(1),
            ),
            mapOf(2L to "Maya"),
        )
        val rows = chat.toItems(true, TestStrings)
        assertEquals("Group photo removed", rows.first().text)
        for (row in rows.dropLast(1)) {
            assertTrue(row.isService)
            assertNull(row.sender)
            assertNull(row.senderName)
            assertFalse(row.showAvatar)
        }
        assertFalse(rows.last().isService)
        assertTrue(rows.last().showAvatar)
    }

    @Test
    fun `results respect visibility and voting restrictions`() {
        val content = TdApi.MessagePoll().apply {
            poll = TdApi.Poll().apply {
                options = arrayOf(TdApi.PollOption().apply { text = text("Lake"); isChosen = true; votePercentage = 73 })
            }
        }
        fun panel() = content.choices()!!
        assertEquals(R.string.poll_final, panel().restriction)
        assertTrue(panel().rows.single().checked)
        assertNull(panel().rows.single().percent)
        content.poll.canSeeResults = true
        content.poll.allowsRevoting = true
        assertTrue(panel().enabled)
        assertEquals(73, panel().rows.single().percent)
        val reasons = listOf(
            TdApi.PollVoteRestrictionReasonCountryRestricted() to R.string.poll_region,
            TdApi.PollVoteRestrictionReasonMembershipRequired() to R.string.poll_membership,
            TdApi.PollVoteRestrictionReasonScheduled() to R.string.poll_scheduled,
            TdApi.PollVoteRestrictionReasonYetUnsent() to R.string.poll_unsent,
            TdApi.PollVoteRestrictionReasonOther() to R.string.poll_restricted,
        )
        for ((reason, explanation) in reasons) {
            content.poll.voteRestrictionReason = reason
            assertFalse(panel().enabled)
            assertEquals(explanation, panel().restriction)
        }
        content.poll.voteRestrictionReason = TdApi.PollVoteRestrictionReasonClosed()
        assertTrue(panel().closed)
        assertFalse(panel().enabled)
    }

    @Test
    fun `hidden text in a poll is masked with the words kept for when it's shown, and a vote on its way is marked`() {
        fun hidden(value: String, from: Int, length: Int) =
            TdApi.FormattedText(value, arrayOf(TdApi.TextEntity(from, length, TdApi.TextEntityTypeSpoiler())))
        val content = TdApi.MessagePoll().apply {
            description = hidden("Guess the lake", 10, 4)
            poll = TdApi.Poll().apply {
                options = arrayOf(
                    TdApi.PollOption().apply { text = hidden("Como", 0, 4); isBeingChosen = true },
                    TdApi.PollOption().apply { text = text("Garda") },
                )
            }
        }
        val panel = content.choices()!!
        assertTrue(panel.hasHidden)
        assertEquals("Guess the ••••", panel.description)
        assertEquals("Guess the lake", panel.plainDescription)
        assertEquals("••••" to "Como", panel.rows.first().let { it.text to it.plain })
        assertTrue(panel.rows.first().pending)
        assertFalse(panel.rows.first().checked)
        assertEquals(R.string.poll_pending, panel.restriction)
        assertFalse(panel.copy(rows = panel.rows.drop(1), description = null, plainDescription = null).hasHidden)
    }

    @Test
    fun `checklist requires both Premium and permission even with cached messages`() {
        val content = TdApi.MessageChecklist().apply {
            list = TdApi.Checklist().apply {
                title = text("Shopping")
                tasks = arrayOf(TdApi.ChecklistTask().apply { id = 21; text = text("Tea"); completionDate = 123 })
                canMarkTasksAsDone = true
            }
        }
        val cache = dev.otmgram.ui.chat.ItemCache()
        val history = ChatHistory(listOf(message(1, content)))
        fun panel(premium: Boolean) = history.toItems(false, TestStrings, cache, premium).single().choices!!
        assertFalse(panel(false).enabled)
        assertTrue(panel(false).rows.single().checked)
        assertEquals(R.string.checklist_premium, panel(false).restriction)
        assertTrue(panel(true).enabled)
        content.list.canMarkTasksAsDone = false
        assertFalse(panel(true).enabled)
        assertEquals(R.string.checklist_read_only, panel(true).restriction)
    }

    @Test
    fun `plain spoilers stay concealed in summaries manual quotes and replies without changing bubble text`() {
        val hidden = TdApi.FormattedText("🌲 secret!", arrayOf(TdApi.TextEntity(3, 6, TdApi.TextEntityTypeSpoiler())))
        val original = message(1, TdApi.MessageText().apply { text = hidden })
        val reply = message(2, replyTo = 1)
        val quoted = reply.replyTo as TdApi.MessageReplyToMessage
        val rows = ChatHistory(listOf(reply, original)).toItems(false, TestStrings)
        assertEquals("🌲 secret!", rows.last().text)
        assertEquals("🌲 ••••••!", rows.last().previewText)
        assertEquals("🌲 ••••••!", original.summary(TestStrings))
        assertEquals("🌲 ••••••!", rows.first().replyTo?.text)
        quoted.quote = TdApi.TextQuote().apply { position = 3; text = text("secret") }
        assertEquals("••••••", ChatHistory(listOf(reply, original)).toItems(false, TestStrings).first().replyTo?.text)
        quoted.quote.text = hidden
        assertEquals("🌲 ••••••!", ChatHistory(listOf(reply)).toItems(false, TestStrings).single().replyTo?.text)
        assertTrue(TdApi.MessagePhoto().apply { caption = hidden }.summary(TestStrings).endsWith("🌲 ••••••!"))
    }

    @Test
    fun `push placeholders cannot expose an unformatted spoiler`() {
        assertEquals("New message", TdApi.PushMessageContentText().apply { text = "secret" }.summary(TestStrings))
        assertFalse(TdApi.PushMessageContentVideo().apply { caption = "secret" }.summary(TestStrings).contains("secret"))
    }
}
