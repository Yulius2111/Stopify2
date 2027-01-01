package com.shashwat.stopify.player

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/** Pencatatan log sudah dimatikan. */
object PlayLog {
    /** Sisa file log dari versi lama dibuang. */
    fun init(context: Context) {
        File(context.applicationContext.filesDir, "log_spotify.txt").delete()
    }

    @Suppress("UNUSED_PARAMETER")
    fun add(text: String) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun watch(player: ExoPlayer) = Unit
}
