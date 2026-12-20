package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.otmgram.core.media.FilmLook
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Picked photos, videos and files waiting in the send preview, and sending them: several
 * go as one album, captioned on the first. [T] is what the picker returns (a Uri).
 *
 * Preparing and sending run in [sendScope], which should outlive the screen: leaving the
 * chat while media is being compressed must still send it.
 */
class OutgoingQueue<T>(
    private val scope: CoroutineScope,
    private val sendScope: CoroutineScope,
    private val estimate: suspend (List<T>) -> SizeEstimate,
    private val prepareMedia: suspend (item: T, caption: TdApi.FormattedText, quality: SendQuality, film: FilmLook.Stock?) -> TdApi.InputMessageContent?,
    private val prepareFile: suspend (item: T, caption: TdApi.FormattedText) -> TdApi.InputMessageContent,
    private val send: suspend (List<TdApi.InputMessageContent>, replyTo: Long?) -> Unit,
    private val onError: (Exception) -> Unit,
) {
    /** Photos and videos waiting for a caption. */
    var media by mutableStateOf<List<T>>(emptyList())
        private set

    /** Size of [media] as it is and in each quality, once estimated. */
    var sizes by mutableStateOf<SizeEstimate?>(null)
        private set

    /** Files waiting for a caption; sent as they are. */
    var files by mutableStateOf<List<T>>(emptyList())
        private set

    /** True while picked media is being compressed for sending. */
    var preparing by mutableStateOf(false)
        private set

    var preparingItem by mutableIntStateOf(0)
        private set
    var itemCount by mutableIntStateOf(0)
        private set

    /** The share's caption belongs to its preview. Cancelling leaves the chat draft untouched. */
    private var sharedText by mutableStateOf("")

    fun previewShare(items: List<T>, text: String, visual: Boolean) {
        sharedText = text
        if (visual) pickMedia(items) else pickFiles(items)
    }

    fun initialCaption(draft: String): String = listOf(draft, sharedText).filter(String::isNotBlank).joinToString("\n")

    fun pickMedia(items: List<T>) {
        media = items
        sizes = null
        if (items.isNotEmpty()) scope.launch {
            guarded {
                val result = estimate(items)
                if (media == items) sizes = result
            }
        }
    }

    fun pickFiles(items: List<T>) {
        files = items
    }

    fun sendMedia(caption: AttachmentCaption, quality: SendQuality, film: FilmLook.Stock? = null) {
        val items = media
        sharedText = ""
        media = emptyList()
        preparingItem = 1
        itemCount = items.size
        preparing = true
        sendScope.launch {
            try {
                sendItems(items, caption) { item, text -> prepareMedia(item, text, quality, film) }
            } finally {
                preparing = false
            }
        }
    }

    fun sendFiles(caption: AttachmentCaption) {
        val items = files
        sharedText = ""
        files = emptyList()
        sendScope.launch { sendItems(items, caption, prepareFile) }
    }

    private suspend fun sendItems(items: List<T>, caption: AttachmentCaption, prepare: suspend (T, TdApi.FormattedText) -> TdApi.InputMessageContent?) {
        guarded(onFailure = caption.restore) {
            val contents = mutableListOf<TdApi.InputMessageContent>()
            for ((index, item) in items.withIndex()) {
                preparingItem = index + 1
                val text = if (contents.isEmpty()) caption.text else TdApi.FormattedText("", emptyArray())
                prepare(item, text)?.let(contents::add)
            }
            if (contents.isEmpty()) caption.restore() else send(contents, caption.replyTo)
        }
    }

    fun cancelMedia() {
        sharedText = ""
        media = emptyList()
    }

    fun cancelFiles() {
        sharedText = ""
        files = emptyList()
    }

    private suspend fun guarded(onFailure: () -> Unit = {}, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure()
            onError(e)
        }
    }
}
