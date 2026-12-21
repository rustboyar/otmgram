package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.R
import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.SendQuality
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SendPreviewTest {
    @get:Rule
    val compose = createComposeRule()

    // Physical taps must use the final bounds. The system keyboard can move a button
    // after Compose itself has gone idle, both when it opens and when it closes.
    private fun tapAfterTyping(tag: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(500L, 5000L)
        compose.onNodeWithTag(tag).assertIsDisplayed().assertIsEnabled().performClick()
    }

    @Test
    fun editedAlbumKeepsOrderAndCaptionThroughReview() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val files = List(2) { OutgoingFiles(ctx).newFile("png") }
        try {
            files.forEach { f ->
                f.outputStream().use { createBitmap(96, 128).compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val sources = files.map { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) }
            val draft = MediaDraft(sources)
            val previews = FilmPreviews(ctx)
            var sent: Triple<String, SendQuality, Boolean>? = null
            compose.setContent {
                OtmgramTheme {
                    MediaPreviewScreen(
                        draft, "Maya", SendQuality.HD, films = previews, sizes = null, initialCaption = "Morning",
                        onSend = { text, quality, asFiles -> sent = Triple(text, quality, asFiles) }, onDismiss = {},
                    )
                }
            }
            fun tap(name: String) = compose.onNodeWithTag(name).performClick()
            compose.waitUntil(5000L) { compose.onAllNodesWithTag("filmPhoto").fetchSemanticsNodes().isNotEmpty() }
            val frame = compose.onNodeWithTag("filmPhoto").fetchSemanticsNode().boundsInWindow
            fun open(tool: String) {
                tap("tool-$tool")
                val action = if (tool == "Crop") R.string.media_crop else R.string.media_apply
                compose.onNodeWithTag("applyTool").assertTextContains(ctx.getString(action))
                assertEquals(frame, compose.onNodeWithTag("filmPhoto").fetchSemanticsNode().boundsInWindow)
            }
            open("Crop")
            tap("cancelTool")
            open("Draw")
            compose.onNodeWithTag("filmPhoto").performTouchInput { click(center) }
            tap("toolUndo")
            compose.onNodeWithTag("toolUndo").assertIsNotEnabled()
            tap("toolRedo")
            tap("applyTool")
            open("Text")
            compose.onNodeWithTag("photoText").performTextInput("Lake")
            tapAfterTyping("placeText")
            tap("applyTool")
            // The system keyboard can still be closing after Compose has gone idle.
            compose.waitUntil(5000L) {
                compose.onAllNodesWithTag("tool-Film").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onNodeWithTag("filmPhoto").fetchSemanticsNode().boundsInWindow == frame
            }
            open("Film")
            val first = compose.onNodeWithTag("film-None").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            val last = compose.onNodeWithTag("film-TriX400").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertEquals(first.top, last.top)
            compose.onNodeWithTag("film-Portra400").performScrollTo().performClick()
            tap("compareFilm")
            tap("filmAll")
            tap("applyTool")
            tap("chooseQuality")
            tap("quality-SD")
            tap("album")
            tap("moveLater")
            tap("removeItem")
            tap("undoRemoval")
            tap("albumDone")
            val caption = "Morning walk\nBy the lake"
            compose.onNodeWithTag("caption").assertTextContains("Morning").performTextReplacement(caption)
            tapAfterTyping("sendMedia")
            compose.runOnIdle { assertEquals(Triple(caption, SendQuality.SD, false), sent) }
            assertEquals(sources.reversed(), draft.items)
            assertTrue(sources.all { draft.edits[it]?.film == FilmLook.Stock.Portra400 })
            assertEquals(1, draft.edits[sources.first()]?.ink?.size)
            assertEquals("Lake", draft.edits[sources.first()]?.label?.text)
            assertNull(draft.edits[sources.last()]?.label)
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test
    fun cancellingMediaKeepsTheOriginalDraftForTheNextPreview() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val draft = MediaDraft(listOf(Uri.EMPTY))
        val previews = FilmPreviews(ctx)
        val media = mutableStateOf(true)
        var sent: String? = null
        compose.setContent {
            OtmgramTheme {
                if (media.value) {
                    MediaPreviewScreen(
                        draft, "Maya", SendQuality.HD, films = previews, sizes = null, initialCaption = "Draft",
                        onSend = { text, _, _ -> sent = text }, onDismiss = { media.value = false },
                    )
                } else {
                    FilesPreviewScreen(
                        listOf(Uri.EMPTY), "Maya", initialCaption = "Draft",
                        onSend = { sent = it }, onDismiss = {},
                    )
                }
            }
        }
        compose.onNodeWithTag("caption").assertTextContains("Draft").performTextReplacement("Discard me")
        compose.onNodeWithTag("sendMedia").assertIsNotEnabled()
        compose.onNodeWithTag("cancelSend").performClick()
        compose.onNodeWithTag("confirmMediaAction").performClick()
        compose.onNodeWithTag("fileCaption").assertTextContains("Draft").performTextReplacement("Send me")
        assertNull(sent)
        tapAfterTyping("sendFiles")
        compose.runOnIdle { assertEquals("Send me", sent) }
    }
}
