package com.shashwat.stopify.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.util.Log
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.shashwat.stopify.MainActivity
import com.shashwat.stopify.R

class PlaybackService : MediaSessionService() {

    companion object {
        private const val TAG = "PlaybackService"
        private const val FAVORITES = "favorite_tracks_set"
        private val LOVE = SessionCommand("com.shashwat.stopify.LOVE", Bundle.EMPTY)
        private val CLOSE = SessionCommand("com.shashwat.stopify.CLOSE", Bundle.EMPTY)
    }

    private val prefs by lazy { getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE) }
    private var closing = false

    // Layar mati atau terkunci: dipakai untuk pengaturan "Show media on lock screen".
    private var screenLocked = false
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenLocked = when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> true
                Intent.ACTION_USER_PRESENT -> false
                else -> getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
            }
            refreshNotification()
        }
    }

    private fun refreshNotification() {
        val session = mediaSession ?: return
        val player = session.player
        onUpdateNotification(
            session,
            player.playWhenReady && player.playbackState != Player.STATE_IDLE &&
                player.playbackState != Player.STATE_ENDED
        )
    }

    // Love ditekan di dalam aplikasi: ikon di notifikasi ikut berubah.
    private val favoritesListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (com.shashwat.stopify.data.Liked.affects(key)) refreshButtons()
        if (key == LockScreenMedia.KEY) refreshNotification()
    }
    private val trackListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refreshButtons()
    }

    private fun isLoved(id: String?): Boolean {
        if (id == null) return false
        val track = SpotifyAudioPlayer.getInstance(this).playbackState.value.currentTrack
        return if (track != null && track.id == id) com.shashwat.stopify.data.Liked.isLiked(this, track)
        else id in com.shashwat.stopify.data.Liked.ids(this)
    }

    private fun buttons(trackId: String?): List<CommandButton> {
        val loved = isLoved(trackId)
        return listOf(
            CommandButton.Builder()
                .setDisplayName(if (loved) "Batal love" else "Love")
                .setIconResId(if (loved) R.drawable.ic_love_filled else R.drawable.ic_love)
                .setSessionCommand(LOVE)
                .build(),
            CommandButton.Builder()
                .setDisplayName("Tutup aplikasi")
                .setIconResId(R.drawable.ic_close)
                .setSessionCommand(CLOSE)
                .build()
        )
    }

    private fun refreshButtons() {
        val session = mediaSession ?: return
        session.setCustomLayout(buttons(session.player.currentMediaItem?.mediaId))
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(LOVE)
                        .add(CLOSE)
                        .build()
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                LOVE.customAction -> toggleLove()
                CLOSE.customAction -> closeApp()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun toggleLove() {
        val audioPlayer = SpotifyAudioPlayer.getInstance(this)
        val track = audioPlayer.playbackState.value.currentTrack ?: return
        val handler = audioPlayer.onLoveFromNotification
        if (handler != null) {
            handler(track)
        } else {
            val set = prefs.getStringSet(FAVORITES, emptySet()).orEmpty().toMutableSet()
            val wasLiked = com.shashwat.stopify.data.Liked.isLiked(this, track)
            com.shashwat.stopify.data.ListenBrainz.onFavorite(this, track, !wasLiked)
            if (wasLiked) {
                set.removeAll(com.shashwat.stopify.data.Liked.variants(this, track).map { it.id }.toSet())
                prefs.edit().putStringSet(FAVORITES, set).apply()
            } else com.shashwat.stopify.data.Liked.add(this, track)
        }
    }

    /** Tutup total: simpan posisi, hentikan suara, buang notifikasi, lalu matikan proses. */
    private fun closeApp() {
        if (closing) return
        closing = true
        val audioPlayer = SpotifyAudioPlayer.getInstance(this)
        audioPlayer.pause()
        audioPlayer.persistNow()
        releaseAll()
        getSystemService(android.app.ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(android.app.NotificationManager::class.java).cancelAll()
        stopSelf()
        // Proses dimatikan supaya saat dibuka lagi semuanya mulai bersih dari nol.
        Handler(Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 500L)
    }

    private fun releaseAll() {
        prefs.unregisterOnSharedPreferenceChangeListener(favoritesListener)
        runCatching { unregisterReceiver(screenReceiver) }
        SpotifyAudioPlayer.activeMediaSession = null
        mediaSession?.run {
            release()
            mediaSession = null
        }
        SpotifyAudioPlayer.getInstance(this).releasePlayer()
    }

    private var mediaSession: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        screenLocked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(android.os.PowerManager::class.java).isInteractive
        setMediaNotificationProvider(LockScreenProvider(this) { screenLocked })
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            screenReceiver,
            android.content.IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val audioPlayer = SpotifyAudioPlayer.getInstance(this)
        val basePlayer = audioPlayer.getOrCreatePlayer()

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val sessionActivity = PendingIntent.getActivity(
            this, 0, sessionActivityIntent, pendingIntentFlags
        )

        val forwardingPlayer = object : ForwardingPlayer(basePlayer) {
            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(COMMAND_SEEK_FORWARD)
                    .add(COMMAND_SEEK_BACK)
                    .build()

            override fun isCommandAvailable(command: Int): Boolean = when (command) {
                COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                COMMAND_SEEK_FORWARD, COMMAND_SEEK_BACK -> true
                else -> super.isCommandAvailable(command)
            }

            override fun hasNextMediaItem() = true
            override fun hasPreviousMediaItem() = true
            override fun seekToNext() {
                audioPlayer.onSkipToNext?.invoke()
            }
            override fun seekToNextMediaItem() {
                audioPlayer.onSkipToNext?.invoke()
            }
            override fun seekToPrevious() {
                audioPlayer.onSkipToPrevious?.invoke()
            }
            override fun seekToPreviousMediaItem() {
                audioPlayer.onSkipToPrevious?.invoke()
            }
        }

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setId("StopifyMediaSession")
            .setSessionActivity(sessionActivity)
            .setCallback(sessionCallback)
            .setCustomLayout(buttons(basePlayer.currentMediaItem?.mediaId))
            .build()

        basePlayer.addListener(trackListener)
        prefs.registerOnSharedPreferenceChangeListener(favoritesListener)

        SpotifyAudioPlayer.activeMediaSession = mediaSession
        Log.d(TAG, "PlaybackService created system MediaSession successfully")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    // Aplikasi digeser dari daftar recent = tutup total, walaupun sedang memutar.
    override fun onTaskRemoved(rootIntent: Intent?) {
        closeApp()
    }

    override fun onDestroy() {
        if (!closing) releaseAll()
        super.onDestroy()
    }
}
