package com.shashwat.stopify.player

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.shashwat.stopify.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.os.Build
import android.util.Log
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.shashwat.stopify.MainActivity

class PlaybackService : MediaSessionService() {

    companion object {
        private const val TAG = "PlaybackService"
        private const val ACTION_LOVE = "com.shashwat.stopify.LOVE"
        private const val FAVORITES = "favorite_tracks_set"

        /** Dipasang oleh UI. */
        @Volatile
        var onToggleLove: (() -> Unit)? = null
    }

    private var mediaSession: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs by lazy { getSharedPreferences("stopify_prefs", MODE_PRIVATE) }
    private var favoriteListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private fun loveButton(loved: Boolean) = CommandButton.Builder()
        .setDisplayName(if (loved) "Hapus suka" else "Suka")
        .setIconResId(if (loved) R.drawable.ic_love_filled else R.drawable.ic_love)
        .setSessionCommand(SessionCommand(ACTION_LOVE, Bundle.EMPTY))
        .build()

    private fun currentLove(): CommandButton {
        val id = SpotifyAudioPlayer.getInstance(this).playbackState.value.currentTrack?.id
        return loveButton(id != null && prefs.getStringSet(FAVORITES, emptySet())?.contains(id) == true)
    }

    private fun refreshLove() {
        mediaSession?.setCustomLayout(ImmutableList.of(currentLove()))
    }

    override fun onCreate() {
        super.onCreate()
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
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                                .add(SessionCommand(ACTION_LOVE, Bundle.EMPTY))
                                .build()
                        )
                        .setCustomLayout(ImmutableList.of(currentLove()))
                        .build()

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): ListenableFuture<SessionResult> {
                    if (customCommand.customAction == ACTION_LOVE) onToggleLove?.invoke()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()

        // Versi Android lama: taruh love di depan previous (Android 13+ memang menaruhnya di kiri).
        setMediaNotificationProvider(object : DefaultMediaNotificationProvider(this) {
            override fun getMediaButtons(
                session: MediaSession,
                playerCommands: Player.Commands,
                customLayout: ImmutableList<CommandButton>,
                showPauseButton: Boolean
            ): ImmutableList<CommandButton> {
                val buttons = super.getMediaButtons(session, playerCommands, customLayout, showPauseButton)
                val (love, others) = buttons.partition { it.sessionCommand?.customAction == ACTION_LOVE }
                return ImmutableList.copyOf(love + others)
            }
        })

        refreshLove()
        scope.launch {
            audioPlayer.playbackState.map { it.currentTrack?.id }.distinctUntilChanged().collect { refreshLove() }
        }
        favoriteListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == FAVORITES) refreshLove()
        }.also { prefs.registerOnSharedPreferenceChangeListener(it) }

        SpotifyAudioPlayer.activeMediaSession = mediaSession
        Log.d(TAG, "PlaybackService created system MediaSession successfully")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = SpotifyAudioPlayer.getInstance(this).getOrCreatePlayer()
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        favoriteListener?.let { prefs.unregisterOnSharedPreferenceChangeListener(it) }
        SpotifyAudioPlayer.activeMediaSession = null
        mediaSession?.run {
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
