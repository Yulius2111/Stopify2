package com.shashwat.stopify.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Lyrics for any song: saved copy first, then Spotify, then the open LRCLIB database (lrclib.net). */
object LyricsFinder {
    /** One LRCLIB entry offered in the search sheet. */
    data class Match(val title: String, val artist: String, val seconds: Int, val synced: Boolean, val lyrics: SpotifyColorLyrics)

    fun suggestedQuery(track: SpotifyTrack): String =
        listOf(clean(track.name), track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty())
            .filter { it.isNotBlank() }.joinToString(" ")

    /** Free text search; throws when LRCLIB cannot be reached. */
    suspend fun search(query: String): List<Match> = withContext(Dispatchers.IO) {
        val url = Uri.parse("https://lrclib.net/api/search").buildUpon().appendQueryParameter("q", query).build().toString()
        val request = Request.Builder().url(url).header("User-Agent", "Stopify2 (personal player)").build()
        val body = http.newCall(request).execute().use {
            if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}")
            it.body?.string().orEmpty()
        }
        val results = JSONArray(body)
        (0 until results.length()).mapNotNull { i ->
            val o = results.getJSONObject(i)
            val found = pick(JSONArray().put(o), o.optDouble("duration", 0.0)) ?: return@mapNotNull null
            Match(o.optString("trackName"), o.optString("artistName"), o.optInt("duration"), found.syncType == "LINE_SYNCED", found)
        }
    }

    /** Remembers the chosen lyrics for this song. */
    fun save(context: Context, trackId: String, lyrics: SpotifyColorLyrics) {
        runCatching {
            val file = fileFor(context, trackId)
            write(file, lyrics)
            manual(file).createNewFile()
        }
    }

    /** Salinan per judul, supaya hasil unduhan (id-nya beda) ikut dapat waktunya. */
    fun saveHomemade(context: Context, track: SpotifyTrack, lyrics: SpotifyColorLyrics) {
        runCatching { remember(context, track) }
        runCatching {
            val name = "home~${track.durationMs / 1000}~${YtMatcher.coreTitle(track.name).take(60)}.json"
            write(File(fileFor(context, track.id).parentFile, name), lyrics)
        }
    }

    /** Lagu yang waktunya digeser sendiri juga masuk daftar "Unsynced manual". */
    fun markAdjusted(context: Context, track: SpotifyTrack) {
        runCatching { remember(context, track) }
    }

    private fun listFile(context: Context) = File(context.filesDir, "manual_tracks.json")

    private fun entries(context: Context): List<JSONObject> = runCatching {
        val array = JSONArray(listFile(context).readText())
        (0 until array.length()).map { array.getJSONObject(it) }
    }.getOrDefault(emptyList())

    private fun remember(context: Context, track: SpotifyTrack) {
        val entry = JSONObject().put("id", track.id).put("uri", track.uri).put("name", track.name)
            .put("artist", track.artist).put("album", track.album).put("cover", track.coverUrl.orEmpty())
            .put("ms", track.durationMs)
        listFile(context).writeText(JSONArray(listOf(entry) + entries(context).filter { it.optString("id") != track.id }).toString())
    }

    /** Lagu yang waktunya masih buatan sendiri, terbaru di atas. */
    fun manualTracks(context: Context): List<SpotifyTrack> = entries(context)
        .filter {
            val id = it.optString("id")
            context.getSharedPreferences("lyrics_offset", 0).getLong("o2:$id", 0L) != 0L ||
                read(fileFor(context, id))?.providerDisplayName == "Buatan sendiri"
        }
        .map {
            SpotifyTrack(
                it.optString("id"), it.optString("uri"), it.optString("name"), it.optString("artist"),
                it.optString("album"), it.optString("cover").ifEmpty { null }, it.optLong("ms")
            )
        }

    private fun homemade(context: Context, track: SpotifyTrack): SpotifyColorLyrics? {
        val title = " ${YtMatcher.normalize(clean(track.name))} "
        val file = fileFor(context, track.id).parentFile?.listFiles()?.firstOrNull {
            val part = it.name.removeSuffix(".json").split("~")
            part.size == 3 && part[0] == "home" && title.contains(" ${part[2]} ") &&
                abs((part[1].toLongOrNull() ?: 0L) - track.durationMs / 1000) <= 8
        } ?: return null
        return read(file)
    }

    private fun fileFor(context: Context, trackId: String) =
        File(File(context.filesDir, "lyrics").apply { mkdirs() }, trackId.replace('/', '_') + ".json")

    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()

    suspend fun find(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): SpotifyColorLyrics? =
        withContext(Dispatchers.IO) {
            val saved = fileFor(context, track.id)
            val cached = read(saved)
            if (LocalMusic.isLocal(track.uri) && !manual(saved).exists()) {
                homemade(context, track)?.let { return@withContext it }
            }
            // Pilihan manual dan lirik yang sudah bergerak langsung dipakai.
            if (cached != null && (cached.syncType != "UNSYNCED" || manual(saved).exists())) return@withContext cached
            val spotify = if (client != null && !LocalMusic.isLocal(track.uri)) {
                client.fetchColorLyrics(track.id, track.coverUrl).getOrNull()?.takeIf { it.lines.isNotEmpty() }
            } else null
            // 1. Spotify (Musixmatch) yang sinkron, 2. LRCLIB yang sinkron, 3. teks biasa.
            val found = if (spotify != null && spotify.syncType != "UNSYNCED") spotify else {
                val other = fromLrcLib(track)
                if (other != null && other.syncType != "UNSYNCED") other else cached ?: spotify ?: other
            }
            found?.also { runCatching { write(saved, it) } }
        }

    private fun manual(file: File) = File(file.path + ".manual")

    /** File names such as "YTDown.com_YouTube_Katy-Perry-Roar_Media_abc" are not song titles. */
    private fun clean(text: String): String = text
        .replace(Regex("(?i)^YTDown(\\.com)?_YouTube_"), "")
        .replace(Regex("(?i)_Media_.*$|\\.(mp3|m4a|flac|wav|ogg)$"), "")
        .replace(Regex("(?i)[(\\[][^)\\]]*(official|video|audio|lyric|lirik)[^)\\]]*[)\\]]"), "")
        .replace('_', ' ')
        .let { if (' ' in it) it else it.replace('-', ' ') }
        .trim()

    private fun fromLrcLib(track: SpotifyTrack): SpotifyColorLyrics? {
        val title = clean(track.name)
        val artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty()
        // Local files often carry "Artist - Title" in the title and a folder or channel as artist.
        val attempts = buildList {
            if (artist.isNotBlank() && " - " !in title) add(listOf("track_name" to title, "artist_name" to artist))
            add(listOf("q" to title.replace(" - ", " ")))
        }
        for (params in attempts) {
            try {
                val url = Uri.parse("https://lrclib.net/api/search").buildUpon()
                    .apply { params.forEach { appendQueryParameter(it.first, it.second) } }.build().toString()
                val request = Request.Builder().url(url).header("User-Agent", "Stopify2 (personal player)").build()
                val body = http.newCall(request).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: continue
                pick(JSONArray(body), track.durationMs / 1000.0)?.let { return it }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun pick(results: JSONArray, seconds: Double): SpotifyColorLyrics? {
        val all = (0 until results.length()).map { results.getJSONObject(it) }
        fun gap(o: JSONObject) = if (seconds > 0) abs(o.optDouble("duration", 0.0) - seconds) else 0.0
        fun text(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

        // Timed lyrics only when the length matches, otherwise the highlight would drift.
        val timed = all.filter { text(it, "syncedLyrics").isNotBlank() && gap(it) <= 8 }.minByOrNull { gap(it) }
        if (timed != null) {
            val stamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)\](.*)""")
            val lines = text(timed, "syncedLyrics").lines().mapNotNull { row ->
                stamp.find(row)?.destructured?.let { (m, s, words) ->
                    SpotifyLyricLine(m.toLong() * 60_000 + (s.toDouble() * 1000).toLong(), words.trim())
                }
            }
            if (lines.isNotEmpty()) return lyrics("LINE_SYNCED", lines)
        }
        val plain = all.filter { text(it, "plainLyrics").isNotBlank() }.minByOrNull { gap(it) } ?: return null
        return lyrics("UNSYNCED", text(plain, "plainLyrics").lines().map { SpotifyLyricLine(0L, it.trim()) })
    }

    private fun lyrics(type: String, lines: List<SpotifyLyricLine>) =
        SpotifyColorLyrics(type, lines, 0xFF3D2A2A.toInt(), -1, -1, "LRCLIB")

    private fun write(file: File, value: SpotifyColorLyrics) {
        val lines = JSONArray()
        value.lines.forEach { lines.put(JSONObject().put("t", it.startTimeMs).put("w", it.words)) }
        file.writeText(
            JSONObject().put("type", value.syncType).put("bg", value.backgroundColor)
                .put("by", value.providerDisplayName).put("lines", lines).toString()
        )
    }

    private fun read(file: File): SpotifyColorLyrics? = runCatching {
        val json = JSONObject(file.readText())
        val rows = json.getJSONArray("lines")
        val lines = (0 until rows.length()).map { rows.getJSONObject(it).let { r -> SpotifyLyricLine(r.getLong("t"), r.getString("w")) } }
        SpotifyColorLyrics(json.getString("type"), lines, json.getInt("bg"), -1, -1, json.getString("by"))
    }.getOrNull()
}
