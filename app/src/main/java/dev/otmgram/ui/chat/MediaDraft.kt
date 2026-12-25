package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.otmgram.core.media.PhotoEdits
import dev.otmgram.data.SendQuality

internal const val MAX_PICKED_MEDIA = 10

internal enum class MediaPage { Gallery, Preview, Album }
internal enum class PhotoTool { Crop, Draw, Text, Film }

/** A failure during preparation identifies the affected item. A send failure applies to the batch. */
internal data class MediaFailure(val item: Int?, val asFiles: Boolean, val reason: String? = null)

/** Tool changes stay separate until Apply. The history holds edits, never bitmaps. */
internal class EditSession(val tool: PhotoTool, val original: PhotoEdits) {
    var value by mutableStateOf(original)
        private set
    var applyAll by mutableStateOf(false)
    var ratio by mutableStateOf<Float?>(null)
    var brush by mutableFloatStateOf(.012f)
    var erasing by mutableStateOf(false)
    var color by mutableStateOf(-1)
    var typing by mutableStateOf(tool == PhotoTool.Text && original.label == null)
    private var continuousStart: PhotoEdits? = null
    private var undo by mutableStateOf(emptyList<PhotoEdits>())
    private var redo by mutableStateOf(emptyList<PhotoEdits>())
    val canUndo get() = undo.isNotEmpty() || continuousStart?.let { it != value } == true
    val canRedo get() = redo.isNotEmpty() && continuousStart == null

    /** A stroke, text entry or slider drag updates the preview live and contributes one undo step. */
    fun changeContinuously(next: PhotoEdits) {
        if (value == next) return
        if (continuousStart == null) continuousStart = value
        value = next
    }

    fun finishChange() {
        val start = continuousStart ?: return
        continuousStart = null
        if (start == value) return
        undo = (undo + start).takeLast(80)
        redo = emptyList()
    }

    /** Android can take a gesture for Back after sending its first moves to the canvas. */
    fun cancelChange() {
        value = continuousStart ?: return
        continuousStart = null
    }

    fun change(next: PhotoEdits) {
        finishChange()
        changeContinuously(next)
        finishChange()
    }

    fun undo() {
        finishChange()
        if (!canUndo) return
        redo = redo + value
        value = undo.last()
        undo = undo.dropLast(1)
        ratio = null
    }

    fun redo() {
        finishChange()
        if (!canRedo) return
        undo = undo + value
        value = redo.last()
        redo = redo.dropLast(1)
        ratio = null
    }
}

/** One draft per attachment flow, retained by the chat view model through configuration changes. */
internal class MediaDraft<T : Any>(
    picked: List<T> = emptyList(),
    private val onItemsChanged: (List<T>) -> Unit = {},
) {
    private val start = picked.distinct()
    var items by mutableStateOf(start)
        private set
    var active by mutableStateOf(items.firstOrNull())
        private set

    /** Looking at an unselected tile leaves both the order and the active selection intact. */
    var peek by mutableStateOf<T?>(null)
        private set
    val previewItem get() = peek ?: active
    var preparingItem by mutableStateOf<Int?>(null)
    var failure by mutableStateOf<MediaFailure?>(null)
    var page by mutableStateOf(if (start.isEmpty()) MediaPage.Gallery else MediaPage.Preview)
    var caption by mutableStateOf<String?>(null)
    var quality by mutableStateOf<SendQuality?>(null)
    var unavailable by mutableStateOf(emptySet<T>())
        private set
    var edits by mutableStateOf(emptyMap<T, PhotoEdits>())
        private set
    var session by mutableStateOf<EditSession?>(null)
        private set
    var removed by mutableStateOf<Pair<Int, T>?>(null)
        private set
    var replace by mutableStateOf<T?>(null)
    var returnToGallery by mutableStateOf(false)
    var returnToAlbum by mutableStateOf(false)
    var limitReached by mutableStateOf(false)
    val index get() = items.indexOf(active)
    val current get() = edits[previewItem] ?: PhotoEdits.None
    val hasEdits get() = items.any { it in edits }

    private fun update(list: List<T>, selected: T? = active) {
        items = list
        unavailable = unavailable.intersect(list.toSet())
        edits = edits.filterKeys { it in list || it == removed?.second }
        active = selected?.takeIf { it in list } ?: list.firstOrNull()
        onItemsChanged(list)
    }

    /** Reopen a failed send without offering to resend accepted items or their caption. */
    fun retryUnsent(accepted: Set<Int>, originalCaption: String, failedItem: T?, asFiles: Boolean, reason: String? = null) {
        caption = if (0 in accepted) "" else caption ?: originalCaption
        if (accepted.isNotEmpty()) removed = null
        update(items.filterIndexed { index, _ -> index !in accepted }, failedItem ?: active)
        if (page == MediaPage.Gallery) returnToGallery = true
        page = MediaPage.Preview
        failure = MediaFailure(if (failedItem == null) null else index + 1, asFiles, reason)
    }

    fun markUnavailable(item: T, failed: Boolean) {
        if (item in items || item == peek) unavailable = if (failed) unavailable + item else unavailable - item
    }

    fun add(incoming: List<T>) {
        val added = incoming.distinct().filterNot(items::contains)
        val space = (MAX_PICKED_MEDIA - items.size).coerceAtLeast(0)
        limitReached = added.size > space
        if (space > 0 && added.isNotEmpty()) {
            removed = null
            update(items + added.take(space), added.first())
        }
    }

    fun replaceWith(item: T?) {
        val previous = replace ?: return
        replace = null
        if (item == null || item in items || previous !in items) return
        removed = null
        update(items.map { if (it == previous) item else it }, item)
    }

    fun toggle(item: T) {
        if (item in items) remove(item, reversible = false) else add(listOf(item))
    }

    /** Only the selection circle, an explicit action or a replacement commits a new item. */
    fun review(item: T? = null) {
        if (replace != null) {
            if (item == null || (item in items && item != replace)) return
            replaceWith(item)
        } else {
            val selected = item ?: items.firstOrNull() ?: return
            peek = selected.takeUnless { it in items }
            if (peek == null) show(selected)
            returnToGallery = true
            returnToAlbum = false
        }
        limitReached = peek != null && items.size >= MAX_PICKED_MEDIA
        page = MediaPage.Preview
    }

    fun selectPreview() {
        val item = peek ?: return
        add(listOf(item))
        if (item in items) peek = null
    }

    fun returnToGrid() {
        peek?.let { unavailable = unavailable - it }
        peek = null
        limitReached = false
        page = MediaPage.Gallery
    }

    fun show(item: T) {
        if (item in items) active = item
    }

    fun move(delta: Int) {
        val from = index
        if (from < 0 || from + delta !in items.indices) return
        items = items.toMutableList().apply { add(from + delta, removeAt(from)) }
    }

    fun remove(item: T, reversible: Boolean = true) {
        val at = items.indexOf(item)
        if (at < 0) return
        removed = if (reversible) at to item else null
        limitReached = false
        val rest = items - item
        update(rest, if (active == item) rest.getOrNull(at) ?: rest.lastOrNull() else active)
    }

    fun undoRemoval() {
        val (at, item) = removed ?: return
        removed = null
        update(items.toMutableList().apply { add(at.coerceAtMost(size), item) }, item)
    }

    fun start(tool: PhotoTool) {
        session = EditSession(tool, current)
    }

    fun hasToolChanges(photos: List<T>): Boolean {
        val editing = session ?: return false
        return editing.value != editing.original || (editing.applyAll && photos.any { edits[it]?.film != editing.value.film })
    }

    fun finish(apply: Boolean, photos: List<T>) {
        val editing = session ?: return
        session = null
        if (!apply) return
        val result = editing.value
        if (peek != null) {
            if (result == editing.original) return
            selectPreview()
            if (peek != null) return
        }
        val selected = active ?: return
        edits = edits.toMutableMap().apply {
            val affected = if (editing.tool == PhotoTool.Film && editing.applyAll) photos else listOf(selected)
            for (item in affected) {
                val next = if (item == selected) result else (get(item) ?: PhotoEdits.None).copy(film = result.film)
                if (next == PhotoEdits.None) remove(item) else put(item, next)
            }
        }
    }
}
