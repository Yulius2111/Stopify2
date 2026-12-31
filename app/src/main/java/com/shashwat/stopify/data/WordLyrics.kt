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
 * (Lyrics+, lalu Unison, terakhir KuGou), baru per baris.
 */
object WordLyrics {
    private const val AGENT = "Stopify2 (personal player)"
    private const val CREDIT = "Lyrics from Unison (unison.boidu.dev)"
    private val http = OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS).build()


    /**
     * Yang sudah per kata langsung dipakai. Selain itu dicari lagi setiap kali dimuat.
     */
    suspend fun find(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): SpotifyColorLyrics? =
        withContext(Dispatchers.IO) {
            val folder = File(context.filesDir, "wordlyrics").apply { mkdirs() }
            val name = track.id.replace('/', '_')
            val file = File(folder, "$name.v2.json")
            val none = File(folder, "$name.v4.none")
            val saved = read(file)
            // Per kata selalu diutamakan, dari pintu mana pun lagu ini pernah ditemukan.
            if (saved != null && level(saved, track) == 2) {
                share(folder, track, saved)
                return@withContext saved
            }
            SongKey.existing(folder, track)?.let { read(it) }?.takeIf { level(it, track) == 2 }?.let {
                write(file, it)
                return@withContext it
            }
            // Belum per kata: dicari lagi (Lyrics+ dulu) setiap lagu dimuat atau diputar ulang.
            val found = runCatching { search(context, client, track, file, none, true) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            found ?: saved ?: read(File(folder, "$name.json"))
        }

    private suspend fun search(
        context: Context, client: SpotifyWebClient?, track: SpotifyTrack, file: File, none: File, fresh: Boolean
    ): SpotifyColorLyrics? = coroutineScope {
        val tidy = SongKey.tidy(track)
        val folder = file.parentFile!!
        val plus = LyricsPlus.find(context, tidy, track.durationMs, fresh)
        if (plus != null && level(plus, track) == 2) {
            write(file, plus)
            share(folder, track, plus)
            return@coroutineScope plus
        }
        val unison = runCatching { unison(client, tidy) }
        // KuGou hanya ditanya kalau belum ada yang per kata.
        val kugou = if (unison.getOrNull()?.let { level(it, track) } == 2) null else runCatching { KuGou.find(tidy) }
        // Kalau levelnya sama, urutannya Lyrics+, Unison, KuGou.
        val best = listOfNotNull(plus, unison.getOrNull(), kugou?.getOrNull())
            .filter { level(it, track) > 0 }.maxByOrNull { level(it, track) }
        if (best != null) {
            write(file, best)
            if (level(best, track) == 2) share(folder, track, best)
        } else if (unison.isSuccess && kugou?.isSuccess != false) {
            // Server menjawab tapi tidak ada: catat tanggalnya. Gagal karena internet tidak dicatat.
            if (file.exists()) file.setLastModified(System.currentTimeMillis()) else none.writeText("")
        }
        best
    }

    /** Semua sumber untuk daftar manual. Ditanya bersamaan; tiap hasil langsung dikirim ke [onFound]. */
    suspend fun allOptions(
        context: Context, client: SpotifyWebClient?, track: SpotifyTrack, fresh: Boolean, onFound: (SpotifyColorLyrics) -> Unit
    ) = coroutineScope<Unit> {
        val tidy = SongKey.tidy(track)
        fun ask(source: suspend () -> SpotifyColorLyrics?) = launch {
            val found = try {
                withTimeoutOrNull(20_000) { source() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (found != null && found.lines.any { it.words.isNotBlank() }) onFound(found)
        }
        ask { LyricsPlus.find(context, tidy, track.durationMs, fresh) }
        ask { withContext(Dispatchers.IO) { unison(client, tidy) } }
        ask { KuGou.find(tidy) }
        ask { withContext(Dispatchers.IO) { lrclib(tidy) } }
        // Lewat Spotify; penyedianya biasanya Musixmatch.
        ask {
            if (client == null || LocalMusic.isLocal(track.uri)) null
            else client.fetchColorLyrics(track.id, track.coverUrl).getOrNull()?.let {
                it.copy(providerDisplayName = "Spotify (${it.providerDisplayName})")
            }
        }
        ask {
            withContext(Dispatchers.IO) {
                YtmLyrics.find(LyricsFinder.clean(tidy.name), tidy.artist, track.durationMs / 1000)
                    ?.let { YtmLyrics.text(it.videoId) }?.let { YtmLyrics.lyrics(it) }
            }
        }
    }

    private fun scanFolder(context: Context, trackId: String) =
        File(context.filesDir, "wordlyrics/scan/" + trackId.replace('/', '_'))

    /** Hasil scan terakhir; null = lagu ini belum pernah selesai di-scan. */
    fun readScan(context: Context, trackId: String): List<SpotifyColorLyrics>? {
        val folder = scanFolder(context, trackId)
        if (!File(folder, "done").exists()) return null
        return folder.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { read(it, picked = true) }
    }

    fun saveScan(context: Context, trackId: String, found: List<SpotifyColorLyrics>) {
        runCatching {
            val folder = scanFolder(context, trackId).apply { deleteRecursively(); mkdirs() }
            found.forEachIndexed { i, lyrics -> write(File(folder, "$i.json"), lyrics) }
            // Kalau kosong (mis. tidak ada internet), lain kali di-scan lagi.
            if (found.isNotEmpty()) File(folder, "done").createNewFile()
        }
    }

    /** LRCLIB: LRC per baris kalau ada, kalau tidak teks biasa. */
    internal fun lrclib(track: SpotifyTrack): SpotifyColorLyrics? {
        val body = get(
            Uri.parse("https://lrclib.net/api/search").buildUpon()
                .appendQueryParameter("track_name", LyricsFinder.clean(track.name))
                .appendQueryParameter("artist_name", track.artist.substringBefore(',').trim())
        ) ?: return null
        val array = JSONArray(body)
        val seconds = track.durationMs / 1000
        val hits = (0 until array.length()).map { array.getJSONObject(it) }
            .filter { seconds <= 0 || abs(it.optLong("duration") - seconds) <= 5 }
        fun field(row: JSONObject, key: String) = if (row.isNull(key)) "" else row.optString(key)
        val synced = hits.firstNotNullOfOrNull { field(it, "syncedLyrics").ifBlank { null } }
        if (synced != null) return lyrics("LRCLIB", LyricsParsers.lrc(synced))
        val plain = hits.firstNotNullOfOrNull { field(it, "plainLyrics").ifBlank { null } } ?: return null
        return SpotifyColorLyrics("UNSYNCED", plain.lines().map { SpotifyLyricLine(0L, it.trim()) }, 0, 0, 0, "LRCLIB")
    }

    private fun share(folder: File, track: SpotifyTrack, lyrics: SpotifyColorLyrics) {
        SongKey.target(folder, track)?.let { if (!it.exists()) write(it, lyrics) }
    }

    private fun pickFile(context: Context, trackId: String) =
        File(File(context.filesDir, "wordlyrics").apply { mkdirs() }, trackId.replace('/', '_') + ".pick.json")

    /** Sumber yang dipilih sendiri, disimpan supaya bisa dipakai offline. */
    fun savePick(context: Context, trackId: String, lyrics: SpotifyColorLyrics) = write(pickFile(context, trackId), lyrics)

    fun readPick(context: Context, trackId: String): SpotifyColorLyrics? = read(pickFile(context, trackId), picked = true)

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
            file.writeText(JSONObject().put("by", value.providerDisplayName).put("type", value.syncType).put("lines", lines).toString())
        }
    }

    private fun read(file: File, picked: Boolean = false): SpotifyColorLyrics? = runCatching {
        val json = JSONObject(file.readText())
        val rows = json.getJSONArray("lines")
        if (!picked && json.getString("by") == "LRCLIB") return null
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
        lyrics(json.getString("by"), lines).copy(syncType = json.optString("type", "LINE_SYNCED"))
    }.getOrNull()
}
