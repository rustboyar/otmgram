package dev.otmgram.ui.chat

import android.accessibilityservice.AccessibilityService
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.SendQuality
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GallerySheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun androidPickerIsAvailableWithOrWithoutLibraryAccess() {
        val previews = FilmPreviews(InstrumentationRegistry.getInstrumentation().targetContext)
        val draft = MediaDraft<Uri>()
        var requested = 0
        compose.setContent {
            OtmgramTheme {
                MediaPreviewScreen(
                    draft, "Maya", SendQuality.HD, null, "", { _, _, _ -> error("Unexpected send") }, {}, previews,
                    onAdd = { requested++ },
                )
            }
        }
        compose.waitForIdle()
        if (compose.onAllNodesWithTag("galleryAlbums").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("galleryAlbums").performClick()
        }
        compose.onNodeWithTag("browseAll").assertIsDisplayed().performClick()
        assertEquals(1, requested)
        assertTrue(draft.items.isEmpty())
    }

    @Test
    fun cancellingBackLeavesTheOriginalSheetInPlace() = cancelDiscard(useBack = true)

    @Test
    fun cancellingCloseLeavesTheOriginalSheetInPlace() = cancelDiscard(useBack = false)

    private fun cancelDiscard(useBack: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val previews = FilmPreviews(instrumentation.targetContext)
        val draft = MediaDraft<Uri>()
        var dismissed = false
        compose.setContent {
            OtmgramTheme {
                MediaPreviewScreen(draft, "Maya", SendQuality.HD, null, "", { _, _, _ -> error("Unexpected send") }, { dismissed = true }, previews)
            }
        }
        compose.runOnIdle {
            draft.add(listOf(Uri.EMPTY))
            draft.caption = "Keep this caption"
        }
        val review = compose.onNodeWithTag("galleryReview")
        val id = review.assertIsDisplayed().fetchSemanticsNode().id
        if (useBack) {
            instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        } else {
            compose.onNodeWithTag("closeGallery").performClick()
        }
        compose.waitUntil(5000L) { compose.onAllNodesWithTag("confirmMediaAction").fetchSemanticsNodes().isNotEmpty() }
        review.assertIsDisplayed()
        compose.onNodeWithTag("dismiss").performClick()
        assertFalse(dismissed)
        assertEquals(id, review.assertIsDisplayed().fetchSemanticsNode().id)
        compose.onNodeWithTag("mediaItem-0").assertDoesNotExist()
        compose.onNodeWithText("to Maya").assertDoesNotExist()
        compose.onNodeWithTag("caption").assertTextContains("Keep this caption")
        assertEquals(listOf(Uri.EMPTY), draft.items)
        compose.onNodeWithTag("closeGallery").performClick()
        compose.onNodeWithTag("confirmMediaAction").performClick()
        assertTrue(dismissed)
    }
}
