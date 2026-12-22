package dev.otmgram.ui.videonote

import android.os.Build
import androidx.camera.video.VideoRecordEvent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.R
import dev.otmgram.ui.chat.MessageMedia
import dev.otmgram.ui.chat.VideoNote
import dev.otmgram.ui.format.formatDuration
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicReference

class VideoNoteZoomTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule val temp = TemporaryFolder(context.cacheDir)

    private fun TouchInjectionScope.spread() {
        val gap = Offset(width * 0.15f, 0f)
        down(0, center - gap)
        down(1, center + gap)
        for (i in 1..5) {
            val delta = gap * (1f + i / 5f)
            updatePointerTo(0, center - delta)
            updatePointerTo(1, center + delta)
            move()
        }
        up(1)
        // The finger still on screen should not scroll the chat.
        moveTo(0, center - Offset(0f, height * 0.35f))
        up(0)
    }

    @Test
    fun pinchDoesNotPlayOrScrollAndLeavesOrdinaryGesturesAlone() {
        val clip = temp.newFile("circle.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("portrait.mp4").use { input ->
            clip.outputStream().use { input.copyTo(it) }
        }
        var plays = 0
        var holds = 0
        val list = LazyListState()
        compose.setContent {
            OtmgramTheme {
                LazyColumn(state = list) {
                    item { VideoNote(MessageMedia.VideoNote(1, null, 1, null), clip.path, { plays++ }, { holds++ }) }
                    item { Spacer(Modifier.height(1600.dp)) }
                }
            }
        }
        val note = compose.onNodeWithTag("videoNote")
        val reset = compose.onNodeWithTag("resetVideoZoom")
        note.performTouchInput { spread() }
        reset.assertIsDisplayed().assertTextEquals(context.getString(R.string.video_note_zoom, 2f))
        assertFalse(list.canScrollBackward)
        assertEquals(0, plays)
        assertEquals(0, holds)
        note.performTouchInput {
            val gap = Offset(width * 0.3f, 0f)
            down(0, center - gap)
            down(1, center + gap)
            updatePointerTo(0, center - gap / 3f)
            updatePointerTo(1, center + gap / 3f)
            move()
            up(1)
            up(0)
        }
        reset.assertDoesNotExist()
        note.performTouchInput { spread() }
        reset.performTouchInput { click() }
        reset.assertDoesNotExist()
        note.performTouchInput { longClick() }
        assertEquals(1, holds)
        note.performTouchInput { spread() }
        note.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, plays) }
        compose.waitUntil(8000L) { compose.onAllNodesWithTag("resetVideoZoom").fetchSemanticsNodes().isEmpty() }
        note.performTouchInput { spread() }
        note.performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(list.canScrollBackward) }
    }

    @Test
    fun cameraZoomFollowsTheLensAndWorksDuringRecording() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("virtualDevices") == "yes" && Build.HARDWARE.startsWith("ranchu"))
        val file = temp.newFile("recording.mp4")
        val result = AtomicReference<VideoRecordEvent.Finalize>()
        compose.setContent {
            OtmgramTheme(true) {
                VideoNoteRecorder("Test", newFile = { file }, onFinished = { _, event -> result.set(event) }, onCancel = {})
            }
        }
        val camera = compose.onNodeWithTag("cameraPreview")
        val reset = compose.onNodeWithTag("resetVideoZoom")
        fun waitForCamera() = compose.waitUntil(10000L) {
            compose.onAllNodes(hasTestTag("startVideoNote") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        waitForCamera()
        camera.performTouchInput { spread() }
        reset.assertIsDisplayed()
        compose.onNodeWithTag("switchCamera").performClick()
        waitForCamera()
        reset.assertDoesNotExist()
        compose.onNodeWithTag("startVideoNote").performClick()
        compose.waitUntil(12000L) { compose.onAllNodesWithText(formatDuration(0)).fetchSemanticsNodes().isEmpty() }
        camera.performTouchInput { spread() }
        reset.assertIsDisplayed().performClick()
        reset.assertDoesNotExist()
        compose.onNodeWithTag("stopVideoNote").performClick()
        compose.waitUntil(10000L) { result.get() != null }
        assertFalse(result.get().hasError())
        assertTrue(file.length() > 0)
    }
}
