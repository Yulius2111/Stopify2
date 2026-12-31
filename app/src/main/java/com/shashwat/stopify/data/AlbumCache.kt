package com.shashwat.stopify.data

import com.shashwat.stopify.data.model.SpotifyAlbumDetails

/** Album yang sudah pernah dibuka disimpan di RAM, plus judul/cover dari web untuk tampilan seketika. */
object AlbumCache {
    private val full = object : LinkedHashMap<String, SpotifyAlbumDetails>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SpotifyAlbumDetails>) = size > 100
    }
    val preview = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    @Synchronized fun get(uri: String): SpotifyAlbumDetails? = full[uri]
    @Synchronized fun put(album: SpotifyAlbumDetails) {
        if (album.tracks.isNotEmpty()) full[album.uri] = album
    }
}
