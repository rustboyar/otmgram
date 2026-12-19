package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.otmgram.data.Sticker
import dev.otmgram.data.StickerTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The sticker picker: its tabs, the chosen one, and that tab's stickers. */
class StickerPanel(
    private val scope: CoroutineScope,
    private val loadTabs: suspend () -> List<StickerTab>,
    private val loadStickers: suspend (StickerTab) -> List<Sticker>,
    private val onError: (Exception) -> Unit,
) {
    // Open immediately, even while the first request is in flight. Keep the last contents
    // through the closing animation so they don't flash back to a loading spinner.
    var isOpen by mutableStateOf(false)
        private set

    var tabs by mutableStateOf<List<StickerTab>>(emptyList())
        private set

    var selected by mutableStateOf<StickerTab?>(null)
        private set

    /** Stickers of [selected], or null while loading. */
    var stickers by mutableStateOf<List<Sticker>?>(null)
        private set

    private var loading: Job? = null

    /** Opens the picker on its first tab, or closes it. */
    fun toggle() {
        if (isOpen) {
            close()
            return
        }
        isOpen = true
        tabs = emptyList()
        selected = null
        stickers = null
        loading = scope.launch {
            guarded {
                tabs = loadTabs()
                val first = tabs.firstOrNull()
                selected = first
                stickers = if (first == null) emptyList() else loadStickers(first)
            }
        }
    }

    fun select(tab: StickerTab) {
        if (!isOpen) return
        selected = tab
        stickers = null
        loading?.cancel()
        loading = scope.launch { guarded { stickers = loadStickers(tab) } }
    }

    fun close() {
        isOpen = false
        loading?.cancel()
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (tabs.isEmpty()) isOpen = false else stickers = emptyList()
            onError(e)
        }
    }
}
