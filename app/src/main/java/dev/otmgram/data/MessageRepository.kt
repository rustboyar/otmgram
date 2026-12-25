package dev.otmgram.data

import dev.otmgram.core.AppVisibility
import dev.otmgram.core.launchLogged
import dev.otmgram.core.media.VoiceRecording
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.core.td.updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.TreeMap
import javax.inject.Inject
import javax.inject.Singleton

private const val SEARCH_PAGE = 50

@Singleton
class MessageRepository @Inject constructor(
    private val td: TelegramClient,
    private val visibility: AppVisibility,
) {
    /** Sends a square video message of [length] px from a local file. */
    suspend fun sendVideoNote(chatId: Long, file: File, duration: Int, length: Int, replyToMessageId: Long? = null) {
        val videoNote = TdApi.InputVideoNote(TdApi.InputFileLocal(file.path), null, duration, length)
        td.send(TdApi.SendMessage(chatId, null, replyToMessageId?.let { TdApi.InputMessageReplyToMessage(it, null, 0, "") }, null, null, TdApi.InputMessageVideoNote(videoNote, null)))
    }

    /**
     * A page of messages matching [query] in all chats, newest first; the first page with an
     * empty [offset], the next with the one this returned.
     */
    suspend fun searchEverywhere(query: String, offset: String): TdApi.FoundMessages =
        td.send(TdApi.SearchMessages(null, query, offset, SEARCH_PAGE, null, null, 0, 0))

    /** Sends [text] to [chatId], from outside the chat. */
    suspend fun sendText(chatId: Long, text: String) {
        td.send(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, false)))
    }

    /** Sends [user] as a contact card to [chatId]. */
    suspend fun sendContact(chatId: Long, user: TdApi.User) {
        val contact = TdApi.Contact(user.phoneNumber, user.firstName, user.lastName, "", user.id)
        td.send(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageContact(contact)))
    }

    /** Opens [chatId] for as long as [scope] lives; see [ChatSession]. */
    fun openChat(chatId: Long, scope: CoroutineScope): ChatSession = ChatSession(td, chatId, scope, visibility.visible)
}

/** A sender's small photo, as TDLib has it. */
data class SenderPhoto(val fileId: Int, val minithumbnail: ByteArray?)

/**
 * Loaded history of a chat, newest message first: one unbroken stretch of it, usually up to
 * the newest message, or around a message jumped to ([ChatSession.jumpTo]).
 */
data class ChatHistory(
    val messages: List<TdApi.Message> = emptyList(),
    /** Display names of message senders and forward origins, by user or chat id. */
    val senderNames: Map<Long, String> = emptyMap(),
    /** Small photos of message senders, by user or chat id; absent for those without one. */
    val senderPhotos: Map<Long, SenderPhoto> = emptyMap(),
    /** Messages replied to by loaded messages, by id. */
    val repliedMessages: Map<Long, TdApi.Message> = emptyMap(),
    /** Outgoing messages up to this id have been read by the other side. */
    val lastReadOutboxMessageId: Long = 0,
    /** True once the beginning of the chat is loaded. */
    val reachedStart: Boolean = false,
    /** True when the stretch loaded reaches the chat's newest message. */
    val reachedEnd: Boolean = true,
    /**
     * Incremented on every change. Messages are TDLib objects updated in place, so without
     * it a changed history could equal the previous one and StateFlow would drop it.
     */
    val version: Long = 0,
)

/**
 * An open chat: its history, kept up to date from TDLib updates, and actions on it.
 *
 * Opening the chat in TDLib is needed to mark messages as read; it's closed when [scope]
 * ends. Must be used from a single thread, like a ViewModel's scope.
 */
class ChatSession internal constructor(
    private val td: TelegramClient,
    val chatId: Long,
    private val scope: CoroutineScope,
    /** Whether the app is on screen; the chat is open for Telegram only while it is. */
    private val visible: Flow<Boolean> = flowOf(true),
) {
    private val messages = TreeMap<Long, TdApi.Message>(reverseOrder())
    private val senderNames = mutableMapOf<Long, String>()
    private val senderPhotos = mutableMapOf<Long, SenderPhoto>()
    private val repliedMessages = mutableMapOf<Long, TdApi.Message>()
    private var lastReadOutboxMessageId = 0L
    private var reachedStart = false
    private var reachedEnd = true
    private val loadLock = Mutex()
    private var version = 0L
    private var visibleIds = emptySet<Long>()
    private var foreground = true

    private val _history = MutableStateFlow(ChatHistory())
    val history: StateFlow<ChatHistory> = _history.asStateFlow()

    private val _scheduled = MutableStateFlow<List<TdApi.Message>>(emptyList())

    /** Messages waiting to be sent at a set time, the soonest first; never in [history]. */
    val scheduled: StateFlow<List<TdApi.Message>> = _scheduled.asStateFlow()

    init {
        // Subscribe before loading, so no update is missed in between.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            td.updates(::concernsThisChat).collect(::onUpdate)
        }
        scope.launchLogged(TAG) {
            td.send(TdApi.OpenChat(chatId))
            lastReadOutboxMessageId = td.send(TdApi.GetChat(chatId)).lastReadOutboxMessageId
            loadOlder()
            loadScheduled()
        }
        scope.coroutineContext[Job]?.invokeOnCompletion {
            td.sendIgnoringResult(TdApi.CloseChat(chatId))
        }
        // Closed for Telegram while the app is in the background, as nobody is looking: an
        // open chat gets all its updates, which a busy group sends around the clock.
        scope.launch {
            visible.drop(1).collect { shown ->
                foreground = shown
                td.sendIgnoringResult(if (shown) TdApi.OpenChat(chatId) else TdApi.CloseChat(chatId))
                // Closing a chat clears TDLib's list of messages to refresh reactions for.
                if (shown) markViewed(visibleIds)
            }
        }
    }

    /**
     * Loads the next page of newer messages, after a [jumpTo] moved away from the newest;
     * unless already loading or there.
     */
    suspend fun loadNewer() {
        if (reachedEnd || !loadLock.tryLock()) return
        try {
            loadNewerPage()
        } finally {
            loadLock.unlock()
        }
    }

    private suspend fun loadNewerPage() {
        try {
            // Empty only if everything around was deleted since: start over from the newest.
            val newest = messages.firstEntry()?.key ?: run {
                reachedEnd = true
                return loadPage()
            }
            // A negative offset counts towards newer messages; the newest loaded comes along.
            val batch = td.send(TdApi.GetChatHistory(chatId, newest, -PAGE_SIZE, PAGE_SIZE + 1, false)).messages
                .filter { it.id > newest }
            if (batch.isEmpty()) {
                // Nothing newer, or TDLib didn't have it at hand: the chat's last message tells.
                val last = td.send(TdApi.GetChat(chatId)).lastMessage?.id ?: 0
                if (last <= newest) reachedEnd = true
            }
            batch.forEach { messages[it.id] = it }
            resolveReferences()
        } finally {
            publish()
        }
    }

    /**
     * Makes [messageId] part of the history shown. If it isn't loaded, the messages around it
     * take the place of what was, as in Telegram, rather than loading everything in between,
     * which for a message far back took long enough to look like nothing happened; scrolling
     * then loads more either way ([loadOlder], [loadNewer]). False if the message is gone.
     */
    suspend fun jumpTo(messageId: Long): Boolean = loadLock.withLock {
        if (messageId in messages) return true
        val around = td.send(TdApi.GetChatHistory(chatId, messageId, -AROUND, PAGE_SIZE, false)).messages
        if (around.none { it.id == messageId }) return false
        messages.clear()
        around.forEach { messages[it.id] = it }
        reachedStart = false
        reachedEnd = false
        try {
            resolveReferences()
        } finally {
            publish()
        }
        true
    }

    /** Back to the newest messages after a [jumpTo]: the history shown starts over from there. */
    suspend fun returnToNewest() {
        loadLock.withLock {
            if (reachedEnd) return
            messages.clear()
            reachedStart = false
            reachedEnd = true
            loadPage()
        }
    }

    /** Loads the next page of older messages, unless already loading or at the start. */
    suspend fun loadOlder() {
        if (reachedStart || !loadLock.tryLock()) return
        try {
            loadPage()
        } finally {
            loadLock.unlock()
        }
    }

    private suspend fun loadPage() {
        try {
            var received = 0
            // TDLib often returns fewer messages than asked for; keep asking.
            while (received < PAGE_SIZE) {
                val from = if (messages.isEmpty()) 0 else messages.lastKey()
                val batch = td.send(TdApi.GetChatHistory(chatId, from, 0, PAGE_SIZE, false)).messages
                    .filter { it.id !in messages }
                if (batch.isEmpty()) {
                    reachedStart = true
                    break
                }
                batch.forEach { messages[it.id] = it }
                received += batch.size
            }
            resolveReferences()
        } finally {
            publish()
        }
    }

    /** Sends [text] now, or at [sendAt] (Unix time) as a scheduled message; links and @usernames are found in it. */
    suspend fun sendText(text: TdApi.FormattedText, replyToMessageId: Long? = null, sendAt: Int? = null) {
        send(textContent(text), replyToMessageId, sendAt)
    }

    suspend fun sendSticker(sticker: Sticker, replyToMessageId: Long? = null) {
        val input = TdApi.InputSticker(TdApi.InputFileId(sticker.fileId), null, sticker.width, sticker.height)
        send(TdApi.InputMessageSticker(input, sticker.emoji), replyToMessageId)
    }

    suspend fun sendLocation(latitude: Double, longitude: Double, accuracy: Double, replyToMessageId: Long? = null) {
        send(TdApi.InputMessageLocation(TdApi.Location(latitude, longitude, accuracy)), replyToMessageId)
    }

    suspend fun sendVoice(recording: VoiceRecording, replyToMessageId: Long? = null) {
        val voice = TdApi.InputVoiceNote(TdApi.InputFileLocal(recording.file.path), recording.duration, recording.waveform)
        send(TdApi.InputMessageVoiceNote(voice, null, null), replyToMessageId)
    }

    /**
     * Sends media; several photos and videos go as one album (up to 10, Telegram's limit).
     * GIFs can't be in an album: they go on their own.
     */
    suspend fun sendMedia(contents: List<TdApi.InputMessageContent>, replyToMessageId: Long? = null, accepted: (Int) -> Unit = {}) {
        val reply = replyToMessageId?.let { TdApi.InputMessageReplyToMessage(it, null, 0, "") }
        // Preserve the original positions. A later request can fail after earlier ones were accepted.
        val (alone, together) = contents.indices.partition { contents[it] is TdApi.InputMessageAnimation }
        for (index in alone) {
            send(contents[index], replyToMessageId)
            accepted(index)
        }
        for (album in together.chunked(ALBUM_SIZE)) {
            if (album.size == 1) {
                send(contents[album.single()], replyToMessageId)
            } else {
                td.send(TdApi.SendMessageAlbum(chatId, null, reply, null, album.map(contents::get).toTypedArray()))
            }
            album.forEach(accepted)
        }
    }

    private suspend fun send(content: TdApi.InputMessageContent, replyToMessageId: Long? = null, sendAt: Int? = null) {
        val replyTo = replyToMessageId?.let { TdApi.InputMessageReplyToMessage(it, null, 0, "") }
        val options = sendAt?.let { TdApi.MessageSendOptions().apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(it, 0) } }
        td.send(TdApi.SendMessage(chatId, null, replyTo, options, null, content))
    }

    /** Sends a scheduled message right away. */
    suspend fun sendScheduledNow(messageId: Long) {
        td.send(TdApi.EditMessageSchedulingState(chatId, messageId, null))
        loadScheduled()
    }

    /** Moves a scheduled message to [sendAt] (Unix time). */
    suspend fun reschedule(messageId: Long, sendAt: Int) {
        td.send(TdApi.EditMessageSchedulingState(chatId, messageId, TdApi.MessageSchedulingStateSendAtDate(sendAt, 0)))
        loadScheduled()
    }

    private suspend fun loadScheduled() {
        _scheduled.value = td.send(TdApi.GetChatScheduledMessages(chatId)).messages
            .sortedBy { (it.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: Int.MAX_VALUE }
    }

    private var loadingScheduled: Job? = null

    /** Once for several updates in a row: TDLib's scheduled messages are simplest asked for again. */
    private fun loadScheduledSoon() {
        loadingScheduled?.cancel()
        loadingScheduled = scope.launchLogged(TAG) {
            delay(SCHEDULED_RELOAD_MS)
            loadScheduled()
        }
    }

    suspend fun editText(messageId: Long, text: TdApi.FormattedText) {
        td.send(TdApi.EditMessageText(chatId, messageId, null, textContent(text)))
    }

    suspend fun editCaption(messageId: Long, caption: TdApi.FormattedText) {
        td.send(TdApi.EditMessageCaption(chatId, messageId, null, caption, false))
    }

    /** [forEveryone] deletes the messages for all chat members, not just for you. */
    suspend fun delete(messageIds: List<Long>, forEveryone: Boolean) {
        td.send(TdApi.DeleteMessages(chatId, messageIds.toLongArray(), forEveryone))
    }

    /**
     * Forwards messages in chat order. [asCopies] sends them without "Forwarded from", as if
     * sent here; copies may also leave captions out ([withoutCaptions]), which plain forwards can't.
     */
    suspend fun forward(messageIds: List<Long>, toChatId: Long, asCopies: Boolean = false, withoutCaptions: Boolean = false) {
        td.send(TdApi.ForwardMessages(toChatId, null, chatId, messageIds.sorted().toLongArray(), null, asCopies, asCopies && withoutCaptions))
    }

    /** Sends failed messages again. */
    suspend fun resend(messageIds: List<Long>) {
        td.send(TdApi.ResendMessages(chatId, messageIds.toLongArray(), null, 0))
    }

    suspend fun properties(messageId: Long): TdApi.MessageProperties =
        td.send(TdApi.GetMessageProperties(chatId, messageId))

    /** Emoji reactions that can be added to the message, most used first. */
    suspend fun availableReactions(messageId: Long): List<String> {
        val available = td.send(TdApi.GetMessageAvailableReactions(chatId, messageId, REACTION_ROW_SIZE))
        return (available.topReactions + available.recentReactions + available.popularReactions)
            .filter { !it.needsPremium }
            .mapNotNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji }
            .distinct()
    }

    /**
     * Who reacted to a message, with what: all of them where Telegram lists them (groups), else
     * those the message knows of, the most recent.
     */
    suspend fun reactors(messageId: Long): List<Pair<TdApi.MessageSender, TdApi.ReactionType>> {
        val reactions = messages[messageId]?.interactionInfo?.reactions ?: return emptyList()
        if (reactions.canGetAddedReactions) {
            try {
                return td.send(TdApi.GetMessageAddedReactions(chatId, messageId, null, "", REACTORS_LIMIT)).reactions.map { it.senderId to it.type }
            } catch (e: TdException) {
                // Fall back to the recent senders already on the message.
            }
        }
        return reactions.reactions.flatMap { reaction -> reaction.recentSenderIds.map { it to reaction.type } }
    }

    /** The menu or bubble can predate an update from another device. Toggle the current choice. */
    suspend fun toggleReaction(messageId: Long, emoji: String) {
        val message = messages[messageId] ?: return
        val chosen = message.interactionInfo?.reactions?.reactions.orEmpty().any {
            it.isChosen && (it.type as? TdApi.ReactionTypeEmoji)?.emoji == emoji
        }
        val type = TdApi.ReactionTypeEmoji(emoji)
        if (!chosen) {
            td.send(TdApi.AddMessageReaction(chatId, messageId, type, false, true))
        } else {
            td.send(TdApi.RemoveMessageReaction(chatId, messageId, type))
        }
    }

    /** The chat's first message: the one just newer than the lowest id there can be. */
    suspend fun oldestMessage(): TdApi.Message? = td.send(TdApi.GetChatHistory(chatId, 1, -1, 1, false)).messages.firstOrNull()

    /** TDLib may return a short page even when it has more matches. Follow its cursor. */

    suspend fun search(query: String, userId: Long? = null, filter: TdApi.SearchMessagesFilter? = null, from: Long = 0): TdApi.FoundChatMessages =
        td.send(TdApi.SearchChatMessages(chatId, null, query, userId?.let { TdApi.MessageSenderUser(it) }, from, 0, SEARCH_LIMIT, filter))

    /** This chat's pinned messages, newest first. */
    suspend fun pinned(): List<TdApi.Message> =
        td.send(TdApi.SearchChatMessages(chatId, null, "", null, 0, 0, SEARCH_LIMIT, TdApi.SearchMessagesFilterPinned())).messages.toList()

    /** Pins (for everyone, without notifying) or unpins a message. */
    suspend fun setPinned(messageId: Long, pinned: Boolean) {
        if (pinned) td.send(TdApi.PinChatMessage(chatId, messageId, true, false)) else td.send(TdApi.UnpinChatMessage(chatId, messageId))
    }

    suspend fun isPinned(messageId: Long): Boolean = td.send(TdApi.GetMessage(chatId, messageId)).isPinned

    /** One message of this chat as Telegram has it, loaded here or not; null if it's gone. */
    suspend fun message(messageId: Long): TdApi.Message? = history.value.messages.find { it.id == messageId } ?: try {
        td.send(TdApi.GetMessage(chatId, messageId))
    } catch (_: TdException) {
        null
    }

    /**
     * Loads older pages until [messageId] is loaded, at most [maxPages]; false if it wasn't
     * reached. Waits for a load already running instead of giving up.
     */
    suspend fun loadUntil(messageId: Long, maxPages: Int = Int.MAX_VALUE): Boolean {
        loadLock.withLock {
            var pages = 0
            while (messageId !in messages && !reachedStart && pages < maxPages) {
                val before = messages.size
                loadPage()
                pages++
                if (messages.size == before) break
            }
        }
        return messageId in messages
    }

    /** TDLib tracks reactions for only the most recently viewed messages. Report them again on return. */
    fun setVisibleMessages(ids: Set<Long>) {
        val entered = ids - visibleIds
        visibleIds = ids
        if (foreground) markViewed(entered)
    }

    private val loadingRich = mutableSetOf<TdApi.MessageRichMessage>()

    /** Fetch long rich messages only when seen. Keep the excerpt on failure and retry on re-entry. */
    private fun loadFullRichMessage(id: Long) {
        val partial = messages[id]?.content as? TdApi.MessageRichMessage ?: return
        if (partial.message.isFull || !loadingRich.add(partial)) return
        scope.launchLogged(TAG) {
            try {
                val full = td.send(TdApi.GetFullRichMessage(chatId, id))
                // An edit, deletion or a jump may have replaced this content while loading.
                val message = messages[id] ?: return@launchLogged
                if (message.content === partial && full.isFull) {
                    message.content = TdApi.MessageRichMessage(full)
                    publish()
                }
            } catch (_: TdException) {
                // Still readable offline.
            } finally {
                loadingRich.remove(partial)
            }
        }
    }

    private fun markViewed(ids: Set<Long>) {
        ids.forEach(::loadFullRichMessage)
        if (ids.isNotEmpty()) td.sendIgnoringResult(TdApi.ViewMessages(chatId, ids.toLongArray(), TdApi.MessageSourceChatHistory(), false))
    }

    private fun concernsThisChat(update: TdApi.Update): Boolean = when (update) {
        is TdApi.UpdateNewMessage -> update.message.chatId == chatId
        is TdApi.UpdateMessageSendSucceeded -> update.message.chatId == chatId
        is TdApi.UpdateMessageSendFailed -> update.message.chatId == chatId
        is TdApi.UpdateMessageContent -> update.chatId == chatId
        is TdApi.UpdateMessageEdited -> update.chatId == chatId
        is TdApi.UpdateMessageInteractionInfo -> update.chatId == chatId
        is TdApi.UpdateMessageUnreadReactions -> update.chatId == chatId
        is TdApi.UpdateDeleteMessages -> update.chatId == chatId
        is TdApi.UpdateChatReadOutbox -> update.chatId == chatId
        else -> false
    }

    /** Applies [update], one about this chat, right away; names it refers to are looked up separately. */
    private fun onUpdate(update: TdApi.Update) {
        // Scheduled messages: their own list, never the history. When one's time comes it's
        // deleted from there, and arrives as a new message.
        val scheduledIds = _scheduled.value.mapTo(HashSet()) { it.id }
        val aboutScheduled = when (update) {
            is TdApi.UpdateNewMessage -> update.message.schedulingState != null
            is TdApi.UpdateMessageSendSucceeded -> update.message.schedulingState != null
            is TdApi.UpdateMessageSendFailed -> update.message.schedulingState != null
            is TdApi.UpdateMessageContent -> update.messageId in scheduledIds
            is TdApi.UpdateMessageEdited -> update.messageId in scheduledIds
            is TdApi.UpdateDeleteMessages -> update.messageIds.any { it in scheduledIds }
            else -> false
        }
        if (aboutScheduled) {
            loadScheduledSoon()
            if (update !is TdApi.UpdateDeleteMessages) return
        }
        when (update) {
            is TdApi.UpdateNewMessage -> {
                if (!reachedEnd) {
                    // Not next to the history shown, which would get a gap. Something sent
                    // from here (or another device) brings the newest back, to show it.
                    if (update.message.isOutgoing) scope.launchLogged(TAG) { returnToNewest() }
                    return
                }
                messages[update.message.id] = update.message
                resolveSoon()
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                if (messages.remove(update.oldMessageId) == null && !reachedEnd) return
                messages[update.message.id] = update.message
            }
            is TdApi.UpdateMessageSendFailed -> {
                if (messages.remove(update.oldMessageId) == null && !reachedEnd) return
                messages[update.message.id] = update.message
            }
            is TdApi.UpdateMessageContent -> {
                messages[update.messageId]?.content = update.newContent
                if (foreground && update.messageId in visibleIds) loadFullRichMessage(update.messageId)
            }
            is TdApi.UpdateMessageEdited -> {
                messages[update.messageId]?.editDate = update.editDate
            }
            is TdApi.UpdateMessageInteractionInfo -> {
                val message = messages[update.messageId] ?: return
                message.interactionInfo = update.interactionInfo
                // Who reacted, by name and face.
                resolveSoon()
            }
            is TdApi.UpdateMessageUnreadReactions -> {
                // A reaction can arrive while its message stays on screen. Counts and choices
                // come separately in UpdateMessageInteractionInfo.
                if (foreground && update.messageId in visibleIds && update.unreadReactions.isNotEmpty()) {
                    markViewed(setOf(update.messageId))
                }
                return
            }
            is TdApi.UpdateDeleteMessages -> {
                // Messages only evicted from TDLib's cache still exist.
                if (!update.isPermanent) return
                update.messageIds.forEach { messages.remove(it) }
            }
            is TdApi.UpdateChatReadOutbox -> {
                lastReadOutboxMessageId = update.lastReadOutboxMessageId
            }
            else -> return
        }
        publish()
    }

    private var resolving: Job? = null
    private var resolveAgain = false

    /**
     * Looks up names and replied messages outside the update collector, which must never
     * wait for TDLib (updates would pile up behind it); runs once more if asked meanwhile.
     */
    private fun resolveSoon() {
        if (resolving?.isActive == true) {
            resolveAgain = true
            return
        }
        resolving = scope.launchLogged(TAG) {
            do {
                resolveAgain = false
                resolveReferences()
                publish()
            } while (resolveAgain)
        }
    }

    /** Loads what loaded messages refer to: sender and forward origin names, replied messages. */
    private suspend fun resolveReferences() {
        for (message in messages.values.toList()) {
            when (val sender = message.senderId) {
                is TdApi.MessageSenderUser -> resolveUserName(sender.userId)
                is TdApi.MessageSenderChat -> resolveChatName(sender.chatId)
            }
            // Who reacted, shown by face.
            message.interactionInfo?.reactions?.reactions?.forEach { reaction ->
                reaction.recentSenderIds.forEach { sender ->
                    when (sender) {
                        is TdApi.MessageSenderUser -> resolveUserName(sender.userId)
                        is TdApi.MessageSenderChat -> resolveChatName(sender.chatId)
                    }
                }
            }
            // Who an event is about: "Anna added Lea".
            when (val content = message.content) {
                is TdApi.MessageChatAddMembers -> content.memberUserIds.forEach { resolveUserName(it) }
                is TdApi.MessageChatDeleteMember -> resolveUserName(content.userId)
                is TdApi.MessageContact -> if (content.contact.userId != 0L) resolveUserName(content.contact.userId)
            }
            when (val origin = message.forwardInfo?.origin) {
                is TdApi.MessageOriginUser -> resolveUserName(origin.senderUserId)
                is TdApi.MessageOriginChat -> resolveChatName(origin.senderChatId)
                is TdApi.MessageOriginChannel -> resolveChatName(origin.chatId)
            }
            val replyTo = message.replyTo as? TdApi.MessageReplyToMessage ?: continue
            val known = replyTo.messageId in messages || replyTo.messageId in repliedMessages
            if (replyTo.chatId == chatId && !known) {
                val replied = try {
                    td.send(TdApi.GetRepliedMessage(chatId, message.id))
                } catch (e: TdException) {
                    continue // Deleted, or not accessible.
                }
                repliedMessages[replied.id] = replied
                (replied.senderId as? TdApi.MessageSenderUser)?.let { resolveUserName(it.userId) }
            }
        }
    }

    // A name that can't be loaded stays unknown; the message still shows.
    private suspend fun resolveUserName(userId: Long) {
        if (userId in senderNames) return
        val user = try {
            td.send(TdApi.GetUser(userId))
        } catch (e: TdException) {
            return
        }
        senderNames[userId] = user.fullName()
        user.profilePhoto?.let { senderPhotos[userId] = SenderPhoto(it.small.id, it.minithumbnail?.data) }
    }

    private suspend fun resolveChatName(chatId: Long) {
        if (chatId in senderNames) return
        val chat = try {
            td.send(TdApi.GetChat(chatId))
        } catch (e: TdException) {
            return
        }
        senderNames[chatId] = chat.title
        chat.photo?.let { senderPhotos[chatId] = SenderPhoto(it.small.id, it.minithumbnail?.data) }
    }

    private fun publish() {
        _history.value = ChatHistory(
            messages = messages.values.toList(),
            senderNames = senderNames.toMap(),
            senderPhotos = senderPhotos.toMap(),
            repliedMessages = repliedMessages.toMap(),
            lastReadOutboxMessageId = lastReadOutboxMessageId,
            reachedStart = reachedStart,
            reachedEnd = reachedEnd,
            version = ++version,
        )
    }

    private fun textContent(text: TdApi.FormattedText) = TdApi.InputMessageText(text, null, true)

    private companion object {
        const val TAG = "ChatSession"
        const val PAGE_SIZE = 50
        const val SCHEDULED_RELOAD_MS = 300L
        const val REACTORS_LIMIT = 50

        /** Newer messages loaded along with one jumped to; the rest of a page is older ones. */
        const val AROUND = 20
        const val SEARCH_LIMIT = 100
        const val REACTION_ROW_SIZE = 8
        const val ALBUM_SIZE = 10
    }
}
