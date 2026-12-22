package dev.otmgram.ui.chat

import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.PhotoCrop
import dev.otmgram.core.media.PhotoEdits
import dev.otmgram.core.media.PhotoLabel
import dev.otmgram.core.media.PhotoPoint
import dev.otmgram.data.SendQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaDraftTest {
    @Test
    fun editsBelongToTheirSourceAfterMoveRemoveUndoAndReplace() {
        val draft = MediaDraft(listOf("one", "two", "three"))
        draft.caption = "For the album"
        draft.quality = SendQuality.Original
        draft.start(PhotoTool.Crop)
        draft.session!!.change(PhotoEdits(turns = 1))
        draft.finish(true, draft.items)
        draft.move(1)
        assertEquals(listOf("two", "one", "three"), draft.items)
        draft.remove("one")
        assertEquals("three", draft.active)
        assertFalse(draft.hasEdits)
        draft.undoRemoval()
        assertEquals("one", draft.active)
        assertEquals(1, draft.index)
        assertEquals(1, draft.current.turns)
        draft.replace = "one"
        draft.replaceWith("four")
        assertEquals(listOf("two", "four", "three"), draft.items)
        assertFalse(draft.hasEdits)
        assertEquals("For the album", draft.caption)
        assertEquals(SendQuality.Original, draft.quality)
    }

    @Test
    fun filmOnlyChangesOtherStillsWhenRequested() {
        val draft = MediaDraft(listOf("a", "video", "b"))
        val photos = listOf("a", "b")
        draft.start(PhotoTool.Film)
        draft.session!!.change(PhotoEdits(film = FilmLook.Stock.Portra400))
        draft.finish(true, photos)
        assertEquals(setOf("a"), draft.edits.keys)
        draft.start(PhotoTool.Film)
        draft.session!!.applyAll = true
        draft.finish(true, photos)
        assertEquals(photos.toSet(), draft.edits.keys)
        draft.show("b")
        draft.start(PhotoTool.Crop)
        draft.session!!.change(PhotoEdits(turns = 1))
        draft.finish(false, photos)
        assertEquals(FilmLook.Stock.Portra400, draft.current.film)
        assertEquals(0, draft.current.turns)
        draft.remove("a", reversible = false)
        assertNull(draft.removed)
        assertFalse(draft.edits.containsKey("a"))
    }

    @Test
    fun mergingPicksDoesNotDuplicateOrOverfill() {
        val draft = MediaDraft(listOf(1, 2))
        draft.add(listOf(2, 1, 3, 3))
        assertEquals(listOf(1, 2, 3), draft.items)
        draft.add((1..12).toList())
        assertTrue(draft.limitReached)
        assertEquals((1..10).toList(), draft.items)
        draft.remove(1)
        draft.add(listOf(11))
        assertFalse(draft.limitReached)
        draft.undoRemoval()
        assertEquals((2..11).toList(), draft.items)
    }

    @Test
    fun tappingCirclesChangesOrderAndTappingAPhotoOpensItsPreview() {
        val draft = MediaDraft<Int>()
        draft.toggle(16)
        draft.toggle(4)
        draft.toggle(16)
        draft.toggle(32)
        assertEquals(MediaPage.Gallery, draft.page)
        assertEquals(listOf(4, 32), draft.items)
        draft.review(32)
        assertEquals(32, draft.active)
        assertTrue(draft.returnToGallery)
        draft.returnToGrid()
        draft.review(16)
        assertEquals(MediaPage.Preview, draft.page)
        assertEquals(16, draft.previewItem)
        assertEquals(listOf(4, 32), draft.items)
        draft.returnToGrid()
        assertNull(draft.peek)
        assertEquals(32, draft.active)
        draft.review(16)
        draft.selectPreview()
        assertEquals(listOf(4, 32, 16), draft.items)
        assertEquals(16, draft.active)
        draft.returnToGrid()
        draft.review()
        assertEquals(4, draft.active)
    }

    @Test
    fun aFullSelectionAllowsPeekingAndReplacementWithoutOverfilling() {
        val draft = MediaDraft<Int>()
        draft.add((1..10).toList())
        draft.review(11)
        assertTrue(draft.limitReached)
        assertEquals(MediaPage.Preview, draft.page)
        draft.selectPreview()
        assertEquals(10, draft.items.size)
        draft.returnToGrid()
        draft.review(2)
        assertEquals(2, draft.active)
        draft.page = MediaPage.Gallery
        draft.replace = 2
        draft.review(3)
        assertEquals(MediaPage.Gallery, draft.page)
        draft.review(11)
        assertEquals(MediaPage.Preview, draft.page)
        assertEquals(11, draft.active)
        assertEquals(11, draft.items[1])
        assertEquals(10, draft.items.size)
        assertNull(draft.replace)
    }

    @Test
    fun onlyApplyingARealEditSelectsAPeekedPhoto() {
        val draft = MediaDraft<Int>()
        draft.review(1)
        assertTrue(draft.items.isEmpty())
        draft.start(PhotoTool.Crop)
        draft.finish(true, listOf(1))
        assertTrue(draft.items.isEmpty())
        draft.start(PhotoTool.Crop)
        draft.session!!.change(PhotoEdits(turns = 1))
        assertTrue(draft.hasToolChanges(listOf(1)))
        draft.finish(false, listOf(1))
        assertTrue(draft.items.isEmpty())
        draft.start(PhotoTool.Crop)
        draft.session!!.change(PhotoEdits(turns = 1))
        draft.finish(true, listOf(1))
        assertEquals(listOf(1), draft.items)
        assertNull(draft.peek)
        assertEquals(1, draft.current.turns)
    }

    @Test
    fun typingAndDraggingTextSizeEachMakeOneUndoStep() {
        val s = EditSession(PhotoTool.Text, PhotoEdits.None)
        val label = PhotoLabel("Lake", PhotoPoint(.5f, .5f))
        for (i in 1..label.text.length) s.changeContinuously(PhotoEdits(label = label.copy(text = label.text.take(i))))
        s.finishChange()
        for (i in 9..23) s.changeContinuously(PhotoEdits(label = label.copy(size = i / 100f)))
        s.finishChange()
        s.undo()
        assertEquals(label, s.value.label)
        s.undo()
        assertEquals(PhotoEdits.None, s.value)
        assertFalse(s.canUndo)
        s.redo()
        s.redo()
        assertEquals(label.copy(size = .23f), s.value.label)
    }

    @Test
    fun undoingToTheOriginalMakesBackSafeAgain() {
        val draft = MediaDraft(listOf(1, 2))
        draft.start(PhotoTool.Crop)
        val session = checkNotNull(draft.session)
        session.change(PhotoEdits(turns = 1))
        assertTrue(draft.hasToolChanges(draft.items))
        session.undo()
        assertFalse(draft.hasToolChanges(draft.items))
        session.redo()
        assertTrue(draft.hasToolChanges(draft.items))
        draft.finish(false, draft.items)
        assertFalse(draft.hasEdits)
    }

    @Test
    fun oneGestureAddsOneUndoStepAndRotationKeepsTheCrop() {
        val session = EditSession(PhotoTool.Crop, PhotoEdits.None)
        val crop = PhotoCrop.centered(0.5f)
        session.changeContinuously(PhotoEdits(crop = crop))
        session.changeContinuously(PhotoEdits(crop = crop.move(2f, 0f)))
        session.finishChange()
        val moved = PhotoCrop(.5f, 0f, 1f, 1f)
        assertEquals(moved, session.value.crop)
        session.changeContinuously(PhotoEdits(crop = crop))
        session.cancelChange()
        assertEquals(moved, session.value.crop)
        session.undo()
        assertEquals(PhotoEdits.None, session.value)
        session.redo()
        assertEquals(moved, session.value.crop)
        assertEquals(session.value, session.value.rotate().rotate().rotate().rotate())
        val resized = moved.resize(true, false, PhotoPoint(.2f, .3f), 1.5f)
        assertEquals(1.5f, resized.width / resized.height, .0001f)
        assertTrue(resized.left >= 0f && resized.bottom <= 1f)
    }
}
