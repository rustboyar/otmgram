package dev.otmgram.ui.chat

import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.PhotoCrop
import dev.otmgram.core.media.PhotoEdits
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
    fun oneGestureAddsOneUndoStepAndRotationKeepsTheCrop() {
        val session = EditSession(PhotoTool.Crop, PhotoEdits.None)
        val crop = PhotoCrop.centered(0.5f)
        session.change(PhotoEdits(crop = crop))
        session.change(PhotoEdits(crop = crop.move(2f, 0f)), checkpoint = false)
        val moved = PhotoCrop(.5f, 0f, 1f, 1f)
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
