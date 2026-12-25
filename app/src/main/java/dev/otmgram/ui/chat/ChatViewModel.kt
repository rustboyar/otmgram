package dev.otmgram.ui.chat

import android.annotation.SuppressLint
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.otmgram.R
import dev.otmgram.core.AppClock
import dev.otmgram.core.Strings
import dev.otmgram.core.knownMessage
import dev.otmgram.core.launchLogged
import dev.otmgram.core.location.LiveLocationSharing
import dev.otmgram.core.location.LocationSource
import dev.otmgram.core.log.AppLog
import dev.otmgram.core.media.AudioPlayer
import dev.otmgram.core.media.AudioState
import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.RecorderState
import dev.otmgram.core.media.VoiceRecorder
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.core.td.updates
import dev.otmgram.core.userMessage
import dev.otmgram.data.AppSettings
import dev.otmgram.data.ChatHistory
import dev.otmgram.data.ChatRepository
import dev.otmgram.data.DownloadsFolder
import dev.otmgram.data.FileRepository
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.FolderRepository
import dev.otmgram.data.MessageRepository
import dev.otmgram.data.NoRoomForShare
import dev.otmgram.data.OutgoingMedia
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SenderPhoto
import dev.otmgram.data.ShareTooLarge
import dev.otmgram.data.Sticker
import dev.otmgram.data.StickerRepository
import dev.otmgram.data.fullName
import dev.otmgram.data.isGroup
import dev.otmgram.data.isSavedMessages
import dev.otmgram.data.isService
import dev.otmgram.data.senderName
import dev.otmgram.data.summary
import dev.otmgram.di.ApplicationScope
import dev.otmgram.di.onMain
import dev.otmgram.ui.ChatRoute
import dev.otmgram.ui.IncomingShare
import dev.otmgram.ui.ProfileRoute
import dev.otmgram.ui.format.lastSeen
import dev.otmgram.ui.format.localDay
import dev.otmgram.ui.format.sendsAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val messageRepository: MessageRepository,
    private val chats: ChatRepository,
    private val folders: FolderRepository,
    private val stickerRepository: StickerRepository,
    private val outgoingMedia: OutgoingMedia,
    private val voiceRecorder: VoiceRecorder,
    private val locationSource: LocationSource,
    private val liveLocation: LiveLocationSharing,
    private val files: FileRepository,
    private val downloads: DownloadsFolder,
    private val td: TelegramClient,
    private val audioPlayer: AudioPlayer,
    private val positions: ChatPositions,
    private val appSettings: AppSettings,
    /** Develops picked photos in films, for the send preview. */
    val films: FilmPreviews,
    private val strings: Strings,
    private val clock: AppClock,
    @ApplicationScope appScope: CoroutineScope,
) : ViewModel() {

    /** For work that must finish even if the chat is left: sending, saving. */
    private val lasting = appScope.onMain()

    private val route = savedState.toRoute<ChatRoute>()
    val chatId: Long = route.chatId
    private val session = messageRepository.openChat(chatId, viewModelScope)

    private val _header = MutableStateFlow<ChatHeader?>(null)
    val header: StateFlow<ChatHeader?> = _header.asStateFlow()

    private val itemCache = ItemCache()
    private val premium = MutableStateFlow(false)

    /** Messages, newest first. */
    val messages: StateFlow<List<MessageItem>> = combine(session.history, _header, premium) { history, header, isPremium ->
        history.toItems(isGroup = header?.isGroup == true, strings, itemCache, isPremium)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Whether the messages shown reach the newest; not after jumping to an older one. */
    val atNewest: StateFlow<Boolean> = session.history.map { it.reachedEnd }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The recorder is one for the whole app: only the chat that started a recording shows, sends or discards it. */
    private val ownsRecording = MutableStateFlow(false)

    /** Voice message being recorded in this chat, or null. */
    val recording: StateFlow<RecorderState?> = combine(voiceRecorder.state, ownsRecording) { state, mine -> state.takeIf { mine } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The quality the send preview starts with. */
    val sendQuality: StateFlow<SendQuality> = appSettings.sendQuality.stateIn(viewModelScope, SharingStarted.Eagerly, SendQuality.HD)

    /** The film photos were last sent with, offered first. */
    val lastFilm: StateFlow<FilmLook.Stock?> = appSettings.lastFilm.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var sharedFiles: Map<Uri, File> = emptyMap()
    private var shareConfirmed = false

    /** Staged copies Telegram uploads from as they are, over every attempt at sending the share. */
    private val sharedUploads = mutableSetOf<String>()
    var copyingItem by mutableIntStateOf(0)
        private set
    var shareFailure by mutableStateOf<ShareFailure?>(null)
        private set
    val shareFailed: Boolean get() = shareFailure != null
    var sendingSharedText by mutableStateOf(false)
        private set

    fun reviewShare(share: IncomingShare) {
        if (share.items.isEmpty() || copyingItem != 0 || sharedFiles.isNotEmpty()) return
        copyingItem = 1
        shareFailure = null
        viewModelScope.launchLogged(TAG, onError = {
            shareFailure = when (it) {
                is ShareTooLarge -> ShareFailure.TooLarge
                is NoRoomForShare -> ShareFailure.NoRoom
                else -> ShareFailure.Other
            }
        }) {
            try {
                sharedFiles = outgoingMedia.stageShare(share.items) { copyingItem = it }
                val items = sharedFiles.keys.toList()
                outgoing.previewShare(items, share.text, outgoingMedia.allVisual(items))
            } finally {
                copyingItem = 0
            }
        }
    }

    fun sendSharedText(value: String) {
        if (sendingSharedText || value.isBlank()) return
        sendingSharedText = true
        shareFailure = null
        lasting.launchLogged(TAG, onError = { shareFailure = ShareFailure.Other }) {
            try {
                // This send deliberately leaves Telegram's existing draft intact.
                messageRepository.sendText(chatId, value)
                sharedTextSent = true
            } finally {
                sendingSharedText = false
            }
        }
    }

    var sharedTextSent by mutableStateOf(false)
        private set

    private fun attachmentCaption(caption: String): AttachmentCaption {
        if (sharedFiles.isNotEmpty()) shareConfirmed = true
        return outgoing.caption(caption, composer)
    }

    fun sendMedia(caption: String, quality: SendQuality, asFiles: Boolean) {
        val draft = outgoing.draft ?: return
        if (draft.items.isEmpty() || draft.preparingItem != null) return
        mentions.dismiss()
        val film = draft.items.mapNotNull { draft.edits[it]?.film }.lastOrNull()
        outgoing.sendMedia(attachmentCaption(caption), quality, asFiles)
        if (!asFiles && film != null) lasting.launch { appSettings.setLastFilm(film) }
    }

    fun sendFiles(caption: String) {
        mentions.dismiss()
        outgoing.sendFiles(attachmentCaption(caption))
    }

    /** Voice message being played, anywhere in the app. */
    val audio: StateFlow<AudioState?> = audioPlayer.state

    var menu by mutableStateOf<MessageMenu?>(null)
        private set

    /** Messages waiting for a delete confirmation. */
    var deleting by mutableStateOf<DeleteRequest?>(null)
        private set

    /** Messages to forward, with the folder chats they can go to. */
    var forwarding by mutableStateOf<ForwardRequest?>(null)
        private set

    /** Unread messages when the chat was opened, for the "new since you left" line. */
    var unreadMark by mutableStateOf<UnreadMark?>(null)
        private set

    /** The list's rows, newest first: messages, albums and the lines between; made off the main thread. */
    internal val rows: StateFlow<List<ListRow>> = combine(messages, snapshotFlow { unreadMark }) { items, mark -> buildRows(items, mark) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The input bar: what's typed, and whether it's a new message, a reply or an edit. */
    val composer = DraftComposer(
        viewModelScope,
        initialText = savedState.get<String>(DRAFT_KEY).orEmpty(),
        initialReplyId = savedState[DRAFT_REPLY_KEY],
        keep = { savedState[DRAFT_KEY] = it },
        saveToTelegram = { draft -> td.sendIgnoringResult(TdApi.SetChatDraftMessage(chatId, null, draft)) },
        send = { mode, text, sendAt ->
            when (mode) {
                Composer.New -> session.sendText(text, sendAt = sendAt)
                is Composer.Reply -> session.sendText(text, replyToMessageId = mode.messageId, sendAt = sendAt)
                is Composer.Edit -> {
                    if (mode.message.media != null) session.editCaption(mode.message.id, text) else session.editText(mode.message.id, text)
                }
            }
        },
        onError = {
            AppLog.w(TAG, "Sending failed", it)
            showError(it)
        },
    )

    init {
        viewModelScope.launch {
            snapshotFlow { composer.draftReplyId }.collect { savedState[DRAFT_REPLY_KEY] = it }
        }
    }

    /** Members to mention while an "@…" is typed; groups only. */
    val mentions = MentionPicker(viewModelScope) { query ->
        if (_header.value?.isGroup != true) return@MentionPicker emptyList()
        val myId = td.send(TdApi.GetMe()).id
        td.send(TdApi.SearchChatMembers(chatId, query, MENTION_LIMIT, null)).members.mapNotNull { member ->
            val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId?.takeIf { it != myId } ?: return@mapNotNull null
            when (member.status) {
                is TdApi.ChatMemberStatusLeft, is TdApi.ChatMemberStatusBanned -> return@mapNotNull null
                else -> Unit
            }
            val user = td.send(TdApi.GetUser(userId))
            MentionCandidate(
                userId = userId,
                name = user.fullName().ifEmpty { return@mapNotNull null },
                username = user.usernames?.activeUsernames?.firstOrNull(),
                photoFileId = user.profilePhoto?.small?.id,
                minithumbnail = user.profilePhoto?.minithumbnail?.data,
            )
        }
    }

    /** What's typed: to the input bar, and to the members to mention. */
    fun type(text: String) {
        composer.type(text)
        mentions.update(text)
    }

    fun mention(candidate: MentionCandidate) {
        composer.mention(candidate)
        mentions.dismiss()
    }

    /** The first unread message, to open the chat at; null once there or if none. */
    var openAt by mutableStateOf<Long?>(null)
        private set

    /** Where the chat was left last time, to open it there instead; null once there or if none. */
    var openPosition by mutableStateOf<ChatPosition?>(null)
        private set

    /** False until the chat shows where it opens; nothing is marked read before. */
    var positioned by mutableStateOf(false)
        private set

    /** One-time message: an error or a confirmation. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** Message to scroll to, consumed by the screen. */
    var scrollTarget by mutableStateOf<Long?>(null)
        private set

    val bookmarks = appSettings.bookmarks(chatId).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun bookmark(item: MessageItem) {
        menu = null
        action {
            val added = appSettings.toggleBookmark(chatId, item.id)
            notice = strings.get(if (added) R.string.bookmark_added else R.string.bookmark_removed)
            if (search.filter.kind == SearchKind.Bookmarks) search.reload()
        }
    }

    suspend fun findSenders(query: String): List<Pair<Long, String>> =
        td.send(TdApi.SearchChatMembers(chatId, query, 50, null)).members.mapNotNull {
            val id = (it.memberId as? TdApi.MessageSenderUser)?.userId ?: return@mapNotNull null
            id to td.send(TdApi.GetUser(id)).fullName()
        }

    fun jumpToDay(day: java.time.LocalDate) = search.jumpToDay(day) {
        val end = day.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond() - 1
        val message = try {
            td.send(TdApi.GetChatMessageByDate(chatId, end.toInt()))
        } catch (e: TdException) {
            // Nothing that early: the chat's first message is the nearest there is.
            if (e.error.code != 404) throw e
            session.oldestMessage() ?: throw e
        }
        jumpTo(message.id)
        val landed = localDay(message.date)
        if (landed != day) {
            val format = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
            notice = strings.get(R.string.search_date_nearest, day.format(format), landed.format(format))
        }
        landed
    }

    private fun List<TdApi.Message>.asResults(): List<SearchResult> {
        val names = session.history.value.senderNames
        return map { SearchResult(it.id, names[it.senderKey()], it.summary(strings), it.date) }
    }

    suspend fun bookmarkedMessages(query: String = "", sender: Long? = null): List<SearchResult> =
        appSettings.bookmarks(chatId).first().sortedDescending().chunked(100).flatMap { ids ->
            td.send(TdApi.GetMessages(chatId, ids.toLongArray())).messages.filterNotNull()
        }.filter { sender == null || it.senderKey() == sender }.asResults().filter { it.text.contains(query, ignoreCase = true) }

    /** Find in chat. */
    val search = ChatSearch(
        viewModelScope,
        search = { query, filter, from ->
            if (filter.kind == SearchKind.Bookmarks) {
                SearchPage(bookmarkedMessages(query, filter.sender?.first))
            } else {
                val page = session.search(query, filter.sender?.first, filter.kind.tdFilter(), from)
                SearchPage(page.messages.toList().asResults(), page.nextFromMessageId, page.totalCount)
            }
        },
        show = ::show,
        onError = ::showError,
    )

    /** Messages selected to copy, forward or delete. */
    val selection = ChatSelection(properties = session::properties, messages = { this.messages.value })

    init {
        viewModelScope.launch { messages.collect(selection::reconcile) }
    }

    val stickers = StickerPanel(viewModelScope, stickerRepository::tabs, stickerRepository::stickers, ::showError)

    /** Picked media and files in the send preview. */
    val outgoing = OutgoingQueue<Uri>(
        viewModelScope,
        lasting,
        estimate = outgoingMedia::estimate,
        prepareMedia = { uri, caption, quality, edits -> outgoingMedia.fromGallery(uri, caption, quality, edits, sharedFiles[uri]) },
        prepareFile = { uri, caption -> outgoingMedia.document(uri, caption, sharedFiles[uri]) },
        send = { contents, replyTo, accepted ->
            sharedUploads += outgoingMedia.localPaths(contents)
            session.sendMedia(contents, replyTo, accepted)
            // Telegram has them all: shared originals that were compressed into other files aren't needed again.
            val spare = sharedFiles.values.filter { it.path !in sharedUploads }
            if (spare.isNotEmpty()) withContext(Dispatchers.IO) { outgoingMedia.discardShare(spare) }
        },
        onError = ::attachmentError,
        explain = { it.knownMessage(strings) },
    )

    private fun attachmentError(error: Exception) {
        AppLog.w(TAG, "Attachment failed", error)
        if (outgoing.draft?.failure == null) notice = error.userMessage(strings, R.string.media_attachment_failed)
    }

    init {
        action {
            try {
                val chat = td.send(TdApi.GetChat(chatId))
                val me = td.send(TdApi.GetMe())
                val myId = me.id
                premium.value = me.isPremium
                viewModelScope.launch {
                    td.updates { it is TdApi.UpdateUser && it.user.id == myId }.collect {
                        premium.value = (it as TdApi.UpdateUser).user.isPremium
                    }
                }
                val saved = chat.isSavedMessages(myId)
                _header.value = ChatHeader(
                    title = if (saved) strings.get(R.string.saved_messages) else chat.title,
                    isGroup = chat.isGroup,
                    subtitle = if (saved) null else subtitle(chat),
                    photoFileId = chat.photo?.small?.id,
                    minithumbnail = chat.photo?.minithumbnail?.data,
                    isSavedMessages = saved,
                    profile = if (saved) null else when (val type = chat.type) {
                        is TdApi.ChatTypePrivate -> ProfileRoute(userId = type.userId)
                        is TdApi.ChatTypeBasicGroup, is TdApi.ChatTypeSupergroup -> ProfileRoute(chatId = chat.id)
                        else -> null
                    },
                )
                composer.restore(chat.draftMessage) { id -> messages.value.find { it.id == id } }
                composer.pendingReplyId?.let(::showDraftReply)
                if (chat.unreadCount > 0) unreadMark = UnreadMark(chat.lastReadInboxMessageId, chat.unreadCount)
                // A message to open at (found in a search): around it, marked for a moment.
                val target = route.messageId.takeIf { it != 0L }?.takeIf { id ->
                    session.loadUntil(id, maxPages = POSITION_MAX_PAGES) || session.jumpTo(id)
                }
                // Else where it was left, if that message is still there: loaded with the
                // newest ones if it's close to them, else on its own, as after a jump.
                val left = if (target != null) null else positions[chatId]?.takeIf { left ->
                    session.loadUntil(left.messageId, maxPages = POSITION_MAX_PAGES) || session.jumpTo(left.messageId)
                }
                if (target != null) {
                    if (route.viewerAction != null && savedState.get<Boolean>("handledViewer") != true) {
                        savedState["handledViewer"] = true
                        viewerAction(target, route.viewerAction)
                    }
                    flashOnArrival = target
                    scrollTarget = target
                } else if (left != null) {
                    openPosition = left
                } else if (chat.unreadCount > 0) {
                    // Open at the first unread message: opening at the newest would mark them all
                    // read, seen or not (Telegram marks everything up to the newest one viewed).
                    session.loadUntil(chat.lastReadInboxMessageId, maxPages = FIRST_UNREAD_MAX_PAGES)
                    openAt = session.history.value.messages.filter { it.id > chat.lastReadInboxMessageId }.minOfOrNull { it.id }
                }
            } finally {
                // Nothing to open at (or it failed): mark what's on screen as usual.
                if (openAt == null && openPosition == null && scrollTarget == null) positioned = true
            }
        }
    }

    /**
     * The draft replies to a message that wasn't loaded when the draft came back (none is, that
     * early): shown once it is, or fetched on its own if it's further back than what loads.
     */
    private fun showDraftReply(messageId: Long) {
        viewModelScope.launchLogged(TAG) {
            val loaded = withTimeoutOrNull(DRAFT_REPLY_WAIT_MS) { messages.mapNotNull { list -> list.find { it.id == messageId } }.first() }
            val message = loaded ?: session.message(messageId)?.let {
                ChatHistory(listOf(it), session.history.value.senderNames).toItems(header.value?.isGroup == true, strings).firstOrNull()
            }
            message?.let(composer::replyTo)
        }
    }

    init {
        viewModelScope.launch {
            audioPlayer.failures.collect { fileId ->
                val inThisChat = messages.value.any { (it.media as? MessageMedia.VoiceNote)?.fileId == fileId }
                if (inThisChat) notice = strings.get(R.string.notice_voice_cant_play)
            }
        }
    }

    fun loadOlder() = action { session.loadOlder() }

    fun loadNewer() = action { session.loadNewer() }

    /** Back to the newest messages after jumping to an older one. */
    fun returnToNewest() = action { session.returnToNewest() }

    /** The chat is shown at [openAt] or [openPosition]. */
    fun opened() {
        openAt = null
        openPosition = null
        positioned = true
    }

    /** Scrolled to [position]; null at the newest messages, where a chat opens anyway. */
    fun leaveAt(position: ChatPosition?) {
        if (positioned) positions[chatId] = position
    }

    /** Called with the ids of messages currently on screen. */
    fun onMessagesVisible(ids: Set<Long>) = session.setVisibleMessages(ids)

    /** "3 members", "online", "last seen recently". */
    private suspend fun subtitle(chat: TdApi.Chat): String? = when (val type = chat.type) {
        is TdApi.ChatTypeBasicGroup -> members(td.send(TdApi.GetBasicGroup(type.basicGroupId)).memberCount)
        is TdApi.ChatTypeSupergroup -> members(td.send(TdApi.GetSupergroup(type.supergroupId)).memberCount)
        is TdApi.ChatTypePrivate -> {
            val user = td.send(TdApi.GetUser(type.userId))
            if (user.type is TdApi.UserTypeBot) strings.get(R.string.status_bot) else lastSeen(user.status, strings, clock = clock.format.value)
        }
        else -> null
    }

    private fun members(count: Int) = if (count <= 0) null else strings.plural(R.plurals.members, count, count)

    /** The menu of [message], acting on all of [album] where it can (forward, select, delete). */
    fun openMenu(message: MessageItem, album: List<MessageItem> = listOf(message)) {
        if (message.isService) return
        if (selection.isActive) {
            selection.toggle(album)
            return
        }
        action {
            // Asked all at once: one after another, the menu took a noticeable moment.
            val (properties, reactions, pinned) = coroutineScope {
                val properties = async { session.properties(message.id) }
                val reactions = async {
                    try {
                        session.availableReactions(message.id)
                    } catch (e: TdException) {
                        emptyList() // Reactions disabled in this chat.
                    }
                }
                val pinned = async { session.isPinned(message.id) }
                Triple(properties.await(), reactions.await(), pinned.await())
            }
            menu = MessageMenu(
                message = message,
                messageIds = album.map { it.id },
                reactions = reactions,
                canReply = properties.canBeReplied,
                canForward = properties.canBeForwarded,
                canEdit = properties.canBeEdited && message.hasEditableText,
                canDeleteForSelf = properties.canBeDeletedOnlyForSelf,
                canDeleteForEveryone = properties.canBeDeletedForAllUsers,
                canSave = message.media is MessageMedia.Document,
                canCopy = message.text.isNotEmpty() && !message.isMediaPlaceholder,
                canPin = properties.canBePinned,
                isPinned = properties.canBePinned && pinned,
            )
        }
    }

    /** Follow the open menu's message, cancelling a stale lookup if the reactions change. */
    suspend fun watchReactors(messageId: Long) {
        session.history.map { history ->
            history.messages.find { it.id == messageId }?.interactionInfo?.reactions
        }.distinctUntilChanged().collectLatest { reactions ->
            val current = menu?.takeIf { it.message.id == messageId } ?: return@collectLatest
            menu = current.copy(reactedBy = emptyList())
            if (reactions != null) loadReactors(messageId)
        }
    }

    private suspend fun loadReactors(messageId: Long) {
        val reactors = session.reactors(messageId)
        val names = session.history.value.senderNames
        val photos = session.history.value.senderPhotos
        val reactedBy = reactors.mapNotNull { (sender, type) ->
            val emoji = (type as? TdApi.ReactionTypeEmoji)?.emoji ?: return@mapNotNull null
            val key = sender.key()
            val name = names[key] ?: try {
                td.senderName(sender)
            } catch (e: TdException) {
                null
            }
            val photo = photos[key] ?: senderPhoto(sender)
            Reactor(MessageSender(key, name.orEmpty(), photo?.fileId, photo?.minithumbnail), emoji)
        }
        menu?.takeIf { it.message.id == messageId }?.let { menu = it.copy(reactedBy = reactedBy) }
    }

    private suspend fun senderPhoto(sender: TdApi.MessageSender): SenderPhoto? = try {
        when (sender) {
            is TdApi.MessageSenderUser -> td.send(TdApi.GetUser(sender.userId)).profilePhoto?.let { SenderPhoto(it.small.id, it.minithumbnail?.data) }
            is TdApi.MessageSenderChat -> td.send(TdApi.GetChat(sender.chatId)).photo?.let { SenderPhoto(it.small.id, it.minithumbnail?.data) }
            else -> null
        }
    } catch (e: TdException) {
        null
    }

    /** What [message]'s voice controls do; playing it marks it listened. */
    fun voiceActions(message: MessageItem) = VoiceActions(
        toggle = { fileId, path ->
            audioPlayer.toggle(fileId, path)
            markContentOpened(message)
        },
        seek = { fileId, path, fraction ->
            audioPlayer.seek(fileId, path, fraction)
            markContentOpened(message)
        },
        nextSpeed = audioPlayer::nextSpeed,
    )

    /** Marks voice and video messages as listened/viewed. */
    fun markContentOpened(message: MessageItem) {
        action { td.send(TdApi.OpenMessageContent(chatId, message.id)) }
    }

    fun closeMenu() {
        menu = null
    }

    fun saveToDownloads(message: MessageItem) {
        menu = null
        val document = message.media as? MessageMedia.Document ?: return
        notice = strings.get(R.string.notice_downloading, document.name)
        lasting.launchLogged(TAG, onError = ::showError) {
            downloads.save(File(files.downloadNow(document.fileId)), document.name, document.mimeType)
            notice = strings.get(R.string.notice_saved_to_downloads)
        }
    }

    fun react(message: MessageItem, emoji: String) {
        menu = null
        action { session.toggleReaction(message.id, emoji) }
    }

    fun toggleReaction(message: MessageItem, chip: ReactionChip) {
        val emoji = chip.emoji ?: return
        action { session.toggleReaction(message.id, emoji) }
    }

    fun submitChoices(message: MessageItem, selected: Set<Int>) = action {
        // Recheck the latest permissions and task state before sending a delta from the UI.
        val choices = session.history.value.messages.firstOrNull { it.id == message.id }?.content?.choices(premium.value) ?: return@action
        val shown = message.choices ?: return@action
        if (!choices.enabled || !shown.enabled || choices.tasks != shown.tasks) return@action
        if (choices.rows.associate { it.id to it.checked } != shown.rows.associate { it.id to it.checked }) return@action
        try {
            if (choices.tasks) {
                val done = choices.rows.filter { it.checked }.map { it.id }.toSet()
                td.send(TdApi.MarkChecklistTasksAsDone(chatId, message.id, (selected - done).toIntArray(), (done - selected).toIntArray()))
            } else {
                td.send(TdApi.SetPollAnswer(chatId, message.id, selected.sorted().toIntArray()))
            }
        } catch (e: TdException) {
            notice = strings.get(
                when {
                    !choices.tasks -> R.string.poll_failed
                    e.error.message == "PREMIUM_ACCOUNT_REQUIRED" -> R.string.checklist_premium
                    else -> R.string.checklist_failed
                },
            )
        }
    }

    fun sendSticker(sticker: Sticker) {
        stickers.close()
        composer.sendWithReply { replyId -> session.sendSticker(sticker, replyToMessageId = replyId) }
    }

    /** Starts recording a voice message; the microphone permission must be granted. */
    fun startVoice() {
        if (voiceRecorder.busy && !ownsRecording.value) {
            notice = strings.get(R.string.notice_recording_elsewhere)
            return
        }
        try {
            voiceRecorder.start()
            ownsRecording.value = true
        } catch (e: Exception) {
            ownsRecording.value = false
            voiceRecorder.cancel()
            AppLog.w(TAG, "Voice recording didn't start", e)
            notice = e.userMessage(strings, R.string.notice_cant_record)
        }
    }

    var review by mutableStateOf<dev.otmgram.core.media.VoiceRecording?>(null)
        private set

    fun reviewVoice() {
        if (ownsRecording.value) review = stopOwnRecording()
    }

    private fun stopOwnRecording(): dev.otmgram.core.media.VoiceRecording? {
        if (!ownsRecording.value) return null
        ownsRecording.value = false
        return voiceRecorder.stop()
    }

    fun listen() {
        review?.let { audioPlayer.toggle(-1, it.file.path) }
    }

    fun sendVoice() {
        val recording = review ?: stopOwnRecording() ?: return
        audioPlayer.stop(-1)
        review = null
        composer.sendWithReply { session.sendVoice(recording, it) }
    }

    fun cancelVoice() {
        audioPlayer.stop(-1)
        review?.file?.delete()
        review = null
        if (ownsRecording.value) {
            ownsRecording.value = false
            voiceRecorder.cancel()
        }
    }

    override fun onCleared() {
        // Once confirmed these are outgoing files. Preparation and TDLib uploads outlive the chat.
        if (!shareConfirmed && sharedFiles.isNotEmpty()) {
            lasting.launch(Dispatchers.IO) { outgoingMedia.discardShare(sharedFiles.values) }
        }
        composer.save()
        if (ownsRecording.value || review != null) cancelVoice()
    }

    /** Sending where you are; the screen asks for the location permission first. */
    @SuppressLint("MissingPermission")
    val location = ChatLocation(
        viewModelScope,
        chatId,
        current = locationSource::current,
        lastKnown = locationSource::lastKnown,
        replyTarget = { composer.replyId },
        send = { point, replyId ->
            session.sendLocation(point.latitude, point.longitude, point.accuracy.toDouble(), replyId)
            replyId?.let(composer::sentReply)
        },
        liveShare = liveLocation.share,
        liveFailures = liveLocation.failures,
        startSharing = { period -> composer.sendWithReply { liveLocation.start(chatId, header.value?.title.orEmpty(), period, it) } },
        stopSharing = liveLocation::stop,
        strings = strings,
        notify = { notice = it },
        onError = ::showError,
    )

    /** Scrolls to [messageId], loading older history as needed. */
    private fun show(messageId: Long) {
        action {
            if (session.jumpTo(messageId)) scrollTarget = messageId else notice = strings.get(R.string.notice_message_not_found)
        }
    }

    /** Message briefly marked after jumping to it, so the eye finds it. */
    var flashed by mutableStateOf<Long?>(null)
        private set

    /** Jumped to, to mark once the list is there: loading older history can take a while. */
    private var flashOnArrival: Long? = null

    /** Shows a message replied to, or a pinned one, marking it for a moment. */
    fun jumpTo(messageId: Long) {
        flashOnArrival = messageId
        show(messageId)
    }

    /** Messages scheduled in this chat, the soonest first. */
    val scheduled: StateFlow<List<ScheduledMessage>> = session.scheduled.map { list ->
        val items = ChatHistory(messages = list).toItems(isGroup = false, strings)
        items.zip(list) { item, message -> ScheduledMessage(item, (message.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: 0) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var scheduledOpen by mutableStateOf(false)
        private set

    init {
        // The last one sent or deleted: nothing left to list.
        viewModelScope.launch { scheduled.collect { if (it.isEmpty()) scheduledOpen = false } }
    }

    /** What a send time is being picked for; null when none is. */
    var scheduling by mutableStateOf<ScheduleTarget?>(null)
        private set

    fun openScheduled() {
        scheduledOpen = true
    }

    fun closeScheduled() {
        scheduledOpen = false
    }

    /** A long press on send: when to send what's typed. */
    fun askSendLater() {
        scheduling = ScheduleTarget.Draft
    }

    fun askChangeTime(messageId: Long) {
        scheduledOpen = false
        scheduling = ScheduleTarget.Message(messageId)
    }

    fun cancelScheduling() {
        scheduling = null
    }

    /** Sends what's typed at [sendAt], or moves a scheduled message there. */
    fun scheduleAt(sendAt: Int) {
        val target = scheduling ?: return
        scheduling = null
        if (sendAt <= System.currentTimeMillis() / 1000 + MIN_SCHEDULE_AHEAD_S) {
            notice = strings.get(R.string.scheduled_in_past)
            return
        }
        when (target) {
            ScheduleTarget.Draft -> composer.send(sendAt)
            is ScheduleTarget.Message -> action { session.reschedule(target.messageId, sendAt) }
        }
        notice = strings.get(R.string.scheduled_for, sendsAt(sendAt, strings, clock = clock.format.value))
    }

    fun sendScheduledNow(messageId: Long) = action { session.sendScheduledNow(messageId) }

    fun deleteScheduled(messageId: Long) = action { session.delete(listOf(messageId), forEveryone = true) }

    /** Edits a scheduled message's text in the input bar. */
    fun editScheduled(message: MessageItem) {
        scheduledOpen = false
        composer.edit(message)
    }

    /** Pinned messages, for the bar above the messages and its list. */
    val pinned = PinnedMessages(
        viewModelScope,
        load = {
            val names = session.history.value.senderNames
            try {
                session.pinned().map { SearchResult(it.id, names[it.senderKey()], it.summary(strings), it.date) }
            } catch (e: TdException) {
                emptyList()
            }
        },
        changes = td.updates { it is TdApi.UpdateMessageIsPinned && it.chatId == chatId }.map { },
        show = ::jumpTo,
        onError = { AppLog.w(TAG, "Loading pinned messages failed", it) },
    )

    fun togglePin(menu: MessageMenu) {
        this.menu = null
        action { session.setPinned(menu.message.id, !menu.isPinned) }
    }

    fun scrolled() {
        val target = scrollTarget
        scrollTarget = null
        // Opened at a found message: shown now.
        positioned = true
        if (target == null || target != flashOnArrival) return
        flashOnArrival = null
        viewModelScope.launch {
            flashed = target
            delay(FLASH_MS)
            if (flashed == target) flashed = null
        }
    }

    fun reply(message: MessageItem) {
        menu = null
        selection.clear()
        if (search.isOpen) search.close()
        composer.reply(message)
    }

    fun edit(message: MessageItem) {
        menu = null
        selection.clear()
        // The input bar is hidden while searching: an edit started there would be invisible.
        if (search.isOpen) search.close()
        composer.edit(message)
    }

    fun askDelete(menu: MessageMenu) {
        this.menu = null
        deleting = DeleteRequest(
            messageIds = menu.messageIds,
            quote = menu.message.previewText.takeIf { it.isNotEmpty() && !menu.message.isMediaPlaceholder },
            canDeleteForSelf = menu.canDeleteForSelf,
            canDeleteForEveryone = menu.canDeleteForEveryone,
        )
    }

    /** Asks to delete the selected messages. */
    fun askDeleteSelected() = action {
        val request = selection.deleteRequest()
        if (request == null) notice = strings.get(R.string.notice_cant_delete) else deleting = request
    }

    fun delete(forEveryone: Boolean) {
        val request = deleting ?: return
        deleting = null
        selection.clear()
        action { session.delete(request.messageIds, forEveryone) }
    }

    /** Sends a failed message again. */
    fun retry(message: MessageItem) = action { session.resend(listOf(message.id)) }

    /** Deletes a message that failed to send; it exists only on this device. */
    fun discard(message: MessageItem) = action { session.delete(listOf(message.id), forEveryone = false) }

    /** A long press: starts selecting with [messages] (one, or an album's); while selecting, toggles them. */
    fun startSelecting(messages: List<MessageItem>) {
        if (messages.any { it.isService }) return
        if (selection.isActive) selection.toggle(messages) else selection.start(messages.map { it.id })
    }

    /** Starts selecting messages, with the menu's selected. */
    fun select(menu: MessageMenu) {
        this.menu = null
        selection.start(menu.messageIds)
    }

    fun cancelDelete() {
        deleting = null
    }

    fun viewerAction(id: Long, actionName: String) = action {
        val props = session.properties(id)
        val item = session.history.value.toItems(header.value?.isGroup == true, strings).find { it.id == id }
        if (item == null) {
            notice = strings.get(R.string.notice_message_not_found)
            return@action
        }
        when (actionName) {
            "reply" -> if (props.canBeReplied) reply(item)
            "forward" -> if (props.canBeForwarded) forward(listOf(id))
            "delete" -> if (props.canBeDeletedOnlyForSelf || props.canBeDeletedForAllUsers) {
                deleting = DeleteRequest(listOf(id), item.previewText.takeIf { it.isNotEmpty() }, props.canBeDeletedOnlyForSelf, props.canBeDeletedForAllUsers)
            }
        }
    }

    fun startForward(menu: MessageMenu) {
        this.menu = null
        forward(menu.messageIds)
    }

    fun forwardSelected() = forward(selection.selected.toList())

    private fun forward(ids: List<Long>) {
        action {
            val folderId = folders.selectedFolderId.filterNotNull().first()
            val targets = chats.folderChats(folderId).first().map {
                ForwardTarget(
                    chatId = it.chat.id,
                    title = if (it.isSavedMessages) strings.get(R.string.saved_messages) else it.chat.title,
                    photoFileId = it.chat.photo?.small?.id,
                    minithumbnail = it.chat.photo?.minithumbnail?.data,
                    isSavedMessages = it.isSavedMessages,
                )
            }
            // A photo, video or file with text: its caption can be left out.
            val hasCaptions = messages.value.any { it.id in ids && it.media != null && it.text.isNotEmpty() }
            forwarding = ForwardRequest(ids, targets, hasCaptions)
        }
    }

    fun forward(target: ForwardTarget, options: ForwardOptions = ForwardOptions()) {
        val ids = forwarding?.messageIds ?: return
        forwarding = null
        selection.clear()
        action {
            session.forward(ids, target.chatId, asCopies = options.hideSender, withoutCaptions = options.hideCaptions)
            notice = strings.get(R.string.notice_forwarded, target.title)
        }
    }

    fun cancelForward() {
        forwarding = null
    }

    fun noticeShown() {
        notice = null
    }

    private fun showError(e: Exception) {
        notice = e.userMessage(strings)
    }

    /** Runs [block]; any failure becomes a notice instead of a crash. */
    private fun action(onFailure: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launchLogged(TAG, onError = {
            notice = it.userMessage(strings)
            onFailure()
        }) { block() }
    }
}

/** Why shared items couldn't be made ready to send. */
enum class ShareFailure { Other, TooLarge, NoRoom }

private const val TAG = "ChatViewModel"

private const val DRAFT_KEY = "draft"
private const val DRAFT_REPLY_KEY = "draftReply"

/** How long a draft's reply waits for its message to load with the others before it's fetched. */
private const val DRAFT_REPLY_WAIT_MS = 1_500L

/** Opening at the first unread loads history back to it, but not further than this. */
private const val FIRST_UNREAD_MAX_PAGES = 10

/** A scheduled message must be at least this far ahead; Telegram refuses one in the past. */
private const val MIN_SCHEDULE_AHEAD_S = 30

/** How far back a chat's last place is loaded along with the newest messages, in pages. */
private const val POSITION_MAX_PAGES = 4

/** How long a message jumped to stays marked. */
private const val FLASH_MS = 2_500L

/** Members listed to mention, best matches first. */
private const val MENTION_LIMIT = 20
