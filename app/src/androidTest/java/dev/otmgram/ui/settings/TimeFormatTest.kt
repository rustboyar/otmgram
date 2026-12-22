package dev.otmgram.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.core.AppClock
import dev.otmgram.core.ClockFormat
import dev.otmgram.ui.chat.MessageBubble
import dev.otmgram.ui.chat.MessageItem
import dev.otmgram.ui.chat.VoiceActions
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.theme.OtmgramTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TimeFormatTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun changingTheClockUpdatesTheExampleAndExistingMessages() {
        val scope = CoroutineScope(Dispatchers.Default)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val choice = MutableStateFlow<ClockFormat?>(null)
        val clock = AppClock(context, choice, scope)
        val message = MessageItem(
            id = 1, isOutgoing = false, isService = false, senderName = null, forwardedFrom = null, replyTo = null,
            text = "See you soon", media = null, isMediaPlaceholder = false,
            date = LocalDate.now().atTime(17, 7).atZone(ZoneId.systemDefault()).toEpochSecond().toInt(),
            isEdited = false, status = null, reactions = emptyList(),
        )
        try {
            compose.setContent {
                OtmgramTheme {
                    CompositionLocalProvider(LocalClockFormat provides clock.format.collectAsState().value) {
                        Column {
                            TimeFormatCard(choice.collectAsState().value, { choice.value = it })
                            MessageBubble(
                                message, audio = { null }, onClick = {}, onLongClick = {}, onReactionClick = {}, onOpenMedia = {},
                                onPlayVoice = VoiceActions.None, onVideoNoteSound = {}, onRetry = {}, onDiscard = {},
                            )
                        }
                    }
                }
            }
            fun checkChoice(tag: String, use24Hour: Boolean) {
                val chip = compose.onNodeWithTag(tag)
                chip.performClick()
                val expected = if (use24Hour) "17:07" else "5:07 PM"
                compose.waitUntil(5000L) { compose.onAllNodesWithText(expected, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                chip.assertIsSelected()
                compose.onNodeWithTag("timeExample").assertTextEquals(if (use24Hour) "18:05" else "6:05 PM")
            }
            checkChoice("time12", false)
            checkChoice("time24", true)
            checkChoice("timeSystem", DateFormat.is24HourFormat(context))
        } finally {
            scope.cancel()
        }
    }
}
