package com.lonx.lyrico.domain.ttmlstudio

import com.lonx.lyrico.data.lyrics.LyricsResult
import com.lonx.lyrico.data.song.search.SearchSource
import com.lonx.lyrico.data.song.search.SongSearchResult
import com.lonx.lyrico.data.song.search.sanitizeStandardFields
import com.lonx.lyrico.plugin.source.APPLE
import com.lonx.lyrico.plugin.source.REGION_KEY
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Only enrich an explicitly selected recording. Never infer ownership from a label or translation notice. */
internal object CatalogDetails {
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    }
    private fun json(url: HttpUrl): JSONObject {
        val request = Request.Builder().url(url).apply {
            if (url.host == "u.y.qq.com") header("Referer", "https://y.qq.com/")
        }.build()
        return client.newCall(request).execute().use {
            check(it.isSuccessful) { "HTTP ${it.code}" }
            JSONObject(it.body?.string().orEmpty())
        }
    }
    private fun qq(body: JSONObject): JSONObject {
        val url = HttpUrl.Builder().scheme("https").host("u.y.qq.com")
            .addPathSegments("cgi-bin/musicu.fcg").addQueryParameter("format","json")
            .addQueryParameter("data",body.toString()).build()
        return json(url).also { check(it.optInt("code", 0) == 0) { "QQ 音乐请求未成功" } }
    }
    private fun call(module: String, method: String, params: JSONObject) =
        JSONObject().put("module",module).put("method",method).put("param",params)
    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()
    private fun putTrack(out: MutableMap<String,String>, track: JSONObject) {
        track.optInt("index_cd", -1).takeIf { it in 0..998 }?.let { out["disc_number"] = (it+1).toString() }
        track.optInt("index_album").takeIf { it > 0 }?.let { out["track_number"] = it.toString() }
        out["comment"] = track.text("subtitle").ifBlank { track.text("desc") }
        out["date"] = track.text("time_public")
    }

    suspend fun qqSearch(name: String, query: String, page: Int) = withContext(Dispatchers.IO) {
        val method = "music.search.SearchCgiService"
        val params = JSONObject().put("query", query).put("search_type",0).put("page_num",page)
            .put("num_per_page",20).put("highlight",0).put("grp",1)
        val reply = qq(JSONObject().put(method,call(method,"DoSearchForQQMusicDesktop",params))).getJSONObject(method)
        check(reply.optInt("code",0) == 0) { "QQ 音乐搜索未成功" }
        val body = reply.getJSONObject("data").getJSONObject("body")
        val rows = body.optJSONObject("song")?.optJSONArray("list") ?: body.getJSONArray("item_song")
        (0 until rows.length()).mapNotNull { index ->
            val item = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = item.text("id")
            val title = item.text("title").ifBlank { item.text("name") }
            if (id.toLongOrNull()?.let { it > 0 } != true || title.isBlank()) return@mapNotNull null
            val album = item.optJSONObject("album") ?: JSONObject()
            val mid = album.text("mid")
            val artists = item.optJSONArray("singer")
            val fields = mutableMapOf<String,String>()
            putTrack(fields,item)
            SongSearchResult(id, FusionCandidates.QQ, name, title,
                artists?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it)?.text("name") }.joinToString("/") }.orEmpty(),
                album.text("name"), item.optLong("interval") * 1000L, fields["date"].orEmpty(),
                fields["track_number"].orEmpty(),
                if (mid.matches(Regex("[A-Za-z0-9]+"))) "https://y.gtimg.cn/music/photo_new/T002R800x800M000$mid.jpg" else "",
                fields.filterValues { it.isNotBlank() }, mapOf("songMid" to item.text("mid"), "albumMid" to mid))
        }
    }

    private fun qqDetails(song: SongSearchResult): Map<String,String> {
        val mid = song.internal["songMid"].orEmpty()
        val album = song.internal["albumMid"].orEmpty()
        if (mid.isBlank()) return emptyMap()
        val query = JSONObject().put("s",call("music.pf_song_detail_svr","get_song_detail_yqq",
            JSONObject().put("song_type",0).put("song_mid",mid)))
        if (album.isNotBlank()) query.put("a",call("music.musichallAlbum.AlbumInfoServer","GetAlbumDetail",
            JSONObject().put("albumMid",album)))
        val root = qq(query)
        val out = mutableMapOf<String,String>()
        val songData = root.optJSONObject("s")?.takeIf { it.optInt("code",0)==0 }?.optJSONObject("data")
        val track = songData?.optJSONObject("track_info")
        if (track != null) {
            if (track.text("mid").let { it.isNotBlank() && it != mid }) return emptyMap()
            putTrack(out,track)
        }
        val info = songData?.optJSONObject("info")
        for ((key,target) in mapOf("genre" to "genre","lan" to "language","lyricist" to "lyricist",
            "composer" to "composer","copyright" to "copyright")) {
            val values = info?.optJSONObject(key)?.optJSONArray("content") ?: continue
            out[target] = (0 until values.length()).mapNotNull { values.optJSONObject(it)?.text("value") }
                .filter { it.isNotBlank() }.distinct().joinToString("/")
        }
        val data = root.optJSONObject("a")?.takeIf { it.optInt("code",0)==0 }?.optJSONObject("data")
        data?.optJSONObject("singer")?.optJSONArray("singerList")?.let { list ->
            out["album_artist"] = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.text("name") }.joinToString("/")
        }
        val copyright = data?.optJSONObject("basicInfo")?.opt("copyright") as? String
        if (!copyright.isNullOrBlank() && out["copyright"].isNullOrBlank()) out["copyright"] = copyright
        return out
    }

    private fun apple(song: SongSearchResult): Map<String,String> {
        val id = (song.internal["apple_id"] ?: song.id).toLongOrNull() ?: return emptyMap()
        val country = song.internal[REGION_KEY]?.uppercase() ?: if ((song.title+song.artist).any { it in 'ぁ'..'ヿ' }) "JP" else "US"
        fun lookup(key: Long): JSONObject? {
            val url = HttpUrl.Builder().scheme("https").host("itunes.apple.com").addPathSegment("lookup")
                .addQueryParameter("country",country).addQueryParameter("id",key.toString()).build()
            return json(url).getJSONArray("results").optJSONObject(0)
        }
        val track = lookup(id)?.takeIf { it.optLong("trackId") == id } ?: return emptyMap()
        val out = mutableMapOf("genre" to track.text("primaryGenreName"), "album_artist" to track.text("collectionArtistName"),
            "date" to track.text("releaseDate").take(10),"composer" to track.text("composerName"))
        for ((key,field) in mapOf("discNumber" to "disc_number", "trackNumber" to "track_number"))
            track.optInt(key).takeIf { it>0 }?.let { out[field] = it.toString() }
        val albumId = track.optLong("collectionId")
        if (albumId > 0 && (song.fields["copyright"].isNullOrBlank() || song.fields["album_artist"].isNullOrBlank())) runCatching { lookup(albumId) }.getOrNull()?.takeIf { it.optLong("collectionId")==albumId }?.let {
            out["copyright"] = it.text("copyright")
            if (out["album_artist"].isNullOrBlank()) out["album_artist"] = it.text("artistName")
        }
        return out
    }

    private val credit = Regex("""(?i)^\s*(作詞|作词|詞|词|lyrics(?: by)?|lyricist|作曲|曲|composed by|composer|词曲|詞曲|作詞・作曲|作词作曲|版权|著作権|copyright|注释|備考|comment|碟号|disc(?: number)?)\s*[:：]\s*(.{1,240})$""")
    private fun credits(payload: LyricsResult): Map<String,String> {
        val out = mutableMapOf<String,String>()
        val aliases = mapOf("ly" to "lyricist","composername" to "composer",
            "disc" to "disc_number","discnumber" to "disc_number","albumartist" to "album_artist",
            "track" to "track_number","tracknumber" to "track_number","comments" to "comment","lang" to "language")
        for ((raw,value) in payload.tags) {
            val key = raw.trim().lowercase()
            val field = aliases[key] ?: key
            if (field !in setOf("title","artist","album","lyrics","cover_url") && value.isNotBlank()) out[field] = value.trim()
        }
        val lines = payload.original.take(16).map { row -> row.words.joinToString("") { it.text } }.ifEmpty {
            if (payload.rawTtml.isNotBlank()) StudioDraft.displayLines(payload.rawTtml).take(16).map { it.original }
            else payload.rawPlainLrc.lineSequence().take(16).map { it.replace(Regex("""^(?:\[[0-9:.]+])+"""),"") }.toList()
        }
        val names = linkedMapOf<String,MutableSet<String>>()
        for (line in lines) {
            val match = credit.matchEntire(line.trim()) ?: continue
            val value = match.groupValues[2].trim()
            val keys = when (match.groupValues[1].lowercase()) {
                "作詞","作词","詞","词","lyrics","lyrics by","lyricist" -> listOf("lyricist")
                "作曲","曲","composed by","composer" -> listOf("composer")
                "词曲","詞曲","作詞・作曲","作词作曲" -> listOf("lyricist","composer")
                "版权","著作権","copyright" -> listOf("copyright")
                "碟号","disc","disc number" -> listOf("disc_number")
                else -> listOf("comment")
            }
            for (key in keys) names.getOrPut(key) { linkedSetOf() }.add(value)
        }
        for ((key,values) in names) out.putIfAbsent(key,values.joinToString("/"))
        return out
    }

    suspend fun load(song: SongSearchResult, source: SearchSource?): Map<String,String> = supervisorScope {
        suspend fun optional(block: suspend () -> Map<String,String>): Map<String,String> = try {
            withTimeoutOrNull(11000) { block() }.orEmpty()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }
        val known = song.normalizedFields()
        fun missing(vararg fields: String) = fields.any { known[it].isNullOrBlank() }
        val detail = async(Dispatchers.IO) { optional {
            when (song.pluginId) {
                FusionCandidates.QQ -> if (missing("composer", "lyricist", "copyright", "disc_number", "track_number")) qqDetails(song) else emptyMap()
                APPLE -> if (missing("copyright", "album_artist", "disc_number", "track_number", "composer")) apple(song) else emptyMap()
                else -> emptyMap()
            }
        } }
        val header = async(Dispatchers.IO) { optional {
            if (source == null || song.id.isBlank() || !missing("lyricist", "composer", "copyright", "comment")) emptyMap()
            else source.getLyricsCandidates(song).firstOrNull { it.song.id == song.id }?.let { credits(it.lyrics) }.orEmpty()
        } }
        (header.await() + detail.await().filterValues { it.isNotBlank() }).sanitizeStandardFields().filter { (key,value) ->
            value.lowercase() !in setOf("null","unknown","未知","-","暂无") &&
                (key !in setOf("disc_number","track_number") || (value.toIntOrNull() ?: 0)>0) &&
                (key != "copyright" || !value.contains("翻译作品"))
        }
    }
}
