@file:OptIn(UnstableApi::class)

package dev.otmgram.ui.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.data.FileTransfers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.IOException
import java.io.InterruptedIOException

/** Media3 calls these methods on its loader thread. Seeking opens a new byte range. */
internal class TelegramVideoSource(td: TelegramClient, fileId: Int, transfers: FileTransfers) : BaseDataSource(true) {
    private val reader = TelegramVideoReader(td, fileId, transfers)
    private var opened: Uri? = null

    override fun getUri(): Uri? = opened

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val count = reader.open(dataSpec.position, dataSpec.length)
        opened = dataSpec.uri
        transferStarted(dataSpec)
        return count
    }

    override fun read(buffer: ByteArray, start: Int, length: Int): Int {
        val count = reader.read(buffer, start, length)
        if (count > 0) bytesTransferred(count)
        return count
    }

    override fun close() {
        reader.close()
        if (opened != null) {
            opened = null
            transferEnded()
        }
    }
}

/** Holds one bounded window per player. Each seek drops unread bytes from the previous window. */
internal class TelegramVideoReader(private val td: TelegramClient, private val fileId: Int, private val transfers: FileTransfers) {
    private var position = 0L
    private var end = 0L
    private var chunk = ByteArray(0)
    private var offset = 0

    fun open(start: Long, length: Long): Long {
        close()
        val file = request(TdApi.GetFile(fileId))
        if (file.size <= 0 || start !in 0L..file.size) throw IOException("Video length unavailable")
        position = start
        end = if (length == C.LENGTH_UNSET.toLong()) file.size else start + minOf(file.size - start, length)
        return end - position
    }

    fun read(buffer: ByteArray, start: Int, length: Int): Int {
        if (length == 0) return 0
        if (position == end) return C.RESULT_END_OF_INPUT
        if (offset == chunk.size) {
            val size = minOf(end - position, 512L * 1024)
            await { transfers.ensureRange(fileId, position, size) }
            chunk = request(TdApi.ReadFilePart(fileId, position, size)).data
            if (chunk.isEmpty() || chunk.size > size) throw IOException("Incomplete video range")
            offset = 0
        }
        val count = minOf(length, chunk.size - offset)
        chunk.copyInto(buffer, start, offset, offset + count)
        offset += count
        position += count
        return count
    }

    private fun <T : TdApi.Object> request(call: TdApi.Function<T>): T = await { td.send(call) }

    private fun <T> await(block: suspend () -> T): T = try {
        runBlocking { withTimeoutOrNull(30_000) { block() } } ?: throw IOException("Video request timed out")
    } catch (e: TdException) {
        throw IOException("Video request failed (${e.error.code})")
    } catch (_: InterruptedException) {
        throw InterruptedIOException()
    }

    fun close() {
        chunk = ByteArray(0)
        offset = 0
        position = 0L
        end = 0L
    }
}
