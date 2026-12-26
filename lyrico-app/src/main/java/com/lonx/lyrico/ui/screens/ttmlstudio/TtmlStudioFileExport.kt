package com.lonx.lyrico.ui.screens.ttmlstudio

import android.content.Context
import android.net.Uri
import java.io.IOException

/**
 * Writes Studio output only to the URI explicitly returned by the system CreateDocument picker.
 * This helper never derives a path from the song title and never opens the original lyrics file.
 */
internal fun writeTtmlToUri(context: Context, uri: Uri, output: String): Int {
    val bytes = output.toByteArray(Charsets.UTF_8)
    val stream = context.contentResolver.openOutputStream(uri, "wt")
        ?: throw IOException("无法打开导出位置")
    stream.use { it.write(bytes) }
    return bytes.size
}
