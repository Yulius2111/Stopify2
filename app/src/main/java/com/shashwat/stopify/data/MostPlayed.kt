package com.shashwat.stopify.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** Playlist permanen "Most played": 1 poin tiap lagu didengar lebih dari setengah durasinya. */
object MostPlayed {
    private const val KEY = "most_played"
    private const val MAX = 100

    /** Naik tiap ada poin baru, supaya layar yang terbuka ikut berubah. */
    var revision by mutableIntStateOf(0)
        private set

    private var playing: String? = null
    private var listenedMs = 0L
    private var counted = false

    /** Lagu dimulai dari awal lagi: hitungan dengarnya diulang. */
    fun restart() {
        playing = null
        listenedMs = 0L
        counted = false
    }

    /** Dipanggil pemutar tiap detik selama lagu berjalan. */
    fun tick(context: Context, track: SpotifyTrack, durationMs: Long, stepMs: Long) {
        if (playing != track.uri) {
            restart()
            playing = track.uri
        }
        listenedMs += stepMs
        if (!counted && durationMs > 0 && listenedMs * 2 > durationMs) {
            counted = true
            add(context, track)
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    private fun read(context: Context) =
        runCatching { JSONObject(prefs(context).getString(KEY, "{}").orEmpty()) }.getOrDefault(JSONObject())

    private fun add(context: Context, track: SpotifyTrack) {
        val all = read(context)
        val points = all.optJSONObject(track.uri)?.optInt("points") ?: 0
        all.put(
            track.uri,
            JSONObject()
                .put("points", points + 1)
                .put("last", System.currentTimeMillis())
                .put("id", track.id)
                .put("name", track.name)
                .put("artist", track.artist)
                .put("album", track.album)
                .put("cover", track.coverUrl.orEmpty())
                .put("duration", track.durationMs)
        )
        prefs(context).edit().putString(KEY, all.toString()).apply()
        revision++
    }

    /** 100 lagu teratas, poin terbanyak dulu (seri: yang terakhir diputar di atas). */
    fun top(context: Context): List<SpotifyTrack> {
        val all = read(context)
        return all.keys().asSequence()
            .map { it to all.getJSONObject(it) }
            .sortedWith(
                compareByDescending<Pair<String, JSONObject>> { it.second.optInt("points") }
                    .thenByDescending { it.second.optLong("last") }
            )
            .take(MAX)
            .map { (uri, e) ->
                SpotifyTrack(
                    id = e.optString("id"),
                    uri = uri,
                    name = e.optString("name"),
                    artist = e.optString("artist"),
                    album = e.optString("album"),
                    coverUrl = e.optString("cover").ifEmpty { null },
                    durationMs = e.optLong("duration")
                )
            }
            .toList()
    }
}
