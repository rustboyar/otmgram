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
import dev.otmgram.data.FileRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.IOException
import java.io.InterruptedIOException

/** Media3 calls these methods on its loader thread. Seeking opens a new byte range. */
internal class TelegramVideoSource(private val td: TelegramClient, private val fileId: Int) : BaseDataSource(true) {
    private var opened: Uri? = null
    private var position = 0L
    private var end = 0L
    private var chunk = ByteArray(0)
    private var offset = 0

    override fun getUri(): Uri? = opened

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val file = request(TdApi.GetFile(fileId))
        position = dataSpec.position
        if (file.size <= 0 || position > file.size) throw IOException("Video length unavailable")
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) file.size else minOf(file.size, position + dataSpec.length)
        opened = dataSpec.uri
        transferStarted(dataSpec)
        return end - position
    }

    override fun read(buffer: ByteArray, start: Int, length: Int): Int {
        if (length == 0) return 0
        if (position == end) return C.RESULT_END_OF_INPUT
        if (offset == chunk.size) {
            val size = minOf(end - position, 512L * 1024)
            val prefix = request(TdApi.GetFileDownloadedPrefixSize(fileId, position)).size
            if (prefix < size) request(TdApi.DownloadFile(fileId, FileRepository.PRIORITY_VIEWER, position, size, true))
            chunk = request(TdApi.ReadFilePart(fileId, position, size)).data
            if (chunk.isEmpty()) throw IOException("Incomplete video range")
            offset = 0
        }
        val count = minOf(length, chunk.size - offset)
        chunk.copyInto(buffer, start, offset, offset + count)
        offset += count
        position += count
        bytesTransferred(count)
        return count
    }

    private fun <T : TdApi.Object> request(call: TdApi.Function<T>): T = try {
        runBlocking { withTimeoutOrNull(30_000) { td.send(call) } } ?: throw IOException("Video request timed out")
    } catch (e: TdException) {
        throw IOException("Video request failed (${e.error.code})")
    } catch (_: InterruptedException) {
        throw InterruptedIOException()
    }

    override fun close() {
        chunk = ByteArray(0)
        offset = 0
        if (opened != null) {
            opened = null
            transferEnded()
        }
    }
}
