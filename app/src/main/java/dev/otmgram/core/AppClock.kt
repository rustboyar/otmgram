package dev.otmgram.core

import android.content.Context
import android.database.ContentObserver
import android.provider.Settings
import android.text.format.DateFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The app uses the same hour cycle in timestamps and in the scheduling picker. */
enum class ClockFormat(pattern: String) {
    Hour24("HH:mm"),
    Hour12("h:mm a"),
    ;

    private val formatter = DateTimeFormatter.ofPattern(pattern, Locale.US)
    fun format(time: LocalTime): String = time.format(formatter)
}

/** A missing override follows Android's clock setting, including changes while the app is open. */
class AppClock(private val context: Context, preference: Flow<ClockFormat?>, scope: CoroutineScope) {
    private fun systemFormat() = if (DateFormat.is24HourFormat(context)) ClockFormat.Hour24 else ClockFormat.Hour12

    private val system = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(systemFormat())
            }
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.TIME_12_24), false, observer)
        trySend(systemFormat())
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    val format = combine(preference, system) { choice, device -> choice ?: device }
        .stateIn(scope, SharingStarted.Eagerly, systemFormat())
}
