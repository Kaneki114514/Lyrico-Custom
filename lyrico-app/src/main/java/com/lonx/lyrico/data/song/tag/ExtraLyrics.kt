package com.lonx.lyrico.data.song.tag

/** Only explicit lyric field names. Never classify credits or arbitrary comments as lyrics. */
internal fun isExtraLyric(key: String): Boolean {
    val name = key.uppercase().substringAfterLast(':').filter(Char::isLetterOrDigit)
    return name in setOf("SYNCEDLYRICS","SYNCHRONIZEDLYRICS","UNSYNCHRONIZEDLYRICS","UNSYNCEDLYRICS",
        "LRC","TTML","SYLT","LYRICSTTML","LYRICSLRC","LYRICSSYNCED","LYRICSSYNCHRONIZED","LYRICSTRANSLATION",
        "LYRICSJPN","LYRICSCHI","LYRICSZHO","LYRICSJA","LYRICSZH","LYRICSEN","LYRICS","LYRIC")
}
