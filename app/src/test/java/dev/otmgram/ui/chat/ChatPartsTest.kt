package dev.otmgram.ui.chat

import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import dev.otmgram.data.Sticker
import dev.otmgram.data.StickerTab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The parts of an open chat that hold their own state: search, selection, stickers, sending. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatPartsTest {

    private fun item(id: Long, text: String = "m$id", sender: String? = null, service: Boolean = false) = MessageItem(
        id = id, isOutgoing = false, isService = service, senderName = sender, forwardedFrom = null, replyTo = null,
        text = text, media = null, isMediaPlaceholder = false, date = 0, isEdited = false, status = null, reactions = emptyList(),
    )

    private fun result(id: Long) = SearchResult(id, null, "m$id", 0)

    // Search

    @Test
    fun `a sender and file filter works with no text and can be reselected`() = runTest {
        val filter = SearchFilter(SearchKind.Files, 15L to "Test")
        val searches = mutableListOf<SearchFilter>()
        val search = ChatSearch(backgroundScope, { _, value, _ -> searches += value; SearchPage(listOf(result(5))) }, {}, {})
        search.open()
        search.filterBy(filter)
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        search.filterBy(filter)
        assertEquals(listOf(result(5)), search.results)
        assertEquals(listOf(filter), searches)
        search.close()
        search.open()
        assertEquals(SearchFilter(), search.filter)
        assertNull(search.results)
    }

    @Test
    fun `search waits for typing to stop, then shows the newest match`() = runTest {
        val queries = mutableListOf<String>()
        val shown = mutableListOf<Long>()
        val search = ChatSearch(backgroundScope, { query, _, _ -> queries += query; SearchPage(listOf(result(3), result(2), result(1))) }, { shown += it }, {})
        search.open()
        search.type("sa")
        advanceTimeBy(100)
        search.type("saturday ")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        runCurrent()
        assertEquals(listOf("saturday"), queries)
        assertEquals(listOf(3L), shown)
    }

    @Test
    fun `stepping goes older and newer within the matches`() = runTest {
        val shown = mutableListOf<Long>()
        val search = ChatSearch(backgroundScope, { _, _, _ -> SearchPage(listOf(result(3), result(2))) }, { shown += it }, {})
        search.type("x")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        runCurrent()
        search.step(1)
        search.step(1) // Already the oldest.
        search.step(-1)
        assertEquals(listOf(3L, 2L, 3L), shown)
    }

    @Test
    fun `closing forgets query and results`() = runTest {
        val search = ChatSearch(backgroundScope, { _, _, _ -> SearchPage(listOf(result(1))) }, {}, {})
        search.type("x")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        runCurrent()
        search.close()
        assertFalse(search.isOpen)
        assertNull(search.results)
    }

    @Test
    fun `a failed search is reported, not thrown, and shows no matches`() = runTest {
        val errors = mutableListOf<Exception>()
        val search = ChatSearch(backgroundScope, { _, _, _ -> error("offline") }, {}, { errors += it })
        search.type("x")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        runCurrent()
        assertEquals(1, errors.size)
        assertEquals(emptyList<SearchResult>(), search.results)
    }

    @Test
    fun `older matches use the returned cursor and deduplicate overlapping pages`() = runTest {
        val requested = mutableListOf<Long>()
        val shown = mutableListOf<Long>()
        val search = ChatSearch(backgroundScope, { _, _, from ->
            requested += from
            when (from) {
                0L -> SearchPage((200L downTo 101L).map(::result), 91)
                91L -> SearchPage(listOf(result(101)), 73)
                else -> SearchPage(listOf(result(100), result(99)))
            }
        }, { shown += it }, { throw it })
        search.type("sunset")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        assertTrue(search.hasMore)
        repeat(100) { search.step(1) }
        search.step(1)
        runCurrent()
        assertEquals(listOf(0L, 91L, 73L), requested)
        assertEquals(102, search.results?.size)
        assertEquals(100L, shown.last())
        assertFalse(search.hasMore)
        search.step(-1)
        assertEquals(101L, shown.last())
    }

    @Test
    fun `changing search cancels a pending next page and clears its cursor`() = runTest {
        val search = ChatSearch(backgroundScope, { text, _, from ->
            if (from != 0L) delay(1000)
            if (text == "old") SearchPage(listOf(result(10)), 9) else SearchPage(listOf(result(3)))
        }, {}, { throw it })
        search.type("old")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        search.step(1)
        runCurrent()
        assertTrue(search.loadingMore)
        search.type("new")
        advanceTimeBy(2000)
        assertEquals(listOf(result(3)), search.results)
        assertFalse(search.hasMore)
        assertFalse(search.loadingMore)
    }

    @Test
    fun `a calendar jump keeps filters text and the selected match`() = runTest {
        val shown = mutableListOf<Long>()
        val search = ChatSearch(backgroundScope, { _, _, _ -> SearchPage(listOf(result(5), result(4))) }, { shown += it }, { throw it })
        val filter = SearchFilter(SearchKind.Files, 42L to "Maya")
        search.type("trip")
        search.filterBy(filter)
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        search.step(1)
        val day = LocalDate.of(2026, 3, 29)
        search.jumpToDay(day) {
            shown += 77L
            null
        }
        runCurrent()
        assertEquals(day, search.day)
        assertEquals("trip", search.query)
        assertEquals(filter, search.filter)
        assertEquals(1, search.index)
        search.returnToMatch()
        assertEquals(listOf(5L, 4L, 77L, 4L), shown)
        assertNull(search.day)
    }

    @Test
    fun `late first results cannot pull the user away from a calendar jump`() = runTest {
        val shown = mutableListOf<Long>()
        val search = ChatSearch(backgroundScope, { _, _, _ -> SearchPage(listOf(result(1))) }, { shown += it }, { throw it })
        search.type("trip")
        search.jumpToDay(LocalDate.of(2026, 10, 25)) {
            shown += 55L
            null
        }
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        assertEquals(listOf(55L), shown)
        search.returnToMatch()
        assertEquals(listOf(55L, 1L), shown)
    }

    // Pinned messages

    @Test
    fun `the pinned bar goes from the newest to older ones, then around`() = runTest {
        val shown = mutableListOf<Long>()
        val pinned = PinnedMessages(backgroundScope, { listOf(result(3), result(2), result(1)) }, emptyFlow(), { shown += it }, {})
        runCurrent()
        repeat(4) { pinned.showNext() }
        assertEquals(listOf(3L, 2L, 1L, 3L), shown)
    }

    @Test
    fun `picking one from the list goes there, and the bar names the next older`() = runTest {
        val shown = mutableListOf<Long>()
        val pinned = PinnedMessages(backgroundScope, { listOf(result(3), result(2), result(1)) }, emptyFlow(), { shown += it }, {})
        runCurrent()
        pinned.openList()
        pinned.goTo(2)
        assertFalse(pinned.listOpen)
        assertEquals(listOf(2L), shown)
        assertEquals(2, pinned.shown)
    }

    @Test
    fun `fewer pinned after a change keep the bar on one of them`() = runTest {
        var list = listOf(result(3), result(2), result(1))
        val changes = MutableSharedFlow<Unit>()
        val pinned = PinnedMessages(backgroundScope, { list }, changes, {}, {})
        runCurrent()
        repeat(2) { pinned.showNext() }
        list = listOf(result(3))
        changes.emit(Unit)
        runCurrent()
        assertEquals(0, pinned.shown)
    }

    @Test
    fun `a failed load is reported and keeps what was there`() = runTest {
        var fail = false
        val changes = MutableSharedFlow<Unit>()
        val errors = mutableListOf<Exception>()
        val pinned = PinnedMessages(backgroundScope, { if (fail) error("offline") else listOf(result(1)) }, changes, {}, { errors += it })
        runCurrent()
        fail = true
        changes.emit(Unit)
        runCurrent()
        assertEquals(1, errors.size)
        assertEquals(listOf(1L), pinned.messages.map { it.messageId })
    }

    // Selection

    private fun allowed(forSelf: Boolean, forEveryone: Boolean) = TdApi.MessageProperties().apply {
        canBeDeletedOnlyForSelf = forSelf
        canBeDeletedForAllUsers = forEveryone
    }

    @Test
    fun `selection toggles, but not service notes`() {
        val selection = ChatSelection({ allowed(true, true) }, { emptyList() })
        selection.start(item(1))
        selection.toggle(item(2))
        selection.toggle(item(1))
        selection.toggle(item(3, service = true))
        assertEquals(setOf(2L), selection.selected)
    }

    @Test
    fun `an album is selected and unselected together`() {
        val selection = ChatSelection({ allowed(true, true) }, { emptyList() })
        val album = listOf(item(1), item(2), item(3))
        selection.start(listOf(5L))
        selection.toggle(album)
        assertEquals(setOf(1L, 2L, 3L, 5L), selection.selected)
        selection.toggle(album)
        assertEquals(setOf(5L), selection.selected)
    }

    @Test
    fun `removing selected messages trims the count and exits when the last one goes`() {
        val photo = item(1, "").copy(media = MessageMedia.Photo(10, 40, 40, null))
        val caption = item(2, "caption")
        val placeholder = item(3, "Photo").copy(isMediaPlaceholder = true)
        val selection = ChatSelection({ allowed(true, true) }, { listOf(photo, caption, placeholder) })
        selection.start(listOf(1, 2, 3))
        assertTrue(selection.canCopy())
        assertEquals("caption", selection.text())
        selection.reconcile(listOf(photo, placeholder))
        assertEquals(setOf(1L, 3L), selection.selected)
        assertFalse(selection.canCopy())
        selection.reconcile(emptyList())
        assertFalse(selection.isActive)
    }

    @Test
    fun `copied text is in chat order, with senders`() {
        val messages = listOf(item(3, "third", "Lea"), item(2, "second"), item(1, "first", "Anna"))
        val selection = ChatSelection({ allowed(true, true) }, { messages })
        selection.start(messages[0])
        selection.toggle(messages[2])
        assertEquals("Anna: first\n\nLea: third", selection.text())
    }

    @Test
    fun `deleting a selection keeps only what may be deleted`() = runTest {
        val rules = mapOf(1L to allowed(true, true), 2L to allowed(false, false), 3L to allowed(true, false))
        val selection = ChatSelection({ rules.getValue(it) }, { emptyList() })
        listOf(1L, 2L, 3L).forEach { selection.toggle(item(it)) }
        val request = selection.deleteRequest()!!
        assertEquals(listOf(1L, 3L), request.messageIds)
        assertTrue(request.canDeleteForSelf)
        assertFalse(request.canDeleteForEveryone) // Not allowed for message 3.
    }

    @Test
    fun `nothing deletable means no request`() = runTest {
        val selection = ChatSelection({ allowed(false, false) }, { emptyList() })
        selection.start(item(1))
        assertNull(selection.deleteRequest())
    }

    // Stickers

    @Test
    fun `the sticker panel opens on its first tab and closes again`() = runTest {
        val recent = StickerTab(null, "Recent")
        val panel = StickerPanel(backgroundScope, { listOf(recent, StickerTab(5, "Frogs")) }, { emptyList() }, {})
        panel.toggle()
        runCurrent()
        assertTrue(panel.isOpen)
        assertEquals(recent, panel.selected)
        assertEquals(emptyList<Sticker>(), panel.stickers)
        panel.toggle()
        assertFalse(panel.isOpen)
    }

    @Test
    fun `closing while tabs load cancels the request and keeps the panel closed`() = runTest {
        val panel = StickerPanel(
            backgroundScope,
            loadTabs = { delay(500); listOf(StickerTab(null, "Recent")) },
            loadStickers = { error("should not load") },
            onError = { throw it },
        )
        panel.toggle()
        assertTrue(panel.isOpen)
        runCurrent()
        panel.close()
        advanceTimeBy(600)
        assertFalse(panel.isOpen)
        assertTrue(panel.tabs.isEmpty())
    }

    // Sending

    @Test
    fun `shared files keep chat drafts private and retry only outstanding items`() = runTest {
        val composer = DraftComposer(backgroundScope, "private draft", {}, { error("Unexpected draft update") }, { _, _, _ -> }, {})
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope,
            estimate = { SizeEstimate(0, 0, 0) },
            prepareMedia = { _, _, _, _ -> null },
            prepareFile = { _, _ -> TdApi.InputMessageDocument() },
            send = { _, _, accepted -> accepted(0); error("Offline") },
            onError = {},
        )
        queue.previewShare(listOf("a", "b", "c"), "shared", visual = false)
        val caption = queue.caption("edited", composer)
        assertEquals("edited", caption.text.text)
        assertNull(caption.replyTo)
        queue.sendFiles(caption)
        runCurrent()
        assertEquals(listOf("b", "c"), queue.files)
        assertEquals("", queue.initialCaption(composer.text))
        assertEquals("private draft", composer.text)
    }

    @Test
    fun `an album gets the caption on its first item only`() = runTest {
        val captions = mutableListOf<String>()
        val prepared = mutableListOf<Pair<String, Int>>()
        var sent = 0
        val queue = OutgoingQueue<String>(
            backgroundScope,
            backgroundScope,
            estimate = { SizeEstimate(10, 3, 5) },
            prepareMedia = { item, caption, _, edits ->
                prepared += item to edits.turns
                captions += caption.text
                TdApi.InputMessageText()
            },
            prepareFile = { _, _ -> TdApi.InputMessageText() },
            send = { items, reply, _ ->
                assertEquals(7L, reply)
                sent += items.size
            },
            onError = {},
        )
        queue.previewShare(listOf("a"), "shared", visual = false)
        assertEquals("shared", queue.initialCaption("draft"))
        queue.cancelFiles()
        assertEquals("draft", queue.initialCaption("draft"))
        queue.pickMedia(listOf("a", "b"))
        val draft = checkNotNull(queue.draft)
        draft.start(PhotoTool.Crop)
        draft.session!!.change(draft.current.rotate())
        draft.finish(true, draft.items)
        queue.pickMedia(listOf("c", "a"))
        draft.move(-1)
        draft.move(-1)
        runCurrent()
        assertEquals(SizeEstimate(10, 3, 5), queue.sizes)
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("the view", emptyArray()), 7L), SendQuality.HD)
        assertTrue(queue.preparing)
        runCurrent()
        assertEquals(listOf("the view", "", ""), captions)
        assertEquals(listOf("c" to 0, "a" to 1, "b" to 0), prepared)
        assertEquals(3, sent)
        assertFalse(queue.preparing)
        assertTrue(queue.media.isEmpty())
    }

    @Test
    fun `a failed compression is reported and stops preparing`() = runTest {
        val errors = mutableListOf<Exception>()
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope, { SizeEstimate(0, 0, 0) }, { _, _, _, _ -> error("decoder failed") }, { _, _ -> TdApi.InputMessageText() }, { _, _, _ -> }, { errors += it },
        )
        queue.pickMedia(listOf("a"))
        var restored = false
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("view", emptyArray())) { restored = true }, SendQuality.HD)
        runCurrent()
        assertTrue(restored)
        assertEquals(1, errors.size)
        assertFalse(queue.preparing)
    }

    @Test
    fun `a retry keeps only unsent items and never repeats an accepted caption`() = runTest {
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope, { SizeEstimate(0, 0, 0) },
            { _, _, _, _ -> TdApi.InputMessageText() }, { _, _ -> TdApi.InputMessageText() },
            { _, _, accepted ->
                accepted(2)
                accepted(0)
                error("last batch refused")
            }, {},
        )
        queue.pickMedia(listOf("gif", "a", "gif2", "b"))
        val draft = checkNotNull(queue.draft)
        draft.show("a")
        draft.start(PhotoTool.Crop)
        draft.session!!.change(draft.current.rotate())
        draft.finish(true, draft.items)
        var restoredText: Boolean? = null
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("first", emptyArray())) { restoredText = it }, SendQuality.HD)
        runCurrent()
        assertEquals(listOf("a", "b"), queue.media)
        assertEquals("", queue.draft!!.caption)
        assertEquals(false, restoredText)
        assertEquals(MediaFailure(null, false), queue.draft!!.failure)
        assertEquals(1, queue.draft!!.current.turns)
    }

    @Test
    fun `a failed send brings the selection back with its order, edits and caption`() = runTest {
        var refuse = true
        var sent = 0
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope, { SizeEstimate(0, 0, 0) },
            { item, _, _, _ -> if (refuse && item == "b") error("unreadable") else TdApi.InputMessageText() },
            { _, _ -> TdApi.InputMessageText() }, { items, _, _ -> sent += items.size }, {},
        )
        queue.pickMedia(listOf("a", "b"))
        val draft = checkNotNull(queue.draft)
        draft.start(PhotoTool.Crop)
        draft.session!!.change(draft.current.rotate())
        draft.finish(true, draft.items)
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("the view", emptyArray())), SendQuality.HD)
        assertEquals(draft, queue.draft)
        assertEquals(listOf("a", "b"), queue.media)
        assertEquals(1, draft.preparingItem)
        runCurrent()
        assertEquals(0, sent)
        assertEquals("b", draft.active)
        assertEquals(MediaFailure(2, false), draft.failure)
        assertNull(draft.preparingItem)
        assertEquals(listOf("a", "b"), queue.media)
        assertTrue(queue.draft!!.hasEdits)
        assertEquals("the view", queue.draft!!.caption)

        // Another selection started meanwhile isn't replaced by the failed one.
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("the view", emptyArray())), SendQuality.HD)
        queue.pickMedia(listOf("c"))
        runCurrent()
        assertEquals(listOf("c"), queue.media)

        refuse = false
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("", emptyArray())), SendQuality.HD)
        runCurrent()
        assertEquals(1, sent)
        assertTrue(queue.media.isEmpty())
    }

    @Test
    fun `a second batch sent while the first is preparing waits its turn`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val prepared = mutableListOf<String>()
        var sent = 0
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope, { SizeEstimate(0, 0, 0) },
            { item, _, _, _ ->
                if (item == "a") gate.await()
                prepared += item
                TdApi.InputMessageText()
            },
            { _, _ -> TdApi.InputMessageText() }, { items, _, _ -> sent += items.size }, { throw it },
        )
        queue.pickMedia(listOf("a"))
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("one", emptyArray())), SendQuality.HD)
        // "Continue in chat", then another pick while the first is still being prepared.
        queue.cancelMedia()
        queue.pickMedia(listOf("b"))
        queue.sendMedia(AttachmentCaption(TdApi.FormattedText("two", emptyArray())), SendQuality.HD)
        runCurrent()
        assertTrue(queue.preparing)
        assertEquals(emptyList<String>(), prepared)
        assertEquals(1, queue.draft!!.preparingItem)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "b"), prepared)
        assertEquals(2, sent)
        assertFalse(queue.preparing)
        assertNull(queue.draft)
    }

    @Test
    fun `a share that fails after its progress was closed is retried without the chat's draft`() = runTest {
        val composer = DraftComposer(backgroundScope, "private draft", {}, { error("Unexpected draft update") }, { _, _, _ -> }, {})
        var refuse = true
        val captions = mutableListOf<String>()
        val queue = OutgoingQueue<String>(
            backgroundScope, backgroundScope, { SizeEstimate(0, 0, 0) },
            { _, caption, _, _ ->
                captions += caption.text
                TdApi.InputMessageText()
            },
            { _, _ -> TdApi.InputMessageText() }, { _, _, _ -> if (refuse) error("Offline") }, {},
            explain = { "No connection." },
        )
        queue.previewShare(listOf("a"), "shared", visual = true)
        queue.sendMedia(queue.caption("shared", composer), SendQuality.HD)
        queue.cancelMedia()
        runCurrent()
        // Back in the preview, as a share: its own caption, and the reason it failed.
        assertEquals(MediaFailure(null, false, "No connection."), queue.draft!!.failure)
        assertEquals("shared", queue.initialCaption(composer.text))
        refuse = false
        val retry = queue.caption("shared", composer)
        assertTrue(retry.shared)
        queue.sendMedia(retry, SendQuality.HD)
        runCurrent()
        assertEquals(listOf("shared", "shared"), captions)
        assertEquals("private draft", composer.text)
        assertNull(queue.draft)
    }

    @Test
    fun `search counts all matches when Telegram says how many there are`() = runTest {
        val search = ChatSearch(backgroundScope, { _, _, from ->
            // Telegram names a next page after any page that isn't empty, the last one included.
            if (from == 0L) SearchPage(listOf(result(9), result(8)), nextFrom = 8, total = 2) else SearchPage(emptyList(), total = 2)
        }, {}, { throw it })
        search.type("lake")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        assertEquals(2, search.count)
        assertFalse(search.hasMore)

        val long = ChatSearch(backgroundScope, { _, _, from ->
            if (from == 0L) SearchPage(listOf(result(9), result(8)), nextFrom = 8, total = 5) else SearchPage(listOf(result(7)), total = 5)
        }, {}, { throw it })
        long.type("lake")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        assertEquals(5, long.count)
        assertTrue(long.hasMore)

        // Without a total the count is only known once the last page is in.
        val uncounted = ChatSearch(backgroundScope, { _, _, _ -> SearchPage(listOf(result(9)), nextFrom = 4) }, {}, { throw it })
        uncounted.type("lake")
        advanceTimeBy(ChatSearch.DELAY_MS + 1)
        assertNull(uncounted.count)
    }
}
