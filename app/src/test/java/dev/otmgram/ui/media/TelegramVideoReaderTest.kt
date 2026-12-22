package dev.otmgram.ui.media

import dev.otmgram.core.td.TelegramClient
import dev.otmgram.data.FileTransfers
import dev.otmgram.testing.FakeTelegram
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class TelegramVideoReaderTest {
    private val data = ByteArray(700000) { (it % 251).toByte() }
    private val td = FakeTelegram().apply {
        on<TdApi.GetFile> { TdApi.File().apply { size = data.size.toLong() } }
        on<TdApi.GetFileDownloadedPrefixSize> { TdApi.FileDownloadedPrefixSize(0L) }
        on<TdApi.DownloadFile> { TdApi.File() }
        on<TdApi.ReadFilePart> { TdApi.Data(data.copyOfRange(it.offset.toInt(), (it.offset + it.count).toInt())) }
    }
    private val reader = TelegramVideoReader(td, 7, FileTransfers(td))

    @Test
    fun `bounded download, partial read and seek to a cached tail`() {
        assertEquals(data.size.toLong(), reader.open(0L, -1L))
        val buffer = ByteArray(1024)
        assertEquals(1024, reader.read(buffer, 0, 1024))
        assertArrayEquals(data.copyOf(1024), buffer)
        assertEquals(1024, reader.read(buffer, 0, 1024))
        assertArrayEquals(data.copyOfRange(1024, 2048), buffer)
        assertEquals(512 * 1024L, td.sent<TdApi.DownloadFile>().single().limit)
        td.on<TdApi.GetFileDownloadedPrefixSize> { TdApi.FileDownloadedPrefixSize(8) }
        assertEquals(8L, reader.open(data.size - 8L, 500L))
        assertEquals(8, reader.read(buffer, 2, 1022))
        assertArrayEquals(data.takeLast(8).toByteArray(), buffer.copyOfRange(2, 10))
        assertEquals(-1, reader.read(buffer, 0, 4))
        assertEquals(0, reader.read(buffer, 0, 0))
        assertEquals(1, td.sent<TdApi.DownloadFile>().size)
        reader.close()
    }

    @Test
    fun `bad ranges and empty data trigger player fallback`() {
        assertThrows(IOException::class.java) { reader.open(data.size + 1L, -1L) }
        td.on<TdApi.ReadFilePart> { TdApi.Data(byteArrayOf()) }
        assertEquals(16L, reader.open(3L, 16L))
        assertThrows(IOException::class.java) { reader.read(ByteArray(16), 0, 16) }
    }

    @Test
    fun `save waits for a stream range instead of interrupting it`() = runTest {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val client = object : TelegramClient by td {
            override suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T {
                if (function is TdApi.DownloadFile && function.limit > 0) {
                    started.complete(Unit)
                    resume.await()
                }
                return td.send(function)
            }
        }
        td.on<TdApi.DownloadFile> { completeFile() }
        val transfers = FileTransfers(client)
        val range = async { transfers.ensureRange(7, 100, 100) }
        started.await()
        val save = async { transfers.complete(7) }
        val other = async { transfers.complete(8) }
        assertEquals("/local.mp4", other.await())
        assertFalse(save.isCompleted)
        resume.complete(Unit)
        range.await()
        assertEquals("/local.mp4", save.await())
        assertEquals(listOf(100L, 0L), td.sent<TdApi.DownloadFile>().filter { it.fileId == 7 }.map { it.limit })
    }

    @Test
    fun `already downloaded bytes play during a save without a second request`() = runTest {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val client = object : TelegramClient by td {
            override suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T {
                if (function is TdApi.DownloadFile) {
                    started.complete(Unit)
                    resume.await()
                }
                return td.send(function)
            }
        }
        td.on<TdApi.DownloadFile> { completeFile() }
        td.on<TdApi.GetFileDownloadedPrefixSize> { TdApi.FileDownloadedPrefixSize(512) }
        val transfers = FileTransfers(client)
        val save = async { transfers.complete(7) }
        started.await()
        transfers.ensureRange(7, 0, 512)
        resume.complete(Unit)
        save.await()
        assertEquals(1, td.sent<TdApi.DownloadFile>().size)
    }

    private fun completeFile() = TdApi.File().apply {
        local = TdApi.LocalFile().apply { path = "/local.mp4"; isDownloadingCompleted = true }
    }

    @Test
    fun `only fully available local files bypass streaming`() {
        val file = completeFile()
        assertEquals("/local.mp4", file.completePath())
        file.local.isDownloadingCompleted = false
        assertNull(file.completePath())
        file.local.isDownloadingCompleted = true
        file.local.path = ""
        assertNull(file.completePath())
    }
}
