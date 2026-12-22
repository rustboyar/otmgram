package dev.otmgram.core

import dev.otmgram.R
import dev.otmgram.core.td.TdException
import dev.otmgram.testing.TestStrings
import kotlinx.coroutines.CancellationException
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.FileNotFoundException
import java.net.SocketTimeoutException

class UserMessageTest {
    private fun telegram(code: Int, reason: String) = TdException(TdApi.Error(code, reason))

    @Test
    fun `server codes map to recovery instructions`() {
        for ((exception, resource) in listOf(
            telegram(400, "PHONE_CODE_EXPIRED") to R.string.error_code_expired,
            telegram(400, "PASSWORD_HASH_INVALID") to R.string.error_password,
            telegram(400, "MESSAGE_EDIT_TIME_EXPIRED") to R.string.error_edit_expired,
            telegram(400, "CHAT_WRITE_FORBIDDEN") to R.string.error_chat_read_only,
            telegram(400, "FLOOD_WAIT_42") to R.string.error_rate_limit,
            telegram(429, "Too Many Requests: retry after 10") to R.string.error_rate_limit,
            telegram(503, "internal server detail") to R.string.error_service_unavailable,
            SocketTimeoutException("host:123") to R.string.error_connection,
            FileNotFoundException("/private/chat/file") to R.string.error_file_missing,
            SecurityException("content://private") to R.string.error_permission,
        )) {
            assertEquals(TestStrings.get(resource), exception.userMessage(TestStrings))
        }
    }

    @Test
    fun `unknown errors use the feature fallback or the general message`() {
        for (error in listOf(telegram(400, "UNKNOWN_SERVER_CODE"), IllegalStateException("private file path"), Exception())) {
            assertEquals(TestStrings.get(R.string.something_went_wrong), error.userMessage(TestStrings))
            assertEquals(TestStrings.get(R.string.video_note_send_failed), error.userMessage(TestStrings, R.string.video_note_send_failed))
        }
    }

    @Test(expected = CancellationException::class)
    fun `cancellation propagates`() {
        CancellationException("screen closed").userMessage(TestStrings)
    }
}
