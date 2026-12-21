package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The preview owns a copy. Only confirming Send consumes the original draft and reply. */
class AttachmentCaption(
    val text: TdApi.FormattedText,
    val replyTo: Long? = null,
    private val onRestore: (includeCaption: Boolean) -> Unit = {},
) {
    fun restore(includeCaption: Boolean = true) = onRestore(includeCaption)
}

/**
 * The input bar: what's typed, and whether it goes as a new message, a reply or an edit.
 * Keeps the chat's draft (text, reply) in step with Telegram's, saving only changes; a draft
 * set aside while editing a message comes back after.
 */
class DraftComposer(
    private val scope: CoroutineScope,
    /** What was typed before the process was recreated. */
    initialText: String,
    /** Keeps what's typed across the process being recreated. */
    private val keep: (String) -> Unit,
    /** Sets the chat's draft on Telegram; null removes it. Must not suspend: also used as the chat goes away. */
    private val saveToTelegram: (TdApi.DraftMessage?) -> Unit,
    /** Sends [text], already trimmed, with its mentions, as [mode] says; at [sendAt] (Unix time) if set. */
    private val send: suspend (mode: Composer, text: TdApi.FormattedText, sendAt: Int?) -> Unit,
    private val onError: (Exception) -> Unit,
) {
    /** What's typed; here, so searching, selecting or recording keeps it. */
    var text by mutableStateOf(initialText)
        private set

    var mode by mutableStateOf<Composer>(Composer.New)
        private set

    /** The draft set aside while editing a message, back once done: its text and its reply. */
    private var draftBeforeEdit = ""
    private var replyBeforeEdit: Composer.Reply? = null

    /** Sending and cancelling a reply work while the preview loads. */
    val pendingReplyId: Long? get() = (mode as? Composer.Reply)?.takeIf { it.message == null }?.messageId

    /** The draft as Telegram has it (text, reply), so only changes are saved. */
    private var savedDraft: Pair<String, Long?> = "" to null

    /** People mentioned by name in what's typed, linked to them when it's sent. */
    private val named = mutableListOf<NamedMention>()
    private val editMentions = mutableListOf<NamedMention>()
    private val activeMentions get() = if (mode is Composer.Edit) editMentions else named

    fun type(value: String) {
        text = value
        if (mode !is Composer.Edit) keep(value)
    }

    /**
     * A draft from Telegram (typed here before, or on another device), unless something else
     * is typed. Its reply comes back if [find] knows the message, i.e. it's loaded already;
     * else it waits as [pendingReplyId].
     */
    fun restore(draft: TdApi.DraftMessage?, find: (messageId: Long) -> MessageItem?) {
        val draftText = (draft?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
        val replyId = (draft?.replyTo as? TdApi.InputMessageReplyToMessage)?.messageId
        savedDraft = draftText to replyId
        if (draftText.isEmpty()) return
        // The same text, kept across the process being recreated, is still that draft.
        if (text.isEmpty()) type(draftText) else if (text.trim() != draftText) return
        if (replyId == null || mode != Composer.New) return
        mode = Composer.Reply(replyId, find(replyId))
    }

    /** A late preview may fill in the original reply, never replace a new one. */
    fun replyTo(message: MessageItem) {
        if (pendingReplyId == message.id) mode = Composer.Reply(message)
        if (replyBeforeEdit?.messageId == message.id) replyBeforeEdit = Composer.Reply(message)
    }

    /** Puts [candidate] in place of the "@…" being typed. */
    fun mention(candidate: MentionCandidate) {
        type(insertMention(text, candidate))
        if (candidate.username == null) activeMentions += NamedMention(candidate.userId, candidate.name)
    }

    /** Saves what's typed as the chat's draft on Telegram, if it changed; on leaving the chat. */
    fun save() {
        val draftText = (if (mode is Composer.Edit) draftBeforeEdit else text).trim()
        val reply = if (mode is Composer.Edit) replyBeforeEdit else mode as? Composer.Reply
        val replyId = reply?.messageId?.takeIf { draftText.isNotEmpty() }
        if (draftText to replyId == savedDraft) return
        savedDraft = draftText to replyId
        val draft = draftText.takeIf { it.isNotEmpty() }?.let {
            TdApi.DraftMessage(
                replyId?.let { id -> TdApi.InputMessageReplyToMessage(id, null, 0, "") },
                0,
                TdApi.DraftMessageContentText(formatted(it), null),
                0,
                null,
            )
        }
        saveToTelegram(draft)
    }

    /** Sends what's typed; or schedules it, to be sent at [sendAt] (Unix time). Not for an edit. */
    fun send(sendAt: Int? = null) {
        val text = text
        val mode = mode
        // A caption may be removed by saving it empty; text messages can't be empty.
        val removingCaption = mode is Composer.Edit && mode.message.media != null
        if (text.isBlank() && !removingCaption) return
        if (sendAt != null && mode is Composer.Edit) return
        val mentions = activeMentions.toList()
        val content = formatted(text.trim(), mentions)
        activeMentions.clear()
        // After an edit, the draft set aside for it is back, replying as it was.
        val after = if (mode is Composer.Edit) replyBeforeEdit ?: Composer.New else Composer.New
        this.mode = after
        type(if (mode is Composer.Edit) draftBeforeEdit else "")
        if (mode is Composer.Edit) replyBeforeEdit = null
        val left = this.text
        // Sending clears the draft on Telegram.
        if (mode !is Composer.Edit) savedDraft = "" to null
        scope.launch {
            try {
                send(mode, content, sendAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Refused (an edit too late, say): the text back to try again, unless
                // something else was typed meanwhile. A message that fails later on its way
                // shows as failed instead.
                if (this@DraftComposer.mode == after && this@DraftComposer.text == left) {
                    if (mode is Composer.Edit) {
                        draftBeforeEdit = left
                        replyBeforeEdit = after as? Composer.Reply
                    }
                    this@DraftComposer.mode = mode
                    type(text)
                    activeMentions += mentions
                }
                onError(e)
            }
        }
    }

    /** Never copy an edit of an existing message into a new attachment. */
    val initialCaption: String get() = if (mode is Composer.Edit) "" else text

    fun takeCaption(caption: String): AttachmentCaption {
        val content = caption.trim()
        if (mode is Composer.Edit) return AttachmentCaption(TdApi.FormattedText(content, emptyArray()))
        val reply = mode as? Composer.Reply
        val draft = text
        val mentions = named.toList()
        val message = formatted(content)
        mode = Composer.New
        // Removing the suggested caption leaves the unsent text in the composer.
        if (content.isNotEmpty()) {
            type("")
            named.clear()
        }
        val left = text
        save()
        return AttachmentCaption(message, reply?.messageId) { includeCaption ->
            if (mode == Composer.New && text == left) {
                mode = reply ?: Composer.New
                if (includeCaption) {
                    type(caption.ifBlank { draft })
                    named.clear()
                    named += mentions
                }
                save()
            }
        }
    }

    /** A non-text send uses the reply once, leaving any typed text, mentions or edit in place. */
    val replyId: Long? get() = (mode as? Composer.Reply)?.messageId

    fun sentReply(id: Long) {
        if (replyId == id) mode = Composer.New
    }

    fun sendWithReply(send: suspend (replyToMessageId: Long?) -> Unit) {
        val reply = mode as? Composer.Reply
        val draft = text
        if (reply != null) mode = Composer.New
        scope.launch {
            try {
                send(reply?.messageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (reply != null && mode == Composer.New && text == draft) mode = reply
                onError(e)
            }
        }
    }

    /** Replying leaves an edit: the edit's text must not go out as a new message. */
    fun reply(message: MessageItem) {
        val wasEditing = mode is Composer.Edit
        mode = Composer.Reply(message)
        if (wasEditing) {
            replyBeforeEdit = null
            type(draftBeforeEdit)
        }
    }

    fun edit(message: MessageItem) {
        if (mode !is Composer.Edit) {
            draftBeforeEdit = text
            replyBeforeEdit = mode as? Composer.Reply
        }
        editMentions.clear()
        mode = Composer.Edit(message)
        text = message.text
    }

    /** Back to a new message; after an edit, to the draft set aside for it, replying as it was. */
    fun cancel() {
        val wasEditing = mode is Composer.Edit
        mode = if (wasEditing) replyBeforeEdit ?: Composer.New else Composer.New
        replyBeforeEdit = null
        if (wasEditing) type(draftBeforeEdit)
    }

    private fun formatted(text: String, mentions: List<NamedMention> = named) = TdApi.FormattedText(text, mentionEntities(text, mentions))
}
