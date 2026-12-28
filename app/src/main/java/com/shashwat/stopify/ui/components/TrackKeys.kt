package com.shashwat.stopify.ui.components

import com.shashwat.stopify.data.SpotifyTrack

/** Kunci baris daftar lagu; lagu yang sama boleh muncul lebih dari sekali. */
fun trackKeys(tracks: List<SpotifyTrack>): List<String> {
    val seen = HashMap<String, Int>()
    return tracks.map { track ->
        val n = seen[track.uri] ?: 0
        seen[track.uri] = n + 1
        "${track.uri}#$n"
    }
}
