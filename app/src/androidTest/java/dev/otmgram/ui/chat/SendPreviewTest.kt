package dev.otmgram.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
            tap("tool-Draw")
            compose.onNodeWithTag("filmPhoto").performTouchInput { click(center) }
            tap("toolUndo")
            compose.onNodeWithTag("toolUndo").assertIsNotEnabled()
            tap("toolRedo")
            tap("applyTool")
            tap("tool-Text")
            compose.onNodeWithTag("photoText").performTextInput("Lake")
            tap("placeText")
            tap("applyTool")
            tap("tool-Film")
            tap("film-Portra400")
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
            compose.onNodeWithTag("caption").assertTextContains("Morning").performTextReplacement("Morning walk")
            compose.onNodeWithTag("sendMedia").assertIsEnabled().performClick()
            assertEquals(Triple("Morning walk", SendQuality.SD, false), sent)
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
        compose.onNodeWithTag("sendFiles").performClick()
        assertEquals("Send me", sent)
    }
}
