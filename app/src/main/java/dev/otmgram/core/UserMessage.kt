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
fun Exception.userMessage(strings: Strings, @StringRes fallback: Int = R.string.something_went_wrong): String =
    knownMessage(strings) ?: strings.get(fallback)

/** The app's words for a failure it recognises; null for one only the feature's own fallback can describe. */
fun Exception.knownMessage(strings: Strings): String? {
    val message = when (this) {
        is CancellationException -> throw this
        is UnknownHostException, is ConnectException, is SocketTimeoutException -> R.string.error_connection
        is FileNotFoundException -> R.string.error_file_missing
        is SecurityException -> R.string.error_permission
        is TdException -> when (val reason = error.message.orEmpty()) {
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
                error.code == 429 || reason.startsWith("FLOOD_WAIT") || reason.startsWith("SLOWMODE_WAIT") ->
                    return waitMessage(strings, reason.takeLastWhile(Char::isDigit).toIntOrNull())
                // TDLib refuses these itself, in English, before asking Telegram.
                (reason.startsWith("CHAT_SEND_") && reason.endsWith("_FORBIDDEN")) || reason.startsWith("Not enough rights") ||
                    reason.startsWith("Have no write access") -> R.string.error_chat_no_rights
                reason.contains("too big", ignoreCase = true) || reason == "FILE_PARTS_INVALID" -> R.string.error_file_size
                error.code == 408 -> R.string.error_connection
                error.code in 500..599 -> R.string.error_service_unavailable
                else -> return null
            }
        }
        else -> return null
    }
    return strings.get(message)
}

/** Telegram says how long to wait; without that the message would invite retrying straight away. */
private fun waitMessage(strings: Strings, seconds: Int?): String = when {
    seconds == null || seconds <= 0 -> strings.get(R.string.error_rate_limit)
    seconds < 90 -> strings.plural(R.plurals.error_rate_limit_seconds, seconds, seconds)
    else -> ((seconds + 59) / 60).let { strings.plural(R.plurals.error_rate_limit_minutes, it, it) }
}
