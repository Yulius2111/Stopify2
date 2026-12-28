package com.shashwat.stopify.player

import android.content.Context
import com.shashwat.stopify.data.SpotifyTrack
import org.json.JSONObject

/** Lagu dan posisi terakhir, supaya bisa dilanjutkan setelah aplikasi ditutup atau force close. */
object LastPlayed {
    private fun prefs(context: Context) = context.getSharedPreferences("stopify_last", Context.MODE_PRIVATE)

    fun save(context: Context, t: SpotifyTrack, positionMs: Long, now: Boolean = false) {
        val json = JSONObject()
            .put("id", t.id).put("uri", t.uri).put("name", t.name)
            .put("artist", t.artist).put("album", t.album)
            .put("cover", t.coverUrl ?: "").put("dur", t.durationMs)
            .put("albumUri", t.albumUri ?: "").put("artistUri", t.artistUri ?: "")
        val edit = prefs(context).edit().putString("track", json.toString()).putLong("pos", positionMs)
        // now = ditulis saat itu juga, dipakai tepat sebelum proses dimatikan.
        if (now) edit.commit() else edit.apply()
    }

    fun track(context: Context): SpotifyTrack? = runCatching {
        val o = JSONObject(prefs(context).getString("track", null) ?: error("kosong"))
        SpotifyTrack(
            id = o.getString("id"), uri = o.getString("uri"), name = o.optString("name"),
            artist = o.optString("artist"), album = o.optString("album"),
            coverUrl = o.optString("cover").ifEmpty { null }, durationMs = o.optLong("dur"),
            albumUri = o.optString("albumUri").ifEmpty { null },
            artistUri = o.optString("artistUri").ifEmpty { null }
        )
    }.getOrNull()

    /** 0 kalau lagunya beda atau sudah di ujung. */
    fun position(context: Context, trackId: String): Long {
        val t = track(context) ?: return 0L
        if (t.id != trackId) return 0L
        val pos = prefs(context).getLong("pos", 0L)
        return if (t.durationMs > 0 && pos >= t.durationMs - 3_000L) 0L else pos
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()
}
