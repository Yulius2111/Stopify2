package com.shashwat.stopify.player

import android.content.Context
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/** Pengaturan "Show media on lock screen" (default aktif). */
object LockScreenMedia {
    const val KEY = "pref_lock_screen_media"

    fun isEnabled(context: Context) =
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getBoolean(KEY, true)
}

/**
 * Bila pengaturan mati dan layar terkunci, notifikasi media diganti notifikasi biasa yang
 * rahasia (tanpa token sesi), supaya tidak tampil di layar kunci. Service tetap foreground.
 */
class LockScreenProvider(
    private val context: Context,
    private val locked: () -> Boolean
) : MediaNotification.Provider {
    private val base = DefaultMediaNotificationProvider(context)

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        // Gambar sampul dimuat belakangan, jadi hasil susulan itu juga harus disaring.
        val callback = MediaNotification.Provider.Callback {
            onNotificationChangedCallback.onNotificationChanged(filter(mediaSession, it))
        }
        return filter(mediaSession, base.createNotification(mediaSession, customLayout, actionFactory, callback))
    }

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle) =
        base.handleCustomCommand(session, action, extras)

    private fun filter(session: MediaSession, original: MediaNotification): MediaNotification {
        if (LockScreenMedia.isEnabled(context) || !locked()) return original
        val metadata = session.player.mediaMetadata
        val plain = NotificationCompat.Builder(context, DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
            .setSmallIcon(androidx.media3.session.R.drawable.media3_notification_small_icon)
            .setContentTitle(metadata.title)
            .setContentText(metadata.artist)
            .setContentIntent(session.sessionActivity)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(session.player.playWhenReady)
            .setSilent(true)
            .build()
        return MediaNotification(original.notificationId, plain)
    }
}
