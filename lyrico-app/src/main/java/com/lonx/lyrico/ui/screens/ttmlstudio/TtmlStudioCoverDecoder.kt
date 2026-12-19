package com.lonx.lyrico.ui.screens.ttmlstudio

import android.graphics.BitmapFactory
import com.lonx.lyrico.domain.ttmlstudio.CoverImage

/** Android image boundary for the pure-JVM Oklab colour implementation. */
internal fun decodeCoverForTtmlStudio(bytes: ByteArray?): CoverImage? {
    if (bytes == null || bytes.isEmpty()) return null
    return runCatching {
        val options = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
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
