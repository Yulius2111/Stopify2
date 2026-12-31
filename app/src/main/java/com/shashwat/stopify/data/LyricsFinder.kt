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

/** Lyrics for any song: saved copy first, then Spotify, then YouTube Music (plain text). */
object LyricsFinder {
    /** One YouTube Music song offered in the search sheet. */
    data class Match(val videoId: String, val title: String, val artist: String, val seconds: Int)

    fun suggestedQuery(track: SpotifyTrack): String =
        listOf(clean(track.name), track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty())
            .filter { it.isNotBlank() }.joinToString(" ")

    /** Free text search; throws when YouTube Music cannot be reached. */
    suspend fun search(query: String): List<Match> = withContext(Dispatchers.IO) {
        YtmLyrics.search(query).map { Match(it.videoId, it.title, it.artist, it.seconds) }
    }

    suspend fun load(match: Match): SpotifyColorLyrics? = withContext(Dispatchers.IO) {
        YtmLyrics.text(match.videoId)?.let { YtmLyrics.lyrics(it) }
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

    suspend fun find(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): SpotifyColorLyrics? =
        withContext(Dispatchers.IO) {
            val saved = fileFor(context, track.id)
            val cached = read(saved)
            if (LocalMusic.isLocal(track.uri) && !manual(saved).exists()) {
                homemade(context, track)?.let { return@withContext it }
            }
            // Pilihan manual dan lirik yang sudah bergerak langsung dipakai.
            if (cached != null && (cached.syncType != "UNSYNCED" || manual(saved).exists())) return@withContext cached
            // Lirik sinkron yang sudah ketemu lewat pintu lain (YouTube / Spotify / Liked) dipakai juga.
            val shared = File(context.filesDir, "lyrics")
            SongKey.existing(shared, track)?.let { read(it) }?.takeIf { it.syncType != "UNSYNCED" }?.let {
                write(saved, it)
                return@withContext it
            }
            val spotify = if (client != null && !LocalMusic.isLocal(track.uri)) {
                client.fetchColorLyrics(track.id, track.coverUrl).getOrNull()?.takeIf { it.lines.isNotEmpty() }
            } else null
            // 1. Spotify sinkron, 2. KuGou per kalimat, 3. LRCLIB sinkron, 4. teks tersimpan / Spotify / LRCLIB,
            // 5. teks YouTube Music paling akhir.
            val youtube = "YouTube Music"
            val found = spotify?.takeIf { it.syncType != "UNSYNCED" }
                ?: runCatching { KuGou.find(SongKey.tidy(track))?.let { KuGou.perLine(it) } }.getOrNull()
                ?: run {
                    val lrclib = runCatching { WordLyrics.lrclib(SongKey.tidy(track)) }.getOrNull()
                    lrclib?.takeIf { it.syncType != "UNSYNCED" }
                        ?: cached?.takeIf { it.providerDisplayName != youtube }
                        ?: spotify
                        ?: lrclib
                        ?: cached
                        ?: fromYtm(track)
                }
            found?.also {
                runCatching { write(saved, it) }
                if (it.syncType != "UNSYNCED") runCatching { SongKey.target(shared, track)?.let { f -> write(f, it) } }
            }
        }

    private fun manual(file: File) = File(file.path + ".manual")

    /** File names such as "YTDown.com_YouTube_Katy-Perry-Roar_Media_abc" are not song titles. */
    internal fun clean(text: String): String = text
        .replace(Regex("(?i)^YTDown(\\.com)?_YouTube_"), "")
        .replace(Regex("(?i)_Media_.*$|\\.(mp3|m4a|flac|wav|ogg)$"), "")
        .replace(Regex("(?i)[(\\[][^)\\]]*(official|video|audio|lyric|lirik)[^)\\]]*[)\\]]"), "")
        .replace('_', ' ')
        .let { if (' ' in it) it else it.replace('-', ' ') }
        .trim()

    private fun fromYtm(track: SpotifyTrack): SpotifyColorLyrics? = runCatching {
        val artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty()
        val hit = YtmLyrics.find(clean(track.name), artist, track.durationMs / 1000)
        hit?.let { YtmLyrics.text(it.videoId) }?.let { YtmLyrics.lyrics(it) }
    }.getOrNull()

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
