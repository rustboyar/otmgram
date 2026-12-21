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

/** Tool changes stay separate until Done. Each gesture contributes one entry, never a bitmap. */
internal class EditSession(val tool: PhotoTool, val original: PhotoEdits) {
    var value by mutableStateOf(original)
        private set
    var applyAll by mutableStateOf(false)
    var ratio by mutableStateOf<Float?>(null)
    var brush by mutableFloatStateOf(.012f)
    var erasing by mutableStateOf(false)
    var color by mutableStateOf(-1)
    var typing by mutableStateOf(tool == PhotoTool.Text && original.label == null)
    private var undo by mutableStateOf(emptyList<PhotoEdits>())
    private var redo by mutableStateOf(emptyList<PhotoEdits>())
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun change(next: PhotoEdits, checkpoint: Boolean = true) {
        if (next == value) return
        if (checkpoint) undo = (undo + value).takeLast(80)
        value = next
        redo = emptyList()
    }

    fun undo() {
        if (!canUndo) return
        redo = redo + value
        value = undo.last()
        undo = undo.dropLast(1)
        ratio = null
    }

    fun redo() {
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
    val current get() = edits[active] ?: PhotoEdits.None
    val hasEdits get() = items.any { it in edits }

    private fun update(list: List<T>, selected: T? = active) {
        items = list
        unavailable = unavailable.intersect(list.toSet())
        edits = edits.filterKeys { it in list || it == removed?.second }
        active = selected?.takeIf { it in list } ?: list.firstOrNull()
        onItemsChanged(list)
    }

    /** Reopen a failed send without offering to resend accepted items or their caption. */
    fun retryUnsent(accepted: Set<Int>, originalCaption: String) {
        caption = if (0 in accepted) "" else caption ?: originalCaption
        if (accepted.isNotEmpty()) removed = null
        update(items.filterIndexed { index, _ -> index !in accepted })
    }

    fun markUnavailable(item: T, failed: Boolean) {
        if (item in items) unavailable = if (failed) unavailable + item else unavailable - item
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

    /** Tapping a tile opens that photo, while its selection circle stays in the gallery. */
    fun review(item: T? = null) {
        if (replace != null) {
            if (item == null || (item in items && item != replace)) return
            replaceWith(item)
        } else {
            if (item != null && item !in items) add(listOf(item))
            val selected = item ?: items.firstOrNull() ?: return
            if (selected !in items) return
            show(selected)
            returnToGallery = true
            returnToAlbum = false
        }
        limitReached = false
        page = MediaPage.Preview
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

    fun finish(apply: Boolean, photos: List<T>) {
        val editing = session ?: return
        session = null
        val selected = active ?: return
        if (!apply) return
        val result = editing.value
        edits = edits.toMutableMap().apply {
            val affected = if (editing.tool == PhotoTool.Film && editing.applyAll) photos else listOf(selected)
            for (item in affected) {
                val next = if (item == selected) result else (get(item) ?: PhotoEdits.None).copy(film = result.film)
                if (next == PhotoEdits.None) remove(item) else put(item, next)
            }
        }
    }
}
