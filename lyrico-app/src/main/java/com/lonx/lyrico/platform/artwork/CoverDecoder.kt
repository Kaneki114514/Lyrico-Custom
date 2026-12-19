package com.lonx.lyrico.platform.artwork

import android.graphics.BitmapFactory
import com.lonx.lyrico.domain.ttmlstudio.CoverImage

/** Android image boundary for the pure-JVM Oklab colour implementation. */
internal fun decodeAlbumArtwork(bytes: ByteArray?): CoverImage? {
    if (bytes == null || bytes.isEmpty() || !hasKnownRasterSignature(bytes)) return null
    return runCatching {
        val options = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
        options.inSampleSize = 1
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 512) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        try {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return null
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            CoverImage(width, height, pixels)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()
}

/**
 * BitmapFactory can be stubbed/inconsistent for non-image input on some JVMs. Album artwork is a
 * raster image, so reject arbitrary bytes before decoding rather than accepting a placeholder
 * bitmap and inventing colours from it.
 */
private fun hasKnownRasterSignature(bytes: ByteArray): Boolean {
    fun at(index: Int, vararg expected: Int): Boolean =
        index >= 0 && index + expected.size <= bytes.size &&
            expected.indices.all { (bytes[index + it].toInt() and 0xFF) == expected[it] }
    fun ascii(index: Int, value: String): Boolean = at(index, *value.map { it.code }.toIntArray())
    return at(0, 0xFF, 0xD8, 0xFF) || // JPEG/JFIF
        at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) || // PNG
        ascii(0, "GIF87a") || ascii(0, "GIF89a") ||
        ascii(0, "BM") ||
        (ascii(0, "RIFF") && ascii(8, "WEBP")) ||
        (ascii(4, "ftyp") && (
            ascii(8, "heic") || ascii(8, "heix") || ascii(8, "hevc") || ascii(8, "hevx") ||
                ascii(8, "mif1") || ascii(8, "msf1") || ascii(8, "avif") || ascii(8, "avis")
            ))
}
