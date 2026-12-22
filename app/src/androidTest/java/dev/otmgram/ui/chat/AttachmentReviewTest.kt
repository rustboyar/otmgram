package dev.otmgram.ui.chat

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.view.descendants
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.R
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.SendQuality
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AttachmentReviewTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val created = mutableListOf<File>()
    private var closed = false
    private var sent = emptyList<Uri>()

    private fun sample(video: Boolean = false): Uri {
        val file = OutgoingFiles(context).newFile(if (video) "mp4" else "png")
        created += file
        file.outputStream().use { out ->
            if (video) instrumentation.context.assets.open("portrait.mp4").use { it.copyTo(out) }
            else createBitmap(96, 128).compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }

    @After
    fun cleanup() {
        created.forEach { it.delete() }
    }

    private fun show(draft: MediaDraft<Uri>) {
        val previews = FilmPreviews(context)
        compose.setContent {
            OtmgramTheme {
                MediaPreviewScreen(
                    draft, "Maya", SendQuality.HD, null, "",
                    onSend = { _, _, _ -> sent = draft.items }, onDismiss = { closed = true }, films = previews,
                )
            }
        }
    }

    private fun waitFor(tag: String) = compose.waitUntil(5000L) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) = compose.onNodeWithTag(tag).assertIsDisplayed().performClick()

    @Test
    fun backFromAnUnselectedPhotoClosesWithoutDiscard() {
        val draft = MediaDraft<Uri>()
        draft.review(sample())
        show(draft)
        waitFor("filmPhoto")
        tap("cancelSend")
        waitFor("gallerySheet")
        tap("closeGallery")
        compose.waitUntil(5000L) { closed }
        assertTrue(draft.items.isEmpty())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun sendingAnUnselectedPreviewIncludesJustThatPhoto() {
        val source = sample()
        val draft = MediaDraft<Uri>()
        draft.review(source)
        show(draft)
        waitFor("filmPhoto")
        assertTrue(draft.items.isEmpty())
        tap("sendMedia")
        compose.runOnIdle { assertEquals(listOf(source), sent) }
    }

    @Test
    fun cancellingDiscardKeepsTheStrokeAndBackDiscardsOnlyThatTool() {
        val draft = MediaDraft(listOf(sample()))
        show(draft)
        waitFor("filmPhoto")
        tap("tool-Crop")
        tap("rotatePhoto")
        val crop = compose.runOnIdle { draft.session!!.value }
        compose.onNodeWithTag("filmPhoto").performTouchInput {
            down(Offset(4f, 4f))
            moveTo(center)
            cancel()
        }
        compose.runOnIdle { assertEquals(crop, draft.session!!.value) }
        tap("applyTool")
        tap("tool-Draw")
        compose.onNodeWithTag("filmPhoto").performTouchInput { click(center) }
        tap("cancelTool")
        tap("dismiss")
        compose.runOnIdle { assertEquals(1, draft.session!!.value.ink.size) }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        waitFor("confirmMediaAction")
        tap("confirmMediaAction")
        compose.runOnIdle {
            assertNull(draft.session)
            assertEquals(1, draft.current.turns)
            assertTrue(draft.current.ink.isEmpty())
            assertFalse(closed)
        }
    }

    @Test
    fun anUnreadableItemCanBeReplacedInPlace() {
        val items = listOf(sample(), sample())
        val draft = MediaDraft(items)
        draft.retryUnsent(emptySet(), "Lake", items.last(), false)
        show(draft)
        compose.onNodeWithText(context.getString(R.string.media_prepare_failed, 2, 2)).assertIsDisplayed()
        tap("replaceFailed")
        compose.runOnIdle {
            assertEquals(items.last(), draft.replace)
            assertEquals(items, draft.items)
            assertEquals("Lake", draft.caption)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun videoPlaysOnlyAfterTappingAndStopsWhenSwitchingPhotos() {
        val draft = MediaDraft(listOf(sample(video = true), sample()))
        show(draft)
        fun playerView() = WindowInspector.getGlobalWindowViews().filterIsInstance<ViewGroup>()
            .firstNotNullOfOrNull { it.descendants.filterIsInstance<PlayerView>().firstOrNull() }
        waitFor("playPreview")
        compose.runOnIdle { assertNull(playerView()) }
        tap("playPreview")
        waitFor("previewVideo")
        compose.waitUntil(10000L) {
            compose.runOnUiThread { (playerView()?.player?.currentPosition ?: 0L) > 0L }
        }
        tap("mediaItem-1")
        waitFor("filmPhoto")
        compose.runOnIdle {
            assertNull(playerView())
            assertTrue(sent.isEmpty())
        }
    }
}
