package dev.otmgram.ui.format

import dev.otmgram.core.ClockFormat
import dev.otmgram.testing.NOON_2026_10_23
import dev.otmgram.testing.TestStrings
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class FormatsTest {

    private val utc = ZoneOffset.UTC
    private val friday = LocalDate.of(2026, 10, 23)
    private val day = 24 * 60 * 60
    private lateinit var locale: Locale

    // Localized date and time formats follow the default locale.
    @Before
    fun setUp() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After
    fun tearDown() {
        Locale.setDefault(locale)
    }

    @Test
    fun `the chat list shows the time today, the weekday this week, else the date`() {
        assertEquals("12:00", chatListDate(NOON_2026_10_23, friday, utc, Locale.UK))
        assertEquals("Tue", chatListDate(NOON_2026_10_23 - 3 * day, friday, utc, Locale.UK))
        assertEquals("09.10.26", chatListDate(NOON_2026_10_23 - 14 * day, friday, utc, Locale.UK))
        // Day first in English (US) too, rather than 10/9/26.
        assertEquals("09.10.26", chatListDate(NOON_2026_10_23 - 14 * day, friday, utc, Locale.US))
    }

    @Test
    fun `both clocks distinguish midnight noon and evening regardless of language`() {
        val noon = NOON_2026_10_23
        val midnight = noon - 12 * 3600
        val evening = noon + 6 * 3600 + 5 * 60
        assertEquals("12:00 AM", formatTime(midnight, utc, ClockFormat.Hour12))
        assertEquals("12:00 PM", formatTime(noon, utc, ClockFormat.Hour12))
        assertEquals("00:00", formatTime(midnight, utc, ClockFormat.Hour24))
        assertEquals("12:00", formatTime(noon, utc, ClockFormat.Hour24))
        assertEquals("18:05", chatListDate(evening, friday, utc, Locale.US, ClockFormat.Hour24))
        assertEquals("6:05 PM", chatListDate(evening, friday, utc, Locale.UK, ClockFormat.Hour12))
        assertEquals("Yesterday, 6:05 PM", postedAt(evening, TestStrings, friday.plusDays(1), utc, ClockFormat.Hour12))
        assertEquals("Tomorrow, 6:05 PM", sendsAt(evening, TestStrings, friday.minusDays(1), utc, ClockFormat.Hour12))
        assertEquals("last seen at 6:05 PM", lastSeen(TdApi.UserStatusOffline(evening), TestStrings, friday, utc, ClockFormat.Hour12))
        assertEquals("1:05", formatDuration(65))
    }

    @Test
    fun `the viewer says today and yesterday, the date before`() {
        assertEquals("Today, 12:00", postedAt(NOON_2026_10_23, TestStrings, friday, utc))
        assertEquals("Yesterday, 12:00", postedAt(NOON_2026_10_23 - day, TestStrings, friday, utc))
        assertEquals("20 Oct 2026, 12:00", postedAt(NOON_2026_10_23 - 3 * day, TestStrings, friday, utc))
    }
}
