package com.shashwat.stopify.data

import android.content.Context
import org.json.JSONObject

/**
 * Satu aturan untuk semua tombol love: lagu yang sama (judul + artis) dianggap sudah liked,
 * walaupun id-nya beda (file HP, Spotify, unduhan, album lain).
 */
object Liked {
    const val SET = "favorite_tracks_set"
    private const val META = "favorite_tracks_meta"
    const val NAMES = "liked_names" // nama lagu liked yang datang dari Spotify (tidak ada di META)

    /** Perubahan pada kunci-kunci ini berarti status love perlu dibaca ulang. */
    fun affects(prefKey: String?) = prefKey == SET || prefKey == META || prefKey == NAMES

    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    private fun json(context: Context, key: String) =
        runCatching { JSONObject(prefs(context).getString(key, "{}").orEmpty()) }.getOrDefault(JSONObject())

    fun ids(context: Context): Set<String> = prefs(context).getStringSet(SET, emptySet())?.toSet().orEmpty()

    /** Penanda lagu; null kalau judulnya kosong. */
    fun key(context: Context, track: SpotifyTrack): String? {
        val named = SongDb.dress(context, track)
        return if (named.name.isBlank()) null else ListenBrainz.key(named.name, named.artist)
    }

    private fun entries(context: Context): List<SpotifyTrack> {
        val meta = json(context, META)
        val names = json(context, NAMES)
        return ids(context).mapNotNull { id ->
            val o = meta.optJSONObject(id) ?: names.optJSONObject(id) ?: return@mapNotNull null
            SpotifyTrack(
                id = id, uri = o.optString("uri", "spotify:track:$id"), name = o.optString("name"),
                artist = o.optString("artist"), album = o.optString("album"),
                coverUrl = o.optString("coverUrl").ifEmpty { null }, durationMs = o.optLong("durationMs")
            )
        }
    }

    fun keys(context: Context): Set<String> = entries(context).mapNotNull { key(context, it) }.toSet()

    fun isLiked(context: Context, track: SpotifyTrack): Boolean =
        track.id in ids(context) || key(context, track)?.let { it in keys(context) } == true

    /** Semua entri liked untuk lagu ini (termasuk [track] sendiri), untuk dihapus sekaligus. */
    fun variants(context: Context, track: SpotifyTrack): List<SpotifyTrack> {
        val wanted = key(context, track)
        val same = entries(context).filter { wanted != null && key(context, it) == wanted }
        return (listOf(track) + same).distinctBy { it.id }
    }
}
