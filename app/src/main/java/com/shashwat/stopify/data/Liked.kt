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

    /** true sesudah lagu lama dari Spotify disalin: Liked Songs sepenuhnya milik aplikasi. */
    const val OWN = "liked_own"

    /** Application context, diisi saat aplikasi mulai. */
    var app: Context? = null

    /** Love dari notifikasi saat layar utama tidak ada: simpan juga data lagunya. */
    fun add(context: Context, track: SpotifyTrack) {
        val meta = json(context, META).put(
            track.id, JSONObject().put("id", track.id).put("uri", track.uri).put("name", track.name)
                .put("artist", track.artist).put("album", track.album).put("coverUrl", track.coverUrl.orEmpty())
                .put("durationMs", track.durationMs).put("at", System.currentTimeMillis())
        )
        prefs(context).edit().putString(META, meta.toString()).putStringSet(SET, ids(context) + track.id).apply()
    }

    /** Daftar Liked Songs milik aplikasi: yang terbaru di-love di atas, urutannya sama di semua perangkat. */
    fun songs(context: Context): List<SpotifyTrack> {
        val meta = json(context, META)
        val states = json(context, "lb_likes")
        fun at(t: SpotifyTrack): Long {
            val synced = key(context, t)?.let { states.optJSONObject(it)?.optLong("at") } ?: 0L
            return if (synced > 0L) synced else meta.optJSONObject(t.id)?.optLong("at") ?: 0L
        }
        return entries(context).map { it to at(it) }
            .sortedWith(compareByDescending<Pair<SpotifyTrack, Long>> { it.second }
                .thenBy { it.first.name.lowercase() }.thenBy { it.first.id })
            .map { it.first }
            // Lagu yang sama hanya tampil sekali; versi Spotify didahulukan.
            .groupBy { mergeKey(context, it) ?: it.id }.values
            .map { same -> same.firstOrNull { it.uri.startsWith("spotify:") } ?: same.first() }
    }

    private fun mergeKey(context: Context, track: SpotifyTrack): String? {
        val named = SongKey.tidy(SongDb.dress(context, track))
        return if (named.name.isBlank()) null else ListenBrainz.key(named.name, named.artist)
    }

    /** Entri tanpa ID Spotify diganti ID yang ketemu. Nama dan waktu love tetap. */
    fun upgrade(context: Context, old: SpotifyTrack, found: SpotifyTrack) {
        val all = ids(context)
        if (old.id !in all) return
        val meta = json(context, META)
        val entry = meta.optJSONObject(old.id) ?: JSONObject().put("name", old.name)
            .put("artist", old.artist).put("at", System.currentTimeMillis())
        entry.put("id", found.id).put("uri", found.uri).put("album", found.album)
            .put("coverUrl", found.coverUrl ?: old.coverUrl.orEmpty()).put("durationMs", found.durationMs)
        meta.put(found.id, entry)
        prefs(context).edit().putString(META, meta.toString()).putStringSet(SET, all - old.id + found.id).apply()
    }

    /** Sekali saja: salin lagu dari Spotify ke catatan aplikasi. */
    fun adopt(context: android.content.SharedPreferences, tracks: List<SpotifyTrack>) {
        val meta = runCatching { JSONObject(context.getString(META, "{}").orEmpty()) }.getOrDefault(JSONObject())
        tracks.forEach {
            if (!meta.has(it.id)) meta.put(
                it.id, JSONObject().put("id", it.id).put("uri", it.uri).put("name", it.name)
                    .put("artist", it.artist).put("album", it.album).put("coverUrl", it.coverUrl.orEmpty())
                    .put("durationMs", it.durationMs).put("at", 1L)
            )
        }
        context.edit().putString(META, meta.toString()).putBoolean(OWN, true).apply()
    }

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
        val merged = mergeKey(context, track)
        val same = entries(context).filter {
            (wanted != null && key(context, it) == wanted) || (merged != null && mergeKey(context, it) == merged)
        }
        return (listOf(track) + same).distinctBy { it.id }
    }
}
