package com.lonx.lyrico.data.lyrics

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class FusionOrder(context: Context) {
    private val prefs = context.getSharedPreferences("fusion-sources", 0)

    fun read(part: String, fallback: String): List<String> {
        val saved = prefs.getString("order.$part", null)
        if (saved != null) runCatching { Json.decodeFromString<List<String>>(saved) }
            .getOrNull()?.let { return it.filter(String::isNotBlank).distinct() }
        return listOfNotNull(prefs.getString(part, fallback)?.takeIf { it.isNotBlank() })
    }

    fun write(part: String, ids: List<String>) {
        prefs.edit().putString("order.$part", Json.encodeToString(ids.distinct())).apply()
    }

    fun snapshot() = mapOf(
        "Original" to read("Original", "com.applemusic.source"),
        "Translation" to read("Translation", "com.qqmusic.source")
    )
}
