package dev.otmgram.core

import androidx.annotation.StringRes
import dev.otmgram.R
import dev.otmgram.core.td.TdException
import kotlinx.coroutines.CancellationException
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Map known failures to app copy. Server diagnostics and local paths never become UI text. */
fun Exception.userMessage(strings: Strings, @StringRes fallback: Int = R.string.something_went_wrong): String {
    val message = when (this) {
        is CancellationException -> throw this
        is UnknownHostException, is ConnectException, is SocketTimeoutException -> R.string.error_connection
        is FileNotFoundException -> R.string.error_file_missing
        is SecurityException -> R.string.error_permission
        is TdException -> when (error.message) {
            "PHONE_NUMBER_INVALID" -> R.string.error_phone_number
            "PHONE_NUMBER_BANNED" -> R.string.error_phone_banned
            "PHONE_CODE_INVALID", "PHONE_CODE_EMPTY" -> R.string.error_login_code
            "PHONE_CODE_EXPIRED" -> R.string.error_code_expired
            "PASSWORD_HASH_INVALID" -> R.string.error_password
            "MESSAGE_EDIT_TIME_EXPIRED" -> R.string.error_edit_expired
            "MESSAGE_NOT_MODIFIED" -> R.string.error_unchanged
            "MESSAGE_ID_INVALID", "MESSAGE_NOT_FOUND" -> R.string.notice_message_not_found
            "CHAT_WRITE_FORBIDDEN", "CHAT_SEND_PLAIN_FORBIDDEN", "USER_BANNED_IN_CHANNEL" -> R.string.error_chat_read_only
            "MESSAGE_TOO_LONG" -> R.string.error_message_length
            "MEDIA_CAPTION_TOO_LONG" -> R.string.error_caption_length
            "PINNED_DIALOGS_TOO_MUCH" -> R.string.error_pin_limit
            else -> when {
                error.code == 429 || error.message.orEmpty().startsWith("FLOOD_WAIT") -> R.string.error_rate_limit
                error.code == 408 -> R.string.error_connection
                error.code in 500..599 -> R.string.error_service_unavailable
                else -> fallback
            }
        }
        else -> fallback
    }
    return strings.get(message)
}
