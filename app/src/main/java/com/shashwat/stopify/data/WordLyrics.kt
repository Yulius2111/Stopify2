package com.shashwat.stopify.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Lirik mode Lyrics+ dengan kualitas sebagai prioritas: per kata/suku kata dulu
 * (Lyrics+, lalu Unison dan LRCLIB), baru per baris.
 */
object WordLyrics {
    private const val AGENT = "Stopify2 (personal player)"
    private const val CREDIT = "Lyrics from Unison (unison.boidu.dev)"
    private const val RECHECK_MS = 7 * 24 * 60 * 60 * 1000L
    private val http = OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS).build()

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checking = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Yang sudah tersimpan langsung dipakai. Kalau belum per kata, dicari lagi diam-diam
     * setelah seminggu; hasilnya dipakai saat lagu diputar berikutnya.
     */
    suspend fun find(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): SpotifyColorLyrics? =
        withContext(Dispatchers.IO) {
            val folder = File(context.filesDir, "wordlyrics").apply { mkdirs() }
            val name = track.id.replace('/', '_')
            val file = File(folder, "$name.v2.json")
            val none = File(folder, "$name.v2.none")
            val saved = read(file)
            if (saved == null && !none.exists()) return@withContext runCatching { search(context, client, track, file, none, false) }.getOrNull()
                ?: read(File(folder, "$name.json"))
            val checked = maxOf(file.lastModified(), none.lastModified())
            val stale = System.currentTimeMillis() - checked >= RECHECK_MS
            if (stale && (saved == null || level(saved, track) < 2) && checking.add(track.id)) {
                val app = context.applicationContext
                background.launch {
                    try {
                        runCatching { search(app, client, track, file, none, true) }
                    } finally {
                        checking.remove(track.id)
                    }
                }
            }
            saved
        }

    private suspend fun search(
        context: Context, client: SpotifyWebClient?, track: SpotifyTrack, file: File, none: File, fresh: Boolean
    ): SpotifyColorLyrics? = coroutineScope {
        val plus = LyricsPlus.find(context, track, track.durationMs, fresh)
        if (plus != null && level(plus, track) > 0) {
            write(file, plus)
            return@coroutineScope plus
        }
        val unison = async { runCatching { unison(client, track) }.getOrNull() }
        val lrclib = async { runCatching { lrclib(track) } }
        val answer = lrclib.await()
        // Lyrics+ tidak punya: kalau kualitasnya sama, Unison lalu LRCLIB.
        val best = listOfNotNull(unison.await(), answer.getOrNull())
            .filter { level(it, track) > 0 }.maxByOrNull { level(it, track) }
        if (best != null) {
            write(file, best)
        } else if (answer.isSuccess) {
            // Server menjawab tapi tidak ada: catat tanggalnya. Gagal karena internet tidak dicatat.
            if (file.exists()) file.setLastModified(System.currentTimeMillis()) else none.writeText("")
        }
        best
    }

    /** Pilihan per baris untuk daftar manual; yang tidak punya lirik tidak ikut. */
    suspend fun lineOptions(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): List<SpotifyColorLyrics> =
        coroutineScope {
            val unison = async(Dispatchers.IO) { runCatching { unison(client, track) }.getOrNull() }
            val plus = async { runCatching { LyricsPlus.find(context, track, track.durationMs) }.getOrNull() }
            val lrclib = async {
                runCatching {
                    LyricsFinder.search(LyricsFinder.suggestedQuery(track))
                        .filter { it.synced && (track.durationMs <= 0 || abs(it.seconds - track.durationMs / 1000) <= 3) }
                        .minByOrNull { abs(it.seconds - track.durationMs / 1000) }?.lyrics
                }.getOrNull()
            }
            listOfNotNull(plus.await(), unison.await(), lrclib.await()).filter { level(it, track) > 0 }
        }

    private fun pickFile(context: Context, trackId: String) =
        File(File(context.filesDir, "wordlyrics").apply { mkdirs() }, trackId.replace('/', '_') + ".pick.json")

    /** Sumber yang dipilih sendiri, disimpan supaya bisa dipakai offline. */
    fun savePick(context: Context, trackId: String, lyrics: SpotifyColorLyrics) = write(pickFile(context, trackId), lyrics)

    fun readPick(context: Context, trackId: String): SpotifyColorLyrics? = read(pickFile(context, trackId))

    private fun level(lyrics: SpotifyColorLyrics, track: SpotifyTrack) =
        LyricsParsers.level(lyrics.lines, track.durationMs)

    private fun lyrics(provider: String, lines: List<SpotifyLyricLine>) =
        SpotifyColorLyrics("LINE_SYNCED", lines, 0, 0, 0, provider)

    private fun get(url: Uri.Builder): String? {
        val request = Request.Builder().url(url.build().toString()).header("User-Agent", AGENT).build()
        return http.newCall(request).execute().use {
            if (it.code >= 500 || it.code == 429) throw java.io.IOException("HTTP ${it.code}")
            if (it.isSuccessful) it.body?.string() else null
        }
    }

    private suspend fun unison(client: SpotifyWebClient?, track: SpotifyTrack): SpotifyColorLyrics? {
        fun query() = Uri.parse("https://unison.betterlyrics.org/lyrics").buildUpon()
        val isrc = client?.takeUnless { LocalMusic.isLocal(track.uri) }?.let {
            withTimeoutOrNull(3_000) { YtDownload.isrc(track.id, it) }
        }
        fun byIsrc() = isrc?.let { entry(get(query().appendQueryParameter("isrc", it)), track) }
        fun byName() = entry(
            get(
                query().appendQueryParameter("song", track.name).appendQueryParameter("artist", track.artist)
                    .apply { if (track.durationMs > 0) appendQueryParameter("duration", (track.durationMs / 1000).toString()) }
            ), track
        )
        return byIsrc() ?: byName()
    }

    private fun entry(body: String?, track: SpotifyTrack): SpotifyColorLyrics? {
        val data = JSONObject(body ?: return null).optJSONObject("data") ?: return null
        if (data.optInt("score") < 0) return null
        val text = data.optString("lyrics")
        val lines = when (data.optString("format").lowercase()) {
            "ttml" -> LyricsParsers.ttml(text)
            "lrc" -> LyricsParsers.lrc(text)
            else -> if (text.trimStart().startsWith("<")) LyricsParsers.ttml(text) else LyricsParsers.lrc(text)
        }
        if (LyricsParsers.level(lines, track.durationMs) == 0) return null
        return lyrics("Unison", lines.map { it.copy(credit = CREDIT) })
    }

    private fun lrclib(track: SpotifyTrack): SpotifyColorLyrics? {
        val url = Uri.parse("https://lrclib.net/api/search").buildUpon()
            .appendQueryParameter("track_name", track.name).appendQueryParameter("artist_name", track.artist)
        val results = JSONArray(get(url) ?: return null)
        val seconds = track.durationMs / 1000.0
        return (0 until results.length()).map { results.getJSONObject(it) }
            .filter { !it.isNull("lyricsfile") && (seconds <= 0 || abs(it.optDouble("duration") - seconds) <= 3) }
            .sortedBy { abs(it.optDouble("duration") - seconds) }
            .mapNotNull { runCatching { LyricsParsers.lyricsfile(it.getString("lyricsfile")) }.getOrNull() }
            .filter { LyricsParsers.level(it, track.durationMs) > 0 }
            .maxByOrNull { LyricsParsers.level(it, track.durationMs) }
            ?.let { lyrics("LRCLIB", it) }
    }

    private fun write(file: File, value: SpotifyColorLyrics) {
        runCatching {
            val lines = JSONArray()
            value.lines.forEach { line ->
                val parts = JSONArray()
                line.parts.forEach {
                    parts.put(JSONArray().put(it.startMs).put(it.durationMs).put(it.text).put(it.background))
                }
                lines.put(
                    JSONObject().put("t", line.startTimeMs).put("w", line.words).put("e", line.endTimeMs)
                        .put("p", parts).put("o", line.secondVoice).put("c", line.credit ?: "")
                )
            }
            file.writeText(JSONObject().put("by", value.providerDisplayName).put("lines", lines).toString())
        }
    }

    private fun read(file: File): SpotifyColorLyrics? = runCatching {
        val json = JSONObject(file.readText())
        val rows = json.getJSONArray("lines")
        val lines = (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            val saved = row.getJSONArray("p")
            val parts = (0 until saved.length()).map { j ->
                val p = saved.getJSONArray(j)
                LyricPart(p.getLong(0), p.getLong(1), p.getString(2), p.getBoolean(3))
            }
            SpotifyLyricLine(
                row.getLong("t"), row.getString("w"), row.getLong("e"), parts, row.getBoolean("o"),
                row.getString("c").ifEmpty { null }
            )
        }
        lyrics(json.getString("by"), lines)
    }.getOrNull()
}
