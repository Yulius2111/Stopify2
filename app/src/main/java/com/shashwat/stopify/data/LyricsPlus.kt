package com.shashwat.stopify.data

import android.content.Context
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

    suspend fun find(context: Context, track: SpotifyTrack, durationMs: Long, fresh: Boolean = false): SpotifyColorLyrics? = withContext(Dispatchers.IO) {
        val file = File(File(context.filesDir, "lyricsplus").apply { mkdirs() }, "${track.id.hashCode()}.json")
        if (!fresh && file.exists()) runCatching { parse(file.readText()) }.getOrNull()?.let { return@withContext it }
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        var query = "title=${enc(track.name)}&artist=${enc(track.artist)}"
        if (durationMs > 0) query += "&duration=${durationMs / 1000}"
        // Batas total 10 detik untuk semua mirror.
        withTimeoutOrNull(10_000) {
            for (base in MIRRORS) {
                ensureActive()
                val body = runCatching {
                    val c = URL("$base/v2/lyrics/get?$query").openConnection() as HttpURLConnection
                    c.connectTimeout = 3_000
                    c.readTimeout = 5_000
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
        val root = JSONObject(body)
        val array = root.optJSONArray("lyrics") ?: return null
        val agents = root.optJSONObject("metadata")?.optJSONObject("agents")
        // Suara grup (mis. v1000) tetap rata kiri.
        fun isGroup(id: String) = id == "v1000" || agents?.optJSONObject(id)?.optString("type") == "group"
        var lead: String? = null
        val lines = (0 until array.length()).map { i ->
            val line = array.getJSONObject(i)
            val start = line.optLong("time")
            val syllables = line.optJSONArray("syllabus")
            val parts = (0 until (syllables?.length() ?: 0)).map { j ->
                val s = syllables!!.getJSONObject(j)
                LyricPart(s.optLong("time"), s.optLong("duration"), s.optString("text"), s.optBoolean("isBackground"))
            }
            val words = line.optString("text").ifBlank { parts.joinToString("") { it.text } }.trim()
            val singer = line.optJSONObject("element")?.optString("singer").orEmpty()
            val solo = singer.isNotEmpty() && !isGroup(singer)
            if (solo && lead == null) lead = singer
            SpotifyLyricLine(start, words, start + line.optLong("duration"), parts, solo && singer != lead)
        }.sortedBy { it.startTimeMs }
        // Waktu kosong semua = bukan lirik synced.
        if (lines.isEmpty() || lines.all { it.startTimeMs == 0L }) return null
        return SpotifyColorLyrics("LINE_SYNCED", lines, 0, 0, 0, "Lyrics+")
    }
}
