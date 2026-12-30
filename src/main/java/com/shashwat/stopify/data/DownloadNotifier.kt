package com.shashwat.stopify.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** Notifikasi progress unduhan, satu per lagu. */
internal class DownloadNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    /** Waktu dan persen terakhir yang ditampilkan per lagu. */
    private val shown = ConcurrentHashMap<String, Pair<Long, Int>>()

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Unduhan", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    fun queued(track: SpotifyTrack, again: Boolean) {
        shown.remove(track.id)
        post(track, builder(track, android.R.drawable.stat_sys_download)
            .setContentText(if (again) "Menunggu giliran download ulang" else "Menunggu giliran")
            .setProgress(100, 0, true)
            .setOngoing(true))
    }

    /** [progress] 0..1; sampai 0.05 berarti lagunya masih dicari. */
    fun progress(track: SpotifyTrack, again: Boolean, progress: Float) {
        val percent = (progress * 100).toInt().coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        val last = shown[track.id]
        // Android membuang pembaruan yang terlalu sering.
        if (last != null && (percent == last.second || now - last.first < 500)) return
        shown[track.id] = now to percent
        val searching = percent <= 5
        val verb = if (again) "Mengunduh ulang" else "Mengunduh"
        post(track, builder(track, android.R.drawable.stat_sys_download)
            .setContentText(if (searching) "$verb: mencari lagu..." else "$verb $percent%")
            .setProgress(100, percent, searching)
            .setOngoing(true))
    }

    fun done(track: SpotifyTrack, again: Boolean) {
        shown.remove(track.id)
        post(track, builder(track, android.R.drawable.stat_sys_download_done)
            .setContentText(if (again) "Selesai diunduh ulang" else "Selesai diunduh")
            .setAutoCancel(true))
    }

    fun failed(track: SpotifyTrack, again: Boolean, error: String) {
        shown.remove(track.id)
        val title = if (again) "Download ulang gagal" else "Unduhan gagal"
        post(track, builder(track, android.R.drawable.stat_notify_error)
            .setContentText("$title: $error")
            .setStyle(Notification.BigTextStyle().bigText("$title: $error"))
            .setAutoCancel(true))
    }

    fun cancel(trackId: String) {
        shown.remove(trackId)
        manager.cancel(trackId, ID)
    }

    /** Sisa progress dari proses yang sudah mati tidak akan pernah selesai, jadi dibuang. */
    fun clearStale() {
        runCatching {
            manager.activeNotifications
                .filter { it.id == ID && it.isOngoing }
                .forEach { manager.cancel(it.tag, ID) }
        }
    }

    private fun builder(track: SpotifyTrack, icon: Int): Notification.Builder {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(context).setPriority(Notification.PRIORITY_LOW)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { open: Intent ->
            builder.setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder.setSmallIcon(icon)
            .setContentTitle("${track.name} - ${track.artist}")
            .setOnlyAlertOnce(true)
    }

    private fun post(track: SpotifyTrack, builder: Notification.Builder) {
        runCatching { manager.notify(track.id, ID, builder.build()) }
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val ID = 7301
    }
}
