package com.shashwat.stopify.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Sleep timer. Tidak disimpan, jadi selalu mati saat aplikasi dibuka lagi. */
object SleepTimer {
    const val OFF = 0
    const val END_OF_SONG = -1

    /** OFF, END_OF_SONG, atau jumlah menit. */
    var choice by mutableIntStateOf(OFF)
        private set
    var minutesLeft by mutableIntStateOf(0)
        private set
    /** Naik setiap waktu habis, supaya pemutar video ikut berhenti. */
    var fired by mutableIntStateOf(0)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var tick: Runnable? = null

    fun set(context: Context, value: Int) {
        tick?.let { handler.removeCallbacks(it) }
        tick = null
        choice = value
        val player = SpotifyAudioPlayer.getInstance(context.applicationContext)
        if (value == END_OF_SONG) player.clearPreloadedNext()
        if (value <= 0) return
        val deadline = SystemClock.elapsedRealtime() + value * 60_000L
        minutesLeft = value
        tick = object : Runnable {
            override fun run() {
                val left = deadline - SystemClock.elapsedRealtime()
                if (left > 0) {
                    minutesLeft = ((left + 59_999L) / 60_000L).toInt()
                    handler.postDelayed(this, 1_000L)
                } else {
                    choice = OFF
                    tick = null
                    player.pause()
                    fired++
                }
            }
        }.also { handler.post(it) }
    }

    /** Dipanggil saat lagu habis. True berarti jangan lanjut ke lagu berikutnya. */
    fun consumeEndOfSong(): Boolean {
        if (choice != END_OF_SONG) return false
        choice = OFF
        return true
    }
}
