package dev.otmgram.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun smallTextIsReadableOnLightAndDarkBackdrops() {
        for (palette in listOf(Palette(false), Palette(true))) {
            readable(palette.Ink, palette.Sheet)
            for (background in listOf(Color.White, Color.Black)) {
                readable(Color.White, palette.MediaScrim.compositeOver(background))
                readable(palette.Meta, palette.TimeChip.compositeOver(background))
            }
        }
    }

    @Test
    fun openingASheetDimsTheChat() {
        for (palette in listOf(Palette(false), Palette(true))) {
            val dimmed = palette.SheetScrim.compositeOver(palette.Paper)
            assertTrue(dimmed.luminance() < palette.Paper.luminance())
        }
    }

    private fun readable(text: Color, surface: Color) {
        val light = maxOf(text.luminance(), surface.luminance())
        val dark = minOf(text.luminance(), surface.luminance())
        val ratio = (light + 0.05f) / (dark + 0.05f)
        assertTrue("Contrast was $ratio for $text on $surface", ratio >= 4.5f)
    }
}
