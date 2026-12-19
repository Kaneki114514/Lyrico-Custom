package com.lonx.lyrico.domain.ttmlstudio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.lonx.lyrico.ui.screens.ttmlstudio.decodeCoverForTtmlStudio
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class TtmlStudioCoverDecoderTest {
    @Test
    fun androidBitmapBridgeDecodesJpegIntoCoverImageWithOklabPalette() {
        val bitmap = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(48, 48, 48))
        for (y in 16 until 56) for (x in 16 until 56) bitmap.setPixel(x, y, Color.rgb(217, 121, 137))
        val bytes = ByteArrayOutputStream().use { output ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output))
            output.toByteArray()
        }
        bitmap.recycle()

        val cover = decodeCoverForTtmlStudio(bytes)
        assertNotNull(cover)
        assertEquals(72, cover!!.width)
        assertEquals(72, cover.height)
        val palette = AmllCoverColor.paletteFor(cover, LyricColorPalette.DEFAULT_PREVIEW_BACKGROUND)
        assertEquals(TtmlColorSource.AMLL_COVER, palette.source)
        assertNotNull(palette.dominantHex)
        assertTrue(palette.foregroundHex != "#FFFFFF")
        assertTrue(palette.foregroundContrast!! >= 4.5)
    }

    @Test
    fun missingOrCorruptBytesReturnNullInsteadOfCrashing() {
        assertNull(decodeCoverForTtmlStudio(null))
        assertNull(decodeCoverForTtmlStudio(ByteArray(0)))
        assertNull(decodeCoverForTtmlStudio(byteArrayOf(1, 2, 3, 4)))
    }
}
