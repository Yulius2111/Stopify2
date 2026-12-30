package com.shashwat.stopify.data

import android.content.Context
import com.shashwat.stopify.data.model.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Lirik per suku kata dari server Lyrics+ (tanpa login), disimpan supaya bisa diputar offline. */
object LyricsPlus {
    /** Dicoba berurutan; tambah atau ganti mirror di sini. */
    private val MIRRORS = listOf(
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lrc.red"
    )

    suspend fun find(context: Context, track: SpotifyTrack, durationMs: Long): SpotifyColorLyrics? = withContext(Dispatchers.IO) {
        val file = File(File(context.filesDir, "lyricsplus").apply { mkdirs() }, "${track.id.hashCode()}.json")
        if (file.exists()) runCatching { parse(file.readText()) }.getOrNull()?.let { return@withContext it }
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        var query = "title=${enc(track.title)}&artist=${enc(track.artist)}"
        if (durationMs > 0) query += "&duration=${durationMs / 1000}"
        // Batas total 5 detik untuk semua mirror.
        withTimeoutOrNull(5_000) {
            for (base in MIRRORS) {
                ensureActive()
                val body = runCatching {
                    val c = URL("$base/v2/lyrics/get?$query").openConnection() as HttpURLConnection
                    c.connectTimeout = 2_000
                    c.readTimeout = 3_000
                    try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
                }.getOrNull() ?: continue
                val found = runCatching { parse(body) }.getOrNull() ?: continue
                runCatching { file.writeText(body) }
                return@withTimeoutOrNull found
            }
            null
        }
    }

    private fun parse(body: String): SpotifyColorLyrics? {
        val array = JSONObject(body).optJSONArray("lyrics") ?: return null
        val lines = (0 until array.length()).map { i ->
            val line = array.getJSONObject(i)
            val start = line.optLong("time")
            val syllables = line.optJSONArray("syllabus")
            val parts = (0 until (syllables?.length() ?: 0)).map { j ->
                val s = syllables!!.getJSONObject(j)
                LyricPart(s.optLong("time"), s.optLong("duration"), s.optString("text"), s.optBoolean("isBackground"))
            }
            val words = line.optString("text").ifBlank { parts.joinToString("") { it.text } }.trim()
            SpotifyLyricLine(start, words, start + line.optLong("duration"), parts)
        }.sortedBy { it.startTimeMs }
        // Waktu kosong semua = bukan lirik synced.
        if (lines.isEmpty() || lines.all { it.startTimeMs == 0L }) return null
        return SpotifyColorLyrics("LINE_SYNCED", lines, 0, 0, 0, "Lyrics+")
    }
}
