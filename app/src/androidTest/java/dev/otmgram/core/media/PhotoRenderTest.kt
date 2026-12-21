package dev.otmgram.core.media

import android.graphics.Color
import androidx.core.graphics.createBitmap
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoRenderTest {
    @Test
    fun eraserRevealsPhotoAndInkFollowsRotationAndCrop() {
        val source = createBitmap(200, 100).apply { eraseColor(Color.BLUE) }
        val line = InkStroke(listOf(PhotoPoint(.25f, .5f), PhotoPoint(.75f, .5f)), Color.RED, .12f, false)
        val erase = InkStroke(listOf(PhotoPoint(.5f, .5f)), Color.BLACK, .2f, true)
        val edit = PhotoEdits(ink = listOf(line, erase)).rotate().copy(crop = PhotoCrop.centered(2f))
        val image = edit.render(source, 100)
        try {
            assertEquals(100, image.width)
            assertEquals(100, image.height)
            assertEquals(Color.RED, image.getPixel(50, 20))
            assertEquals(Color.BLUE, image.getPixel(50, 50))
            assertEquals(Color.BLUE, image.getPixel(20, 50))
            assertEquals(Color.BLUE, source.getPixel(70, 50))
        } finally {
            source.recycle()
            image.recycle()
        }
    }
}
