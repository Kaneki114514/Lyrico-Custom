package com.lonx.lyrico.platform.artwork

import android.graphics.BitmapFactory
import com.lonx.lyrico.domain.ttmlstudio.CoverImage

// Only the immutable sampling grid is needed for Oklab. A digest also
// reuses the grid across tracks that share the same embedded cover.
private val grids = LinkedHashMap<String, CoverImage>(32, .75f, true)

internal fun decodeAlbumArtwork(bytes: ByteArray?): CoverImage? {
    if (bytes == null || bytes.isEmpty() || !hasKnownRasterSignature(bytes)) return null
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toString(Charsets.ISO_8859_1)
    // Don't decode several large covers in parallel in a batch.
    return synchronized(grids) {
        grids[digest] ?: (sampleCover(bytes, false) ?: sampleCover(bytes, true))?.also {
            grids[digest] = it
            if (grids.size > 32) grids.remove(grids.keys.first())
        }
    }
}

private fun sampleCover(bytes: ByteArray, compact: Boolean): CoverImage? {
    return runCatching {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            inSampleSize = 1
            inScaled = false
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..16384 || options.outHeight !in 1..16384) return null
        // The reference picks the accent BEFORE making its 512 px thumbnail.
        // Preserve that grid for normal covers. Bound oversized decodes to 64 MiB.
        while ((compact && maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 512) ||
            (options.outWidth.toLong() / options.inSampleSize) *
            (options.outHeight.toLong() / options.inSampleSize) > 16L * 1024 * 1024) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        try {
            val step = (maxOf(bitmap.width, bitmap.height) + 95) / 96
            val width = (bitmap.width + step - 1) / step
            val height = (bitmap.height + step - 1) / step
            val pixels = IntArray(width * height)
            val row = IntArray(bitmap.width)
            for (y in 0 until height) {
                bitmap.getPixels(row, 0, row.size, 0, y * step, row.size, 1)
                for (x in 0 until width) pixels[y * width + x] = row[x * step]
            }
            // max(width,height) <= 96, so AmllCoverColor now uses step 1.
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
