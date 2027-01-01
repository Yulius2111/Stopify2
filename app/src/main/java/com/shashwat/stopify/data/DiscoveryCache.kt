package com.shashwat.stopify.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Isi playlist Discovery disimpan di HP; diambil ulang saat dibuka kalau sudah lewat seminggu. */
object DiscoveryCache {
    private const val WEEK = 7L * 24 * 60 * 60 * 1000
    var dir: File? = null

    private fun file(id: String) = dir?.let { File(it, "$id.json") }

    fun find(prefs: SharedPreferences?, uri: String): SpotifyPlaylistSummary? = prefs?.let { p ->
        val id = uri.substringAfterLast(':')
        PlaylistStore.saved(p).firstOrNull { it.id == id && it.ownerName == PlaylistStore.DISCOVERY }
    }

    private fun read(id: String): Pair<Long, List<SpotifyTrack>>? = runCatching {
        val o = JSONObject(file(id)!!.readText())
        val a = o.getJSONArray("tracks")
        o.getLong("at") to (0 until a.length()).map { i ->
            val t = a.getJSONObject(i)
            SpotifyTrack(
                id = t.getString("id"), uri = t.getString("uri"), name = t.getString("name"),
                artist = t.optString("artist"), album = t.optString("album"),
                coverUrl = t.optString("cover").ifEmpty { null }, durationMs = t.optLong("duration")
            )
        }
    }.getOrNull()

    private fun write(id: String, at: Long, tracks: List<SpotifyTrack>) {
        runCatching {
            val a = JSONArray()
            tracks.forEach {
                a.put(JSONObject().put("id", it.id).put("uri", it.uri).put("name", it.name).put("artist", it.artist)
                    .put("album", it.album).put("cover", it.coverUrl ?: "").put("duration", it.durationMs))
            }
            dir?.mkdirs()
            file(id)?.writeText(JSONObject().put("at", at).put("tracks", a).toString())
        }
    }

    fun delete(id: String) { file(id)?.delete() }

    /** [page] = daftar yang tampil di web, dipakai kalau pengambilan lengkap gagal. */
    suspend fun tracks(
        client: SpotifyWebClient, prefs: SharedPreferences, playlist: SpotifyPlaylistSummary,
        page: List<SpotifyTrack> = emptyList()
    ): List<SpotifyTrack> {
        val old = read(playlist.id)
        val now = System.currentTimeMillis()
        if (old != null && old.second.isNotEmpty() && now - old.first < WEEK) {
            old.second.firstNotNullOfOrNull { it.coverUrl }?.let { PlaylistStore.setCover(prefs, playlist.id, it) }
            return old.second
        }
        val fresh = if (playlist.uri.contains(":artist:")) {
            client.fetchArtistTopTracks(playlist.uri, playlist.name).getOrDefault(emptyList())
        } else client.fetchPlaylistTracks(playlist.uri).getOrDefault(emptyList())
        val result = fresh.ifEmpty { old?.second.orEmpty().ifEmpty { page } }
        if (result.isNotEmpty()) {
            // Hanya hasil lengkap yang dianggap baru; yang lain dicoba lagi saat dibuka berikutnya.
            write(playlist.id, if (fresh.isNotEmpty()) now else 0L, result)
            PlaylistStore.setCount(prefs, playlist.id, result.size)
            result.firstNotNullOfOrNull { it.coverUrl }?.let { PlaylistStore.setCover(prefs, playlist.id, it) }
        }
        return result
    }
}
