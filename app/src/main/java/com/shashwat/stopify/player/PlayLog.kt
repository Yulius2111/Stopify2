package com.shashwat.stopify.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Catatan khusus masalah putar mode Spotify, dibuka dari Pengaturan. Alamat lengkap (ada token) tidak dicatat. */
object PlayLog {
    private var file: File? = null
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun init(context: Context) {
        if (file == null) file = File(context.applicationContext.filesDir, "log_spotify.txt")
    }

    fun add(text: String) {
        val target = file ?: return
        val time = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US).format(Date())
        val clean = text.replace(Regex("https?://([^/\\s]+)\\S*"), "$1").replace('\n', ' ').take(300)
        writer.execute {
            runCatching {
                target.appendText("$time  $clean\n")
                if (target.length() > 120_000) target.writeText(target.readLines().takeLast(500).joinToString("\n", postfix = "\n"))
            }
        }
    }

    fun read(): String = runCatching { file?.readText() }.getOrNull().orEmpty()
    fun clear() { writer.execute { runCatching { file?.delete() } } }

    /** Alasan error sependek mungkin, termasuk status HTTP kalau ada. */
    private fun why(error: Throwable): String {
        var cause: Throwable? = error
        val parts = mutableListOf<String>()
        while (cause != null && parts.size < 4) {
            val status = (cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            parts += cause.javaClass.simpleName + (status?.let { " HTTP $it" } ?: "") + (cause.message?.let { ": $it" } ?: "")
            cause = cause.cause
        }
        return parts.joinToString(" <- ")
    }

    private fun isSpotify(player: ExoPlayer): Boolean {
        val uri = player.currentMediaItem?.localConfiguration?.uri ?: return false
        return (uri.scheme == "https" || uri.scheme == "http") && uri.host?.endsWith("googlevideo.com") != true
    }

    fun watch(player: ExoPlayer) {
        fun note(text: String) {
            if (!isSpotify(player)) return
            add("$text | posisi=${player.currentPosition / 1000.0}s buffer=${player.totalBufferedDuration / 1000.0}s")
        }
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
                note("status " + when (state) {
                    Player.STATE_BUFFERING -> "MEMUAT"
                    Player.STATE_READY -> "SIAP"
                    Player.STATE_ENDED -> "SELESAI"
                    else -> "DIAM"
                })
            }
            override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) =
                note(if (isPlaying) "BUNYI" else "BERHENTI")
            override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) =
                note("diminta ${if (playWhenReady) "main" else "jeda"}, sebab=" + when (reason) {
                    Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "aplikasi/tombol"
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "suara diambil aplikasi lain"
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "headset dicabut"
                    else -> "kode $reason"
                })
            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean
            ) = note("GAGAL UNDUH server=${loadEventInfo.uri.host} terunduh=${loadEventInfo.bytesLoaded}B ${why(error)}")
            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) =
                note("ERROR ${error.errorCodeName} ${why(error)}")
            override fun onDrmKeysLoaded(eventTime: AnalyticsListener.EventTime) = note("kunci DRM diterima")
            override fun onDrmSessionManagerError(eventTime: AnalyticsListener.EventTime, error: Exception) =
                note("ERROR DRM ${why(error)}")
            override fun onAudioUnderrun(
                eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long
            ) = note("suara tersendat (jeda pasokan ${elapsedSinceLastFeedMs}ms)")
        })
        // Macet tanpa error: statusnya bunyi tapi posisinya tidak maju.
        val handler = Handler(Looper.getMainLooper())
        var last = -1L
        handler.post(object : Runnable {
            override fun run() {
                if (player.isPlaying) {
                    if (player.currentPosition == last) note("MACET: posisi tidak maju")
                    last = player.currentPosition
                } else last = -1L
                handler.postDelayed(this, 2_000L)
            }
        })
    }
}
