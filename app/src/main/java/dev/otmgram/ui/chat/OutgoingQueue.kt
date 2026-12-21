package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.otmgram.core.media.PhotoEdits
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * Picked photos, videos and files waiting in the send preview, and sending them: several
 * go as one album, captioned on the first. [T] is what the picker returns (a Uri).
 *
 * Preparing and sending run in [sendScope], which should outlive the screen: leaving the
 * chat while media is being compressed must still send it.
 */
class OutgoingQueue<T : Any>(
    private val scope: CoroutineScope,
    private val sendScope: CoroutineScope,
    private val estimate: suspend (List<T>) -> SizeEstimate,
    private val prepareMedia: suspend (item: T, caption: TdApi.FormattedText, quality: SendQuality, edits: PhotoEdits) -> TdApi.InputMessageContent?,
    private val prepareFile: suspend (item: T, caption: TdApi.FormattedText) -> TdApi.InputMessageContent,
    private val send: suspend (List<TdApi.InputMessageContent>, replyTo: Long?, accepted: (Int) -> Unit) -> Unit,
    private val onError: (Exception) -> Unit,
) {
    /** Photos and videos waiting for a caption. */
    internal var draft by mutableStateOf<MediaDraft<T>?>(null)
        private set
    val media get() = draft?.items.orEmpty()
    private var estimating: Job? = null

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
        if (visual) {
            // Shares may contain more than one Telegram album.
            draft = MediaDraft(items, ::estimateSelection)
            estimateSelection(media)
        } else pickFiles(items)
    }

    fun initialCaption(draft: String): String = listOf(draft, sharedText).filter(String::isNotBlank).joinToString("\n")

    fun openGallery() {
        draft = MediaDraft(onItemsChanged = ::estimateSelection)
    }

    fun pickMedia(items: List<T>) {
        if (items.isEmpty()) return
        val current = draft ?: MediaDraft<T>(onItemsChanged = ::estimateSelection).also { draft = it }
        current.add(items)
        current.page = MediaPage.Preview
    }

    private fun estimateSelection(items: List<T>) {
        estimating?.cancel()
        sizes = null
        if (items.isNotEmpty()) estimating = scope.launch {
            guarded {
                val result = estimate(items)
                if (media.toSet() == items.toSet()) sizes = result
            }
        }
    }

    fun pickFiles(items: List<T>) {
        files = items
    }

    fun sendMedia(caption: AttachmentCaption, quality: SendQuality, asFiles: Boolean = false) {
        val selection = draft ?: return
        val items = selection.items
        if (items.isEmpty()) return
        val edits = selection.edits
        cancelMedia()
        preparingItem = 1
        itemCount = items.size
        preparing = true
        sendScope.launch {
            try {
                sendItems(items, caption, selection) { item, text ->
                    if (asFiles) prepareFile(item, text) else checkNotNull(prepareMedia(item, text, quality, edits[item] ?: PhotoEdits.None))
                }
            } finally {
                preparing = false
            }
        }
    }

    fun sendFiles(caption: AttachmentCaption) {
        val items = files
        sharedText = ""
        files = emptyList()
        sendScope.launch { sendItems(items, caption, prepare = prepareFile) }
    }

    private suspend fun sendItems(
        items: List<T>,
        caption: AttachmentCaption,
        selection: MediaDraft<T>? = null,
        prepare: suspend (T, TdApi.FormattedText) -> TdApi.InputMessageContent,
    ) {
        val accepted = mutableSetOf<Int>()
        guarded(onFailure = {
            caption.restore(includeCaption = 0 !in accepted)
            if (selection != null && draft == null && files.isEmpty()) {
                draft = selection
                selection.retryUnsent(accepted, caption.text.text)
            }
        }) {
            val contents = items.mapIndexed { index, item ->
                preparingItem = index + 1
                prepare(item, if (index == 0) caption.text else TdApi.FormattedText("", emptyArray()))
            }
            if (contents.isEmpty()) caption.restore() else send(contents, caption.replyTo) { accepted += it }
        }
    }

    fun cancelMedia() {
        sharedText = ""
        draft = null
        estimateSelection(emptyList())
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
