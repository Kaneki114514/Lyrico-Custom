package com.lonx.lyrico.domain.ttmlstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmllCoverColorTest {
    private fun solid(width: Int, height: Int, argb: Int): CoverImage =
        CoverImage(width, height, IntArray(width * height) { argb })

    @Test
    fun neutralArtworkFallsBackToWhiteWithoutInventingHue() {
        val accent = AmllCoverColor.extract(solid(96, 96, 0xFF808080.toInt()))
        assertNotNull(accent)
        assertEquals("#FFFFFF", hex(accent.foregroundArgb))
        assertEquals("#FFFFFF", hex(accent.glowArgb))
    }

    @Test
    fun dominantUsesWeightedHueFamilyRatherThanWholeImageAverage() {
        // 75% neutral dark grey must not average away the chromatic rose family.
        val width = 96
        val height = 96
        val pixels = IntArray(width * height) { 0xFF303030.toInt() }
        for (y in 24 until 72) for (x in 24 until 72) pixels[y * width + x] = 0xFFD97989.toInt()
        val palette = AmllCoverColor.paletteFor(CoverImage(width, height, pixels), "#242128")
        assertEquals("#D97989", palette.dominantHex)
        assertEquals(TtmlColorSource.AMLL_COVER, palette.source)
        assertNotEquals("#FFFFFF", palette.foregroundHex)
        assertTrue(palette.foregroundContrast!! >= 4.5)
        // Reference accent contract: lighter readable ink and separately lifted chroma glow.
        assertNotEquals(palette.foregroundHex, palette.glowHex)
    }

    @Test
    fun transparentPixelsAreIgnored() {
        val pixels = IntArray(16 * 16) { 0x00FF0000 }
        val accent = AmllCoverColor.extract(CoverImage(16, 16, pixels))
        assertEquals("#FFFFFF", hex(accent.foregroundArgb))
    }

    @Test
    fun manualPaletteValidationAndContrast() {
        assertNotNull(normalizeHex("#a1b2c3"))
        assertEquals("#A1B2C3", normalizeHex(" #a1b2c3 "))
        assertEquals(null, normalizeHex("#12345"))
        assertTrue(contrast("#FFBDC1", "#242128")!! >= 4.5)
        assertEquals("Invalid #RRGGBB colour: bad", runCatching { parseRgbArgb("bad") }.exceptionOrNull()?.message)
    }
}
