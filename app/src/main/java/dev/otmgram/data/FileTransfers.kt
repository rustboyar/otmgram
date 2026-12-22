package dev.otmgram.data

import dev.otmgram.core.td.TelegramClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.TdApi
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * TDLib replaces an outstanding download when a request changes the offset or limit.
 * Serialize those requests per file. A player can still read bytes as a full save advances.
 */
internal class FileTransfers(private val td: TelegramClient) {
    private class Transfer {
        val mutex = Mutex()
        var users = 0
    }

    private val active = ConcurrentHashMap<Int, Transfer>()

    private suspend fun <T> transfer(id: Int, block: suspend (Mutex) -> T): T {
        val entry = checkNotNull(active.compute(id) { _, old -> (old ?: Transfer()).apply { users++ } })
        try {
            return block(entry.mutex)
        } finally {
            active.computeIfPresent(id) { _, current -> current.takeIf { --it.users > 0 } }
        }
    }

    suspend fun complete(id: Int): String = transfer(id) { mutex ->
        mutex.withLock {
            val file = td.send(TdApi.DownloadFile(id, FileRepository.PRIORITY_VIEWER, 0, 0, true))
            file.local.path.takeIf { file.local.isDownloadingCompleted && it.isNotEmpty() } ?: throw IOException("Incomplete download")
        }
    }

    suspend fun ensureRange(id: Int, position: Long, size: Long) = transfer(id) { mutex ->
        while (!mutex.tryLock()) {
            if (td.send(TdApi.GetFileDownloadedPrefixSize(id, position)).size >= size) return@transfer
            delay(200)
        }
        try {
            if (td.send(TdApi.GetFileDownloadedPrefixSize(id, position)).size < size) {
                td.send(TdApi.DownloadFile(id, FileRepository.PRIORITY_VIEWER, position, size, true))
            }
        } finally {
            mutex.unlock()
        }
    }
}
