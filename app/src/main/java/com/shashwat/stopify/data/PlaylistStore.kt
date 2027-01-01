package com.shashwat.stopify.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Playlist simpanan, yang dihapus, dan urutannya. Di "stopify_prefs" agar ikut backup. */
object PlaylistStore {
    /** Pemilik untuk playlist yang di-love dari tab Discovery (isinya hanya link). */
    const val DISCOVERY = "Discovery"
    private const val SAVED = "saved_playlists_json"
    private const val HIDDEN = "hidden_playlists"
    private const val ORDER = "playlist_order"

    fun saved(prefs: SharedPreferences): List<SpotifyPlaylistSummary> = runCatching {
        val a = JSONArray(prefs.getString(SAVED, "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SpotifyPlaylistSummary(o.getString("id"), o.getString("uri"), o.getString("name"), o.optString("owner"),
                o.optString("cover").ifEmpty { null }, o.optInt("count"))
        }
    }.getOrDefault(emptyList())

    private fun write(prefs: SharedPreferences, list: List<SpotifyPlaylistSummary>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("uri", it.uri).put("name", it.name).put("owner", it.ownerName)
                .put("cover", it.coverUrl ?: "").put("count", it.trackCount))
        }
        prefs.edit().putString(SAVED, a.toString()).apply()
    }

    private fun hidden(prefs: SharedPreferences) = prefs.getStringSet(HIDDEN, emptySet()).orEmpty()

    fun save(prefs: SharedPreferences, playlist: SpotifyPlaylistSummary) {
        prefs.edit().putStringSet(HIDDEN, hidden(prefs) - playlist.id).apply()
        write(prefs, listOf(playlist) + saved(prefs).filter { it.id != playlist.id })
    }

    fun setCount(prefs: SharedPreferences, id: String, count: Int) =
        write(prefs, saved(prefs).map { if (it.id == id) it.copy(trackCount = count) else it })

    fun setCover(prefs: SharedPreferences, id: String, cover: String) {
        val list = saved(prefs)
        if (list.any { it.id == id && it.coverUrl != cover }) {
            write(prefs, list.map { if (it.id == id) it.copy(coverUrl = cover) else it })
        }
    }

    fun remove(prefs: SharedPreferences, id: String) = write(prefs, saved(prefs).filter { it.id != id })

    fun hide(prefs: SharedPreferences, id: String) {
        prefs.edit().putStringSet(HIDDEN, hidden(prefs) + id).apply()
        remove(prefs, id)
    }

    fun merge(prefs: SharedPreferences, online: List<SpotifyPlaylistSummary>): List<SpotifyPlaylistSummary> {
        val gone = hidden(prefs)
        val mine = saved(prefs)
        val discovery = mine.filter { it.ownerName == DISCOVERY }.associateBy { it.id }
        // Hanya playlist buatan aplikasi; dari akun Spotify cuma Discover Weekly.
        val own = online.filter {
            it.kind != LibraryKind.PLAYLIST || it.id.startsWith("local_") || it.uri.contains("local_") ||
                it.name.equals("Discover Weekly", true)
        }
        return (own + mine).distinctBy { it.id }.filter { it.id !in gone }.map { discovery[it.id] ?: it }
    }

    fun order(prefs: SharedPreferences): List<String> = runCatching {
        val a = JSONArray(prefs.getString(ORDER, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun saveOrder(prefs: SharedPreferences, ids: List<String>) =
        prefs.edit().putString(ORDER, JSONArray(ids).toString()).apply()

    /** Playlist baru (belum punya urutan) tampil paling atas. */
    fun sort(list: List<SpotifyPlaylistSummary>, order: List<String>) =
        if (order.isEmpty()) list else list.sortedBy { order.indexOf(it.id) }
}
