package com.shashwat.stopify.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** Suara YouTube yang jadi default per lagu. Di "stopify_prefs" agar ikut backup. */
object YtDefault {
    data class Saved(val id: String, val title: String, val channel: String) {
        val thumbnail get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    }

    /** Naik tiap kali default berubah, supaya labelnya ikut digambar ulang. */
    var version by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    fun get(context: Context, trackId: String): Saved? = runCatching {
        val o = JSONObject(prefs(context).getString("yt_default_$trackId", null) ?: return@runCatching null)
        Saved(o.getString("id"), o.optString("title"), o.optString("channel"))
    }.getOrNull()

    fun save(context: Context, trackId: String, saved: Saved) {
        val o = JSONObject().put("id", saved.id).put("title", saved.title).put("channel", saved.channel)
        prefs(context).edit().putString("yt_default_$trackId", o.toString()).apply()
        version++
    }

    /** Asal video untuk label: true = ketemu pencarian otomatis (YouTube1), selain itu link / pilihan (YouTube2). */
    fun setAuto(context: Context, videoId: String, auto: Boolean) {
        prefs(context).edit().apply { if (auto) putBoolean("yt_auto_$videoId", true) else remove("yt_auto_$videoId") }.apply()
    }

    fun isAuto(context: Context, videoId: String): Boolean = prefs(context).getBoolean("yt_auto_$videoId", false)

    /** Link sementara dari cadangan otomatis: dipakai hanya setelah Spotify gagal. Bukan default. */
    fun temp(context: Context, trackId: String): String? = prefs(context).getString("yt_temp_$trackId", null)

    fun saveTemp(context: Context, trackId: String, videoId: String) {
        prefs(context).edit().putString("yt_temp_$trackId", videoId).apply()
    }

    fun clearTemp(context: Context, trackId: String) {
        prefs(context).edit().remove("yt_temp_$trackId").apply()
    }

    fun clear(context: Context, trackId: String) {
        prefs(context).edit().remove("yt_default_$trackId").apply()
        version++
    }

    /** Tiga pilihan: default sekarang di depan, lalu hasil yang durasinya paling dekat. */
    suspend fun options(context: Context, track: SpotifyTrack): List<Saved> {
        val current = get(context, track.id)
        val found = VideoPick.searchAudio(track).map { Saved(it.id, it.title, it.channel) }
        return (listOfNotNull(current) + found).distinctBy { it.id }.take(3)
    }
}

/** Playlist asal lagu yang diputar, dan lagu yang dihapus paksa darinya. */
object PlaylistRemoval {
    var version by mutableIntStateOf(0)
        private set

    private fun key(playlistUri: String) = "removed_tracks_" + playlistUri.substringAfterLast(":")

    fun isLiked(playlistUri: String) =
        playlistUri.contains("library:tracks") || playlistUri.contains("collection/tracks") || playlistUri == "liked_songs"

    fun playingFrom(prefs: SharedPreferences, playlistUri: String, name: String, tracks: List<SpotifyTrack>) {
        prefs.edit()
            .putString("play_from_uri", playlistUri)
            .putString("play_from_name", name)
            .putStringSet("play_from_tracks", tracks.map { it.uri }.toSet())
            .apply()
    }

    /** (uri, nama) playlist asal lagu ini, atau null kalau tidak diputar dari playlist. */
    fun sourceOf(prefs: SharedPreferences, trackUri: String): Pair<String, String>? {
        val uri = prefs.getString("play_from_uri", null) ?: return null
        if (prefs.getStringSet("play_from_tracks", null)?.contains(trackUri) != true) return null
        return uri to prefs.getString("play_from_name", "").orEmpty()
    }

    private fun removed(prefs: SharedPreferences, playlistUri: String) =
        prefs.getStringSet(key(playlistUri), emptySet()).orEmpty()

    fun hide(prefs: SharedPreferences, playlistUri: String, trackUri: String) {
        prefs.edit().putStringSet(key(playlistUri), removed(prefs, playlistUri) + trackUri).apply()
        version++
    }

    /** Dipanggil kalau lagunya sengaja ditambahkan lagi. */
    fun unhide(prefs: SharedPreferences, playlistUri: String, trackUri: String) {
        val old = removed(prefs, playlistUri)
        if (trackUri in old) prefs.edit().putStringSet(key(playlistUri), old - trackUri).apply()
    }

    fun filter(prefs: SharedPreferences?, playlistUri: String, details: SpotifyPlaylistDetails): SpotifyPlaylistDetails {
        val gone = if (prefs == null || isLiked(playlistUri)) emptySet() else removed(prefs, playlistUri)
        if (gone.isEmpty()) return details
        val kept = details.tracks.filter { it.uri !in gone }
        return details.copy(tracks = kept, trackCount = (details.trackCount - (details.tracks.size - kept.size)).coerceAtLeast(0))
    }
}
