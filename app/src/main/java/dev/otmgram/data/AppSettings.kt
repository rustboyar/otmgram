package dev.otmgram.data

import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.otmgram.R
import dev.otmgram.core.ClockFormat
import dev.otmgram.core.media.FilmLook
import dev.otmgram.di.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** How new messages reach the phone, for notifications. */
enum class NotificationMode(@StringRes val label: Int) {
    /** The app stays connected in the background ([dev.otmgram.sync.ConnectionService]); a check every hour backs it up. */
    Instant(R.string.mode_instant),

    /** The app checks every [CheckInterval]. */
    Interval(R.string.mode_interval),
    Off(R.string.mode_off),
}

/** How often to check for new messages, without push. */
enum class CheckInterval(val minutes: Long, @StringRes val label: Int) {
    Minutes15(15, R.string.interval_15_min),
    Minutes30(30, R.string.interval_30_min),
    Hour1(60, R.string.interval_1_hour),
    Hours3(180, R.string.interval_3_hours),
}

/** How much downloaded media to keep; [bytes] is null for no limit. */
enum class CacheLimit(val bytes: Long?, @StringRes val label: Int) {
    Mb500(500_000_000, R.string.cache_500_mb),
    Gb1(1_000_000_000, R.string.cache_1_gb),
    Gb2(2_000_000_000, R.string.cache_2_gb),
    None(null, R.string.cache_no_limit),
}

/** How picked photos and videos are sent: made smaller ([SD], [HD]) or as they are. */
enum class SendQuality(@StringRes val label: Int) {
    SD(R.string.quality_sd),
    HD(R.string.quality_hd),
    Original(R.string.quality_original),
}

enum class Appearance(@StringRes val label: Int) {
    System(R.string.appearance_auto),
    Day(R.string.appearance_day),
    Evening(R.string.appearance_evening),
}

private val BOOKMARKS = stringSetPreferencesKey("bookmarks")
private val TIME_FORMAT = stringPreferencesKey("time_format")
private val APPEARANCE = stringPreferencesKey("appearance")
private val NOTIFICATION_MODE = stringPreferencesKey("notification_mode")
private val CHECK_INTERVAL = stringPreferencesKey("check_interval")
private val COMPRESS = booleanPreferencesKey("compress_by_default")
private val SEND_QUALITY = stringPreferencesKey("send_quality")
private val LAST_FILM = stringPreferencesKey("last_film")
private val CACHE_LIMIT = stringPreferencesKey("cache_limit")
private val MESSAGE_TEXT = booleanPreferencesKey("notification_message_text")
private val NOTIFICATIONS_ASKED = booleanPreferencesKey("notification_permission_asked")

/** Settings of the app on this phone; they stay across logins. */
@Singleton
class AppSettings @Inject constructor(
    @SettingsStore private val settings: DataStore<Preferences>,
) {
    /** Telegram message identifiers only, never the text or the sender. */
    fun bookmarks(chatId: Long): Flow<Set<Long>> = settings.data.map { prefs ->
        prefs[BOOKMARKS].orEmpty().filter { it.startsWith("$chatId/") }.mapNotNull { it.substringAfter('/').toLongOrNull() }.toSet()
    }

    suspend fun toggleBookmark(chatId: Long, id: Long): Boolean {
        val key = "$chatId/$id"
        val updated = settings.edit {
            val current = it[BOOKMARKS].orEmpty()
            it[BOOKMARKS] = if (key in current) current - key else current + key
        }
        return key in updated[BOOKMARKS].orEmpty()
    }

    suspend fun clearBookmarks() {
        settings.edit { it.remove(BOOKMARKS) }
    }

    /** Null follows the phone's clock. */
    val timeFormat = settings.data.map { prefs -> ClockFormat.entries.find { it.name == prefs[TIME_FORMAT] } }

    suspend fun setTimeFormat(format: ClockFormat?) {
        settings.edit { if (format == null) it.remove(TIME_FORMAT) else it[TIME_FORMAT] = format.name }
    }

    val appearance = settings.data.map { prefs -> Appearance.entries.find { it.name == prefs[APPEARANCE] } ?: Appearance.System }

    suspend fun setAppearance(mode: Appearance) {
        settings.edit { it[APPEARANCE] = mode.name }
    }

    /** Earlier versions had only intervals, "Never" among them, then Instant by push ("Push"). */
    val notificationMode: Flow<NotificationMode> = settings.data.map { prefs ->
        val stored = prefs[NOTIFICATION_MODE]
        NotificationMode.entries.find { it.name == stored }
            ?: when {
                stored == "Push" -> NotificationMode.Instant
                prefs[CHECK_INTERVAL] == "Never" -> NotificationMode.Off
                else -> NotificationMode.Interval
            }
    }

    val checkInterval: Flow<CheckInterval> = settings.data.map { prefs ->
        CheckInterval.entries.find { it.name == prefs[CHECK_INTERVAL] } ?: CheckInterval.Minutes15
    }

    /** The quality the send preview starts with. Earlier versions had only Compress, on or off. */
    val sendQuality: Flow<SendQuality> = settings.data.map { prefs ->
        SendQuality.entries.find { it.name == prefs[SEND_QUALITY] }
            ?: if (prefs[COMPRESS] == false) SendQuality.Original else SendQuality.HD
    }

    val cacheLimit: Flow<CacheLimit> = settings.data.map { prefs ->
        CacheLimit.entries.find { it.name == prefs[CACHE_LIMIT] } ?: CacheLimit.Gb2
    }

    /** Whether notifications include message text; off keeps it off the lock screen. */
    val showMessageText: Flow<Boolean> = settings.data.map { it[MESSAGE_TEXT] ?: false }

    /** Whether the app has asked for the notification permission; it asks once. */
    val notificationsAsked: Flow<Boolean> = settings.data.map { it[NOTIFICATIONS_ASKED] ?: false }

    suspend fun setNotificationsAsked() {
        settings.edit { it[NOTIFICATIONS_ASKED] = true }
    }

    suspend fun setShowMessageText(show: Boolean) {
        settings.edit { it[MESSAGE_TEXT] = show }
    }

    suspend fun setNotificationMode(mode: NotificationMode) {
        settings.edit { it[NOTIFICATION_MODE] = mode.name }
    }

    suspend fun setCheckInterval(interval: CheckInterval) {
        settings.edit { it[CHECK_INTERVAL] = interval.name }
    }

    /** The film last sent photos with, offered first after None; null if none yet. */
    val lastFilm: Flow<FilmLook.Stock?> = settings.data.map { prefs -> FilmLook.Stock.entries.find { it.name == prefs[LAST_FILM] } }

    suspend fun setLastFilm(film: FilmLook.Stock) {
        settings.edit { it[LAST_FILM] = film.name }
    }

    suspend fun setSendQuality(quality: SendQuality) {
        settings.edit { it[SEND_QUALITY] = quality.name }
    }

    suspend fun setCacheLimit(limit: CacheLimit) {
        settings.edit { it[CACHE_LIMIT] = limit.name }
    }
}
