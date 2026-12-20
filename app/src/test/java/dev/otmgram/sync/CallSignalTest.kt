package dev.otmgram.sync

import dev.otmgram.core.td.TdException
import dev.otmgram.testing.FakeTelegram
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSignalTest {
    @Test
    fun retriesTemporaryFailuresOnceForTheSameCall() = runTest {
        val td = FakeTelegram()
        val bytes = byteArrayOf(1, 2)
        td.on<TdApi.SendCallSignalingData> {
            if (td.requests.size == 1) TdApi.Error(503, "Temporary") else TdApi.Ok()
        }
        td.sendCallSignal(123, bytes) { true }
        assertEquals(2, td.requests.size)
        assertTrue(td.sent<TdApi.SendCallSignalingData>().all { it.callId == 123 && it.data.contentEquals(bytes) })
    }

    @Test
    fun noRetryAfterHangupOrForPermanentFailures() = runTest {
        val td = FakeTelegram()
        td.on<TdApi.SendCallSignalingData> { TdApi.Error(408, "Timeout") }
        td.sendCallSignal(123, byteArrayOf(0)) { false }
        assertEquals(1, td.requests.size)
        td.on<TdApi.SendCallSignalingData> { TdApi.Error(400, "Inactive") }
        val error = runCatching { td.sendCallSignal(456, byteArrayOf(1)) { true } }.exceptionOrNull()
        assertTrue(error is TdException)
        assertEquals(2, td.requests.size)
    }
}
