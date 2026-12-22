package dev.otmgram.ui.videonote

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class CircleZoomTest {
    @Test
    fun `the point under the fingers follows their midpoint through a pinch and pan`() {
        val zoom = CircleZoom()
        val focus = Offset(-0.25f, 0.125f)
        val pan = Offset(0.25f, 0f)
        zoom.pinch(2f, focus, pan)
        assertEquals(2f, zoom.scale)
        assertEquals(focus + pan, focus * zoom.scale + zoom.offset)
        zoom.pinch(1.5f, focus + pan, Offset.Zero)
        assertEquals(focus + pan, focus * zoom.scale + zoom.offset)
    }

    @Test
    fun `diagonal panning never reveals the corners and zooming out recenters`() {
        val zoom = CircleZoom()
        zoom.pinch(10f, Offset.Zero, Offset(6f, -8f))
        assertEquals(4f, zoom.scale)
        assertEquals(3f, zoom.offset.getDistance(), 0.0001f)
        zoom.pinch(0.01f, Offset(0.5f, 0.25f), Offset.Zero)
        assertEquals(1f, zoom.scale)
        assertEquals(0f, zoom.offset.getDistance(), 0f)
    }
}
