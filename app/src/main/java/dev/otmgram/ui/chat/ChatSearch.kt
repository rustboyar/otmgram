package dev.otmgram.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

/** [total] is how many messages match in all, or -1 when the source can't say. */
data class SearchPage(val matches: List<SearchResult>, val nextFrom: Long = 0, val total: Int = -1)

/** Matches are always numbered from the newest so loading another page keeps positions stable. */
class ChatSearch(
    private val scope: CoroutineScope,
    private val search: suspend (query: String, filter: SearchFilter, from: Long) -> SearchPage,
    private val show: (messageId: Long) -> Unit,
    private val onError: (Exception) -> Unit,
) {
    var query by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf<List<SearchResult>?>(null)
        private set
    var index by mutableIntStateOf(0)
        private set
    var filter by mutableStateOf(SearchFilter())
        private set
    var day by mutableStateOf<LocalDate?>(null)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    private var nextFrom by mutableLongStateOf(0L)
    private var total by mutableIntStateOf(-1)
    val hasMore: Boolean get() = nextFrom != 0L

    /** All matches when the source counted them; otherwise null while older pages may still follow. */
    val count: Int? get() = results?.size?.let { loaded -> if (total >= 0) maxOf(total, loaded) else loaded.takeUnless { hasMore } }
    val isOpen: Boolean get() = query != null

    private var request: Job? = null
    private var dateRequest: Job? = null

    fun open() = type("")

    fun type(text: String) {
        if (text == query) return
        query = text
        reload()
    }

    fun filterBy(value: SearchFilter) {
        if (value == filter) return
        filter = value
        reload()
    }

    fun close() {
        query = null
        filter = SearchFilter()
        reload()
    }

    fun reload() {
        request?.cancel()
        resetDay()
        index = 0
        nextFrom = 0
        total = -1
        loadingMore = false
        results = null
        if (!query.isNullOrBlank() || filter != SearchFilter()) loadPage()
    }

    private fun loadPage() {
        val existing = results
        val text = query.orEmpty().trim()
        val criteria = filter
        val start = nextFrom
        loadingMore = existing != null
        request = scope.launch {
            if (existing == null) delay(DELAY_MS)
            try {
                val known = existing.orEmpty().mapTo(mutableSetOf()) { it.messageId }
                val cursors = mutableSetOf<Long>()
                var cursor = start
                var additions = emptyList<SearchResult>()
                var counted: Int
                var verified = false
                while (true) {
                    cursors += cursor
                    val page = search(text, criteria, cursor)
                    ensureActive()
                    additions = additions + page.matches.filter { known.add(it.messageId) }
                    counted = page.total
                    cursor = page.nextFrom.takeUnless { it in cursors } ?: 0L
                    if (cursor == 0L) break
                    // A page of nothing new may still have matches behind it.
                    if (additions.isEmpty()) continue
                    // Telegram names a next page after any that isn't empty. When its count says these
                    // were the last, look once: the count is approximate, and the arrow must not offer
                    // a page that isn't there.
                    if (counted !in 0..known.size || verified) break
                    verified = true
                }
                nextFrom = cursor
                total = counted
                results = existing.orEmpty() + additions
                if (additions.isNotEmpty()) {
                    index = existing.orEmpty().size
                    if (day == null) show(additions.first().messageId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (existing == null) results = emptyList()
                onError(e)
            }
            loadingMore = false
        }
    }

    /**
     * A calendar jump leaves the query, filters and position ready to return to. [jump] says
     * which day it landed on when [date] itself has no messages, and that day is shown instead.
     */
    fun jumpToDay(date: LocalDate, jump: suspend () -> LocalDate?) {
        dateRequest?.cancel()
        val previous = day
        day = date
        dateRequest = scope.launch {
            try {
                jump()?.let { day = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                day = previous
                onError(e)
            }
        }
    }

    private fun resetDay() {
        dateRequest?.cancel()
        day = null
    }

    fun returnToMatch() {
        resetDay()
        results?.getOrNull(index)?.let { show(it.messageId) }
    }

    /** Older (+1) loads the next page at the boundary. Newer (-1) reuses the loaded pages. */
    fun step(direction: Int) {
        val found = results ?: return
        if (found.isEmpty() || loadingMore) return
        resetDay()
        if (direction > 0 && index == found.lastIndex && hasMore) {
            loadPage()
            return
        }
        val next = (index + direction).coerceIn(0, found.lastIndex)
        if (next == index) return
        index = next
        show(found[next].messageId)
    }

    companion object {
        const val DELAY_MS = 300L
    }
}
