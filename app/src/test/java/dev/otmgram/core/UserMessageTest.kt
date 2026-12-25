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
            telegram(429, "Too Many Requests") to R.string.error_rate_limit,
            telegram(400, "CHAT_SEND_PHOTOS_FORBIDDEN") to R.string.error_chat_no_rights,
            telegram(400, "Not enough rights to send videos to the chat") to R.string.error_chat_no_rights,
            telegram(400, "File is too big") to R.string.error_file_size,
            telegram(503, "internal server detail") to R.string.error_service_unavailable,
            SocketTimeoutException("host:123") to R.string.error_connection,
            FileNotFoundException("/private/chat/file") to R.string.error_file_missing,
            SecurityException("content://private") to R.string.error_permission,
        )) {
            assertEquals(TestStrings.get(resource), exception.userMessage(TestStrings))
        }
    }

    @Test
    fun `a rate limit says how long to wait`() {
        assertEquals(TestStrings.plural(R.plurals.error_rate_limit_seconds, 42, 42), telegram(400, "FLOOD_WAIT_42").userMessage(TestStrings))
        assertEquals(TestStrings.plural(R.plurals.error_rate_limit_seconds, 10, 10), telegram(429, "Too Many Requests: retry after 10").userMessage(TestStrings))
        assertEquals(TestStrings.plural(R.plurals.error_rate_limit_minutes, 5, 5), telegram(420, "SLOWMODE_WAIT_290").userMessage(TestStrings))
    }

    @Test
    fun `only recognised failures have words of their own`() {
        assertEquals(null, telegram(400, "UNKNOWN_SERVER_CODE").knownMessage(TestStrings))
        assertEquals(TestStrings.get(R.string.error_connection), SocketTimeoutException("host:123").knownMessage(TestStrings))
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
