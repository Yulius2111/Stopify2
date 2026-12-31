package com.shashwat.stopify.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs

/** Video dari YouTube Music: pasangan Song/Video bawaan, lalu video resmi (OMV). null = lanjut ke AI Mode. */
object YtmVideo {
    private const val VIDEOS = "EgWKAQIQAWoKEAkQChAFEAMQBA=="
    private const val OMV = "MUSIC_VIDEO_TYPE_OMV"
    private val OFFICIAL = setOf(OMV, "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC")
    private val BANNED = listOf("lyric", "lyrics", "lirik", "karaoke", "cover", "instrumental", "reaction", "remix", "nightcore", "slowed", "sped up", "live")

    suspend fun find(track: SpotifyTrack, songId: String?): String? = withContext(Dispatchers.IO) {
        val title = LyricsFinder.clean(track.name)
        val artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty().substringBefore(',').trim()
        val seconds = track.durationMs / 1000
        runCatching { counterpart(songId ?: YtmLyrics.find(title, artist, seconds)?.videoId, title) }.getOrNull()
            ?: runCatching { official(title, artist, seconds) }.getOrNull()
    }

    private fun banned(found: String, wanted: String) = BANNED.any {
        val word = Regex("\\b$it\\b", RegexOption.IGNORE_CASE)
        word.containsMatchIn(found) && !word.containsMatchIn(wanted)
    }

    private fun type(node: JSONObject) = YtmLyrics.all(node, "watchEndpointMusicConfig")
        .firstOrNull()?.optString("musicVideoType").orEmpty()

    private fun counterpart(songId: String?, title: String): String? {
        if (songId == null) return null
        val next = YtmLyrics.post("next", JSONObject().put("videoId", songId).put("playlistId", "RDAMVM$songId")
            .put("isAudioOnly", true).put("enablePersistentPlaylistPanel", true))
        val pair = YtmLyrics.all(next, "playlistPanelVideoWrapperRenderer").firstOrNull {
            it.optJSONObject("primaryRenderer")?.optJSONObject("playlistPanelVideoRenderer")?.optString("videoId") == songId
        } ?: return null
        val video = pair.optJSONArray("counterpart")?.optJSONObject(0)?.optJSONObject("counterpartRenderer")
            ?.optJSONObject("playlistPanelVideoRenderer") ?: return null
        if (type(video) !in OFFICIAL || banned(YtmLyrics.runs(video.optJSONObject("title")), title)) return null
        return video.optString("videoId").ifEmpty { null }
    }

    private fun official(title: String, artist: String, seconds: Long): String? {
        val wanted = YtmLyrics.simple(title)
        val singer = YtmLyrics.simple(artist)
        if (wanted.isEmpty()) return null
        val root = YtmLyrics.post("search", JSONObject().put("query", "$artist $title".trim()).put("params", VIDEOS))
        return YtmLyrics.all(root, "musicResponsiveListItemRenderer").firstNotNullOfOrNull { row ->
            val id = row.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val columns = YtmLyrics.all(row, "musicResponsiveListItemFlexColumnRenderer")
                .map { YtmLyrics.runs(it.optJSONObject("text")) }
            if (id.isEmpty() || columns.size < 2 || type(row) != OMV || banned(columns[0], title)) return@firstNotNullOfOrNull null
            val time = columns[1].split(" • ").lastOrNull { it.matches(Regex("\\d+:\\d{2}")) }?.split(":")
            val length = if (time == null) 0 else time[0].toInt() * 60 + time[1].toInt()
            // Video klip boleh lebih panjang (intro/outro), jadi toleransinya longgar.
            val fits = seconds <= 0 || length == 0 || abs(length - seconds) <= 60
            // Judul video sering memuat nama artis di luar kurung.
            val sameArtist = singer.isEmpty() || YtmLyrics.simple(columns.joinToString(" ")).contains(singer)
            id.takeIf { fits && sameArtist && YtmLyrics.simple(columns[0]).contains(wanted) }
        }
    }
}
