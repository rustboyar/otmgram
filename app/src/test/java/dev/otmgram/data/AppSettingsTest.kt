package dev.otmgram.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.otmgram.core.ClockFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppSettingsTest {

    @Test
    fun `bookmarks are scoped to one chat and cleared on logout`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { dir.newFile("bookmarks.preferences_pb").also { it.delete() } }
        val settings = AppSettings(store)
        settings.toggleBookmark(1, 200)
        settings.toggleBookmark(10, 300)
        assertEquals(setOf(200L), settings.bookmarks(1).first())
        settings.toggleBookmark(1, 200)
        assertEquals(emptySet<Long>(), settings.bookmarks(1).first())
        settings.clearBookmarks()
        assertEquals(emptySet<Long>(), settings.bookmarks(10).first())
        settings.setAppearance(Appearance.Evening)
        assertEquals(Appearance.Evening, AppSettings(store).appearance.first())
    }

    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `the clock follows Android by default and remembers an explicit choice`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { dir.newFile("clock.preferences_pb").also { it.delete() } }
        val settings = AppSettings(store)
        assertNull(settings.timeFormat.first())
        for (format in ClockFormat.entries) {
            settings.setTimeFormat(format)
            assertEquals(format, AppSettings(store).timeFormat.first())
        }
        settings.setTimeFormat(null)
        assertNull(AppSettings(store).timeFormat.first())
    }

    @Test
    fun `the quality carries on from Compress, on or off`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { dir.newFile("settings.preferences_pb").also { it.delete() } }
        val settings = AppSettings(store)
        assertEquals(SendQuality.HD, settings.sendQuality.first())
        store.edit { it[booleanPreferencesKey("compress_by_default")] = false }
        assertEquals(SendQuality.Original, settings.sendQuality.first())
        settings.setSendQuality(SendQuality.SD)
        assertEquals(SendQuality.SD, settings.sendQuality.first())
    }

    @Test
    fun `instant by push carries on as instant`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { dir.newFile("settings.preferences_pb").also { it.delete() } }
        val settings = AppSettings(store)
        assertEquals(NotificationMode.Interval, settings.notificationMode.first())
        store.edit { it[stringPreferencesKey("notification_mode")] = "Push" }
        assertEquals(NotificationMode.Instant, settings.notificationMode.first())
        store.edit { it[stringPreferencesKey("notification_mode")] = "" }
        store.edit { it[stringPreferencesKey("check_interval")] = "Never" }
        assertEquals(NotificationMode.Off, settings.notificationMode.first())
    }
}
