package com.shashwat.stopify

import androidx.compose.runtime.mutableStateListOf
import com.shashwat.stopify.data.SpotifyTrack

/** Process-wide queue, so it survives the activity being destroyed while music keeps playing. */
object PlaybackQueueStore {
    val queue = mutableStateListOf<SpotifyTrack>()
    val previous = mutableStateListOf<SpotifyTrack>()
    /** Daftar asal lagu yang sedang diputar (playlist, album, folder lokal). */
    val group = mutableStateListOf<SpotifyTrack>()
    /** Sisa daftar yang belum tampil di antrean (playlist lebih dari 20 lagu). */
    val later = mutableStateListOf<SpotifyTrack>()

    /** Antrean habis tetapi daftarnya belum: pindahkan 20 lagu berikutnya. */
    fun refill() {
        if (queue.isNotEmpty() || later.isEmpty()) return
        val next = later.take(20)
        later.removeRange(0, next.size)
        queue.addAll(next)
    }
}
