package com.shashwat.stopify.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/** Lirik KRC (per kata) dari KuGou: lapisan cadangan terakhir. Tidak resmi, bisa berubah. */
object KuGou {
    private val KEY = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
    private val LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val WORD = Regex("""<(\d+),(\d+),-?\d+>([^<]*)""")
    private val CREDIT = Regex("""^\s*(作词|作曲|编曲|制作人|词|曲|Lyrics by|Composed by|Written by|Produced by)\s*[:：].*""", RegexOption.IGNORE_CASE)

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5_000
            c.readTimeout = 8_000
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun simple(s: String) = s.lowercase()
        .replace(Regex("""\(.*?\)|\[.*?]"""), "").filter { it.isLetterOrDigit() }

    /** null = tidak ada yang cocok; melempar kalau jaringannya gagal. */
    suspend fun find(track: SpotifyTrack): SpotifyColorLyrics? = withContext(Dispatchers.IO) {
        val title = LyricsFinder.clean(track.name)
        val artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty().substringBefore(',').trim()
        val seconds = track.durationMs / 1000
        val wanted = simple(title)
        val singer = simple(artist)
        // Tanpa artis dan durasi, lagu tidak bisa dipastikan.
        if (wanted.isEmpty() || (singer.isEmpty() && seconds <= 0)) return@withContext null
        val songs = get("https://mobileservice.kugou.com/api/v3/search/song?format=json&page=1&pagesize=10&keyword=${enc("$title $artist".trim())}")
            .optJSONObject("data")?.optJSONArray("info") ?: return@withContext null
        val song = (0 until songs.length()).map { songs.getJSONObject(it) }.firstOrNull {
            val name = simple(it.optString("songname"))
            val who = simple(it.optString("singername"))
            name.isNotEmpty() && (name == wanted || (singer.isEmpty() && wanted.contains(name))) &&
                (singer.isEmpty() || who.contains(singer)) &&
                (seconds <= 0 || abs(it.optLong("duration") - seconds) <= 5)
        } ?: return@withContext null
        val candidate = get("https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&hash=${song.getString("hash")}&duration=${song.optLong("duration") * 1000}")
            .optJSONArray("candidates")?.optJSONObject(0) ?: return@withContext null
        val content = get("https://lyrics.kugou.com/download?ver=1&client=pc&fmt=krc&charset=utf8&id=${candidate.getString("id")}&accesskey=${candidate.getString("accesskey")}")
            .optString("content")
        if (content.isEmpty()) return@withContext null
        val lines = parse(decode(Base64.decode(content, Base64.DEFAULT)), "${song.optString("singername")} - ${song.optString("songname")}")
        if (lines.isEmpty()) null else SpotifyColorLyrics("LINE_SYNCED", lines, 0, 0, 0, "KuGou")
    }

    /** Versi per kalimat: tanpa waktu per kata. */
    fun perLine(lyrics: SpotifyColorLyrics) = SpotifyColorLyrics(
        "LINE_SYNCED", lyrics.lines.map { it.copy(parts = emptyList()) }, 0xFF3D2A2A.toInt(), -1, -1, "KuGou"
    )

    /** KRC: 4 byte "krc1", sisanya di-XOR lalu zlib. */
    private fun decode(raw: ByteArray): String {
        val data = ByteArray(raw.size - 4) { (raw[it + 4].toInt() xor KEY[it % KEY.size]).toByte() }
        return InflaterInputStream(data.inputStream()).bufferedReader().use { it.readText() }
    }

    private fun parse(body: String, header: String): List<SpotifyLyricLine> = body.lines().mapNotNull { row ->
        val (start, length, rest) = LINE.find(row.trim())?.destructured ?: return@mapNotNull null
        val begin = start.toLong()
        val parts = WORD.findAll(rest).map {
            val (offset, duration, text) = it.destructured
            LyricPart(begin + offset.toLong(), duration.toLong(), text, false)
        }.toList()
        val words = parts.joinToString("") { it.text }.trim()
        // Baris judul dan nama pencipta di awal bukan lirik.
        if (words.isEmpty() || CREDIT.matches(words) || (begin < 5_000 && simple(words) == simple(header))) null
        else SpotifyLyricLine(begin, words, begin + length.toLong(), parts, false)
    }
}
