package dev.otmgram.ui.media

import dev.otmgram.testing.FakeTelegram
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
    private val reader = TelegramVideoReader(td, 7)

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
}
