package com.shashwat.stopify.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class PlaybackState(
    val currentTrack: SpotifyTrack? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val waiting: Boolean = false, // menunggu lagu dimuat (bukan dijeda): tombol play berkedip
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null
)

class SpotifyAudioPlayer private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "SpotifyAudioPlayer"
        private const val WIDEVINE_LICENSE_URL = "https://gae2-spclient.spotify.com/widevine-license/v1/audio/license"

        @Volatile
        var activeMediaSession: MediaSession? = null
            internal set

        @Volatile
        var activePlayer: ExoPlayer? = null
            internal set

        @Volatile
        private var INSTANCE: SpotifyAudioPlayer? = null

        fun getInstance(context: Context): SpotifyAudioPlayer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SpotifyAudioPlayer(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private var exoPlayer: ExoPlayer? = null

    /** For the system equalizer; read on the main thread. 0 while nothing has been loaded. */
    val audioSessionId: Int get() = exoPlayer?.audioSessionId ?: 0

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    @Volatile
    var onTrackCompleted: ((SpotifyTrack) -> Unit)? = null

    /** Fired (main thread) once per track when it is close to its end, so the next one can be preloaded. */
    @Volatile
    var onNearEnd: ((SpotifyTrack) -> Unit)? = null

    /** Fired (main thread) when ExoPlayer moved on to the preloaded track by itself: (finished, started). */
    @Volatile
    var onAutoAdvanced: ((SpotifyTrack, SpotifyTrack) -> Unit)? = null

    @Volatile
    var onSkipToNext: (() -> Unit)? = null

    /** Tombol love di notifikasi ditekan; dipasang oleh layar utama. */
    @Volatile
    var onLoveFromNotification: ((SpotifyTrack) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingNext: SpotifyTrack? = null
    private var saveTicks = 0

    /** Simpan lagu dan posisi sekarang juga, sebelum aplikasi ditutup total. */
    fun persistNow() = saveLast(now = true)

    private fun saveLast(now: Boolean = false) {
        val p = exoPlayer ?: return
        val track = _playbackState.value.currentTrack ?: return
        if (p.currentMediaItem?.mediaId != track.id || p.playbackState == Player.STATE_IDLE) return
        LastPlayed.save(appContext, track, p.currentPosition.coerceAtLeast(0L), now)
    }

    /** True kalau lagu ini benar-benar masih termuat di ExoPlayer dan bisa langsung di-play. */
    fun hasLoaded(trackId: String): Boolean =
        exoPlayer?.let { it.currentMediaItem?.mediaId == trackId && it.playbackState != Player.STATE_IDLE } == true

    val wantsToPlay: Boolean get() = exoPlayer?.playWhenReady == true
    private var nearEndFiredFor: String? = null

    /** True when the next track is already queued inside ExoPlayer for a gapless hand-over. */
    fun hasPreloadedNext(): Boolean = pendingNext != null

    private var stuckAtEnd = 0

    private val nearEndTicker = object : Runnable {
        override fun run() {
            try {
                val p = exoPlayer
                val cur = _playbackState.value.currentTrack
                if (p != null && cur != null && p.isPlaying) {
                    val length = if (p.duration > 0) p.duration else cur.durationMs
                    com.shashwat.stopify.data.MostPlayed.tick(appContext, cur, length, 1_000L)
                    if (++saveTicks % 5 == 0) saveLast()
                }
                if (p != null && cur != null && p.isPlaying && pendingNext == null && nearEndFiredFor != cur.id) {
                    val dur = p.duration
                    if (dur > 0 && dur - p.currentPosition <= 60_000L) {
                        nearEndFiredFor = cur.id
                        onNearEnd?.invoke(cur)
                    }
                }
                // Macet memuat di 3 detik terakhir: "selesai" tidak pernah datang, jadi dianggap selesai.
                val stuck = p != null && cur != null && p.playWhenReady && p.playbackState == Player.STATE_BUFFERING &&
                    p.currentMediaItem?.mediaId == cur.id && p.duration > 0 && p.duration - p.currentPosition <= 3_000L
                stuckAtEnd = if (stuck) stuckAtEnd + 1 else 0
                if (stuckAtEnd == 4 && cur != null) {
                    stuckAtEnd = 0
                    clearPreloadedNext()
                    p?.stop()
                    onTrackCompleted?.invoke(cur)
                }
            } catch (e: Exception) {
                Log.w(TAG, "near-end check failed", e)
            }
            if (exoPlayer != null) mainHandler.postDelayed(this, 1_000L)
        }
    }

    // id lagu -> alamat audio yang benar-benar dipakai, untuk label sumber di pemutar.
    private val audioUsed = java.util.concurrent.ConcurrentHashMap<String, Uri>()

    // Lagu yang video YouTube-nya dari jalur 2 (link / pilihan), dipakai untuk label.
    private val stallFallback = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun setFallback(trackId: String, on: Boolean) { if (on) stallFallback.add(trackId) else stallFallback.remove(trackId) }

    // YouTube dipakai sebagai cadangan (Spotify gagal / kelamaan): hanya ini yang dapat tombol ganti suara.
    private val backup = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun setBackup(trackId: String, on: Boolean) { if (on) backup.add(trackId) else backup.remove(trackId) }
    fun isBackup(trackId: String): Boolean = trackId in backup

    /** "YouTube1" = pencarian otomatis, "YouTube2" = link / pilihan atau hasil Download YT, "Spotitfy" = Spotify; null = file sendiri. */
    fun sourceLabel(track: SpotifyTrack): String? {
        val uri = audioUsed[track.id] ?: return null
        val spotifyFile = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext).getDownloadedAudioFile(track.id)
        val ytMusic = track.uri.startsWith("youtube:")
        return when {
            // Lagu dari YT Music cukup ditulis "YouTube".
            ytMusic && (uri.host?.endsWith("googlevideo.com") == true ||
                uri == com.shashwat.stopify.data.YtFiles.uriFor(appContext, track.id)) -> "YouTube"
            uri.host?.endsWith("googlevideo.com") == true -> if (track.id in stallFallback) "YouTube2" else "YouTube1"
            uri == com.shashwat.stopify.data.YtFiles.uriFor(appContext, track.id) -> "YouTube2"
            spotifyFile != null && uri == Uri.fromFile(spotifyFile) -> "Spotitfy"
            com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) -> null
            uri.scheme == "http" || uri.scheme == "https" -> "Spotitfy"
            else -> null
        }
    }

    /** Nama sumber untuk piringan dan notifikasi: YouTube 1, YouTube 2, Spotify, Local; kosong = tidak diketahui. */
    fun sourceName(track: SpotifyTrack): String = when (sourceLabel(track)) {
        "YouTube1" -> "YouTube 1"
        "YouTube2" -> "YouTube 2"
        "YouTube" -> "YouTube"
        "Spotitfy" -> "Spotify"
        else -> if (com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) ||
            com.shashwat.stopify.data.Offline.active) "Local" else ""
    }

    /** Bitrate lagu yang sedang diputar; null = belum diketahui. Panggil dari main thread. */
    fun bitrateKbps(trackId: String): Int? = runCatching {
        val player = exoPlayer ?: return null
        if (player.currentMediaItem?.mediaId != trackId) return null
        val uri = audioUsed[trackId] ?: return null
        // Link YouTube membawa ukuran (clen, byte) dan durasi (dur, detik).
        val size = if (uri.isHierarchical) uri.getQueryParameter("clen")?.toLongOrNull() else null
        val seconds = if (uri.isHierarchical) uri.getQueryParameter("dur")?.toDoubleOrNull() else null
        if (size != null && seconds != null && seconds > 0) return (size * 8 / seconds / 1000).toInt()
        val format = player.audioFormat
        val declared = format?.let { if (it.averageBitrate > 0) it.averageBitrate else it.peakBitrate } ?: 0
        if (declared > 0) return declared / 1000
        // File di HP: ukuran dibagi durasi.
        if (uri.scheme != "file" && uri.scheme != "content") return null
        val bytes = appContext.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return null
        val ms = player.duration
        if (bytes > 0 && ms > 0) (bytes * 8 / ms).toInt() else null
    }.getOrNull()

    private fun buildMediaItem(track: SpotifyTrack, audioUrl: String, accessToken: String, clientToken: String?): MediaItem {
        val localAudio = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext).getDownloadedAudioFile(track.id)
        val effectiveAudioUri = if (localAudio != null && localAudio.exists()) Uri.fromFile(localAudio) else Uri.parse(audioUrl)

        audioUsed[track.id] = effectiveAudioUri
        val drmHeaders = mapOf(
            "authorization" to "Bearer $accessToken",
            "client-token" to (clientToken?.ifEmpty { null } ?: SpotifyWebClient.CLIENT_TOKEN),
            "app-platform" to SpotifyWebClient.APP_PLATFORM,
            "spotify-app-version" to SpotifyWebClient.SPOTIFY_APP_VERSION,
            "origin" to "https://open.spotify.com",
            "referer" to "https://open.spotify.com/",
            "user-agent" to SpotifyWebClient.USER_AGENT
        )
        val drmConfiguration = MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
            .setLicenseUri(Uri.parse(WIDEVINE_LICENSE_URL))
            .setLicenseRequestHeaders(drmHeaders)
            // Tiap lagu punya kunci sendiri. Tanpa ini sesi DRM lagu sebelumnya dipakai ulang,
            // lalu macet begitu bagian awal yang tidak terenkripsi (sekitar 10 detik) habis.
            .setMultiSession(true)
            .build()
        // Notifikasi menulis sumber suara yang sama dengan label di piringan.
        val source = sourceName(track)
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(track.name)
            // Notifikasi sistem tidak bisa mewarnai teks, jadi warna sumbernya dari titik.
            .setArtist(
                if (source.isEmpty()) track.artist
                else {
                    // Nama artis panjang dipotong supaya nama sumber tidak ikut hilang.
                    val artist = if (track.artist.length > 24) track.artist.take(23).trimEnd() + "…" else track.artist
                    val dot = when {
                        source.startsWith("YouTube") -> "🔴"
                        source == "Spotify" -> "🟢"
                        else -> "⚪"
                    }
                    "$artist $dot $source"
                }
            )
            .setAlbumTitle(track.album)
            .setArtworkUri(if (!track.coverUrl.isNullOrEmpty()) Uri.parse(track.coverUrl) else null)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(effectiveAudioUri)
            .setMediaMetadata(mediaMetadata)
            // Files on the phone are not DRM protected.
            .setDrmConfiguration(
                if (com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) ||
                    effectiveAudioUri.host?.endsWith("googlevideo.com") == true
                ) null else drmConfiguration
            )
            .build()
    }

    /**
     * Appends the next track behind the current one. ExoPlayer then switches by itself at the end of the current
     * track, with no app code needed at that moment - this is what keeps playback going with the screen locked.
     */
    fun prepareNext(track: SpotifyTrack, audioUrl: String, accessToken: String, clientToken: String? = null) {
        mainHandler.post {
            val player = exoPlayer ?: return@post
            val cur = _playbackState.value.currentTrack ?: return@post
            if (SleepTimer.choice == SleepTimer.END_OF_SONG) return@post
            if (cur.id == track.id || pendingNext != null || player.mediaItemCount != 1) return@post
            if (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) return@post
            try {
                player.addMediaItem(buildMediaItem(track, audioUrl, accessToken, clientToken))
                pendingNext = track
                Log.d(TAG, "Preloaded next track '${track.name}' for gapless hand-over")
            } catch (e: Exception) {
                Log.w(TAG, "Could not preload next track", e)
            }
        }
    }

    /** Drops a preloaded track (e.g. the queue changed) so it will not start by itself. */
    fun clearPreloadedNext() {
        mainHandler.post {
            val player = exoPlayer ?: return@post
            if (pendingNext != null && player.mediaItemCount > 1) {
                player.removeMediaItems(1, player.mediaItemCount)
            }
            pendingNext = null
            nearEndFiredFor = null
        }
    }

    @Volatile
    var onSkipToPrevious: (() -> Unit)? = null

    fun notifyLoading(track: SpotifyTrack) {
        _playbackState.value = _playbackState.value.copy(
            currentTrack = track,
            isPlaying = false,
            isBuffering = true,
            waiting = true,
            error = null
        )
    }

    fun notifyFailed(track: SpotifyTrack, message: String) {
        _playbackState.value = _playbackState.value.copy(
            currentTrack = track,
            isPlaying = false,
            isBuffering = false,
            waiting = false,
            error = message
        )
    }

    fun getOrCreatePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)

        // Header Spotify hanya untuk Spotify; server audio YouTube bisa menolaknya.
        val withHeaders = androidx.media3.datasource.ResolvingDataSource.Factory(httpDataSourceFactory) { spec ->
            // User-Agent dipasang di sini karena alamat dari Blood punya User-Agent sendiri.
            if (spec.uri.host?.endsWith("googlevideo.com") == true) spec.withAdditionalHeaders(
                mapOf("User-Agent" to (com.shashwat.stopify.data.YtBlood.agent(spec.uri.toString()) ?: SpotifyWebClient.USER_AGENT))
            )
            else spec.withAdditionalHeaders(
                mapOf("User-Agent" to SpotifyWebClient.USER_AGENT, "Origin" to "https://open.spotify.com", "Referer" to "https://open.spotify.com/")
            )
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(appContext) {
            com.shashwat.stopify.data.YtBlood.Pipe(withHeaders.createDataSource())
        })

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                1_000,
                2_500
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val player = ExoPlayer.Builder(appContext, LevelRenderersFactory(appContext))
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            // Keeps CPU and Wi-Fi awake while playing, so the next track can be fetched with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Audio selalu 100%. Video yang dinaikkan (boost video diatur di layar video).
        player.volume = OUTPUT_LEVEL

        player.addListener(object : Player.Listener {
            override fun onEvents(changed: Player, events: Player.Events) {
                if (!events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) return
                val waiting = changed.playWhenReady && changed.playbackState == Player.STATE_BUFFERING
                _playbackState.value = _playbackState.value.copy(waiting = waiting)
            }

            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        Log.d(TAG, "ExoPlayer buffering...")
                        _playbackState.value = _playbackState.value.copy(isBuffering = true)
                    }
                    Player.STATE_READY -> {
                        val duration = player.duration.coerceAtLeast(0L)
                        Log.d(TAG, "ExoPlayer ready! Duration: ${duration}ms, isPlaying: ${player.isPlaying}")
                        _playbackState.value = _playbackState.value.copy(
                            isPlaying = player.isPlaying,
                            isBuffering = false,
                            durationMs = if (duration > 0) duration else (_playbackState.value.currentTrack?.durationMs ?: 0L)
                        )
                    }
                    Player.STATE_ENDED -> {
                        Log.d(TAG, "ExoPlayer playback ended")
                        com.shashwat.stopify.data.MostPlayed.restart()
                        _playbackState.value = _playbackState.value.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = 0L
                        )
                        if (!SleepTimer.consumeEndOfSong()) {
                            _playbackState.value.currentTrack?.let { onTrackCompleted?.invoke(it) }
                        }
                    }
                    Player.STATE_IDLE -> {
                        Log.d(TAG, "ExoPlayer state idle")
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val next = pendingNext ?: return
                if (mediaItem == null || mediaItem.mediaId != next.id) return
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
                val finished = _playbackState.value.currentTrack
                com.shashwat.stopify.data.MostPlayed.restart()
                pendingNext = null
                nearEndFiredFor = null
                _playbackState.value = _playbackState.value.copy(
                    currentTrack = next,
                    currentPositionMs = 0L,
                    durationMs = next.durationMs,
                    isBuffering = false,
                    error = null
                )
                LastPlayed.save(appContext, next, 0L)
                // Remove the finished item so the playlist holds only what is playing now.
                mainHandler.post {
                    try { if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex) } catch (_: Exception) {}
                }
                if (finished != null) onAutoAdvanced?.invoke(finished, next)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.d(TAG, "ExoPlayer onIsPlayingChanged: $isPlaying")
                AudioLevels.setPlaying(isPlaying)
                if (!isPlaying) saveLast()
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = isPlaying,
                    isBuffering = false
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                val errorMsg = "ExoPlayer Error [${error.errorCodeName}]: ${error.message}"
                Log.e(TAG, errorMsg, error)
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = errorMsg
                )
            }
        })

        PlayLog.init(appContext)
        PlayLog.watch(player)
        exoPlayer = player
        activePlayer = player
        mainHandler.removeCallbacks(nearEndTicker)
        mainHandler.postDelayed(nearEndTicker, 1_000L)
        return player
    }

    fun playTrack(track: SpotifyTrack, audioUrl: String, accessToken: String, clientToken: String? = null) {
        Log.d(TAG, "Request to play track: '${track.name}' by '${track.artist}' with URL: $audioUrl")
        com.shashwat.stopify.data.MostPlayed.restart()

        _playbackState.value = PlaybackState(
            currentTrack = track,
            isBuffering = true,
            waiting = true
        )

        try {
            val mediaItem = buildMediaItem(track, audioUrl, accessToken, clientToken)

            val player = getOrCreatePlayer()
            pendingNext = null
            nearEndFiredFor = null
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(mediaItem)
            player.prepare()
            player.playWhenReady = !holdStart
            LastPlayed.save(appContext, track, LastPlayed.position(appContext, track.id))

            // Fetch artwork data in background for instant lockscreen / media notification rendering
            if (!track.coverUrl.isNullOrEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val loader = appContext.imageLoader
                        val req = ImageRequest.Builder(appContext)
                            .data(track.coverUrl)
                            .size(512)
                            .allowHardware(false)
                            .build()
                        val result = loader.execute(req)
                        if (result is SuccessResult) {
                            val bitmap = (result.drawable as? BitmapDrawable)?.bitmap
                            if (bitmap != null) {
                                val stream = ByteArrayOutputStream()
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                                val data = stream.toByteArray()
                                withContext(Dispatchers.Main) {
                                    val currentItem = player.currentMediaItem
                                    if (currentItem?.mediaId == track.id) {
                                        val updatedMetadata = currentItem.mediaMetadata.buildUpon()
                                            .setArtworkData(data, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                                            .build()
                                        val updatedItem = currentItem.buildUpon()
                                            .setMediaMetadata(updatedMetadata)
                                            .build()
                                        player.replaceMediaItem(player.currentMediaItemIndex, updatedItem)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not cache artwork data bytes", e)
                    }
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error initializing ExoPlayer", e)
            _playbackState.value = _playbackState.value.copy(
                isPlaying = false,
                isBuffering = false,
                error = e.localizedMessage ?: "Playback initialization failed"
            )
        }
    }

    /** Berhenti total, dipakai saat file yang sedang diputar dihapus dan antrean kosong. */
    fun stopAndClear() {
        clearPreloadedNext()
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _playbackState.value = PlaybackState()
        LastPlayed.clear(appContext)
    }

    /** Diminta main tapi tidak jalan: masih memuat, atau berhenti karena error. Panggil di main thread. */
    fun isStalled(): Boolean {
        val player = exoPlayer ?: return false
        return player.playWhenReady &&
            (player.playbackState == Player.STATE_BUFFERING || player.playerError != null)
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        // Sesudah dihentikan (macet di akhir lagu) harus disiapkan lagi sebelum bisa berbunyi.
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        // playWhenReady is the user's intent; isPlaying is false while buffering, which made a tap during
        // loading "resume" an already-resuming player and look like a dead button.
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            player.play()
        } else if (player.playWhenReady) {
            Log.d(TAG, "Pausing ExoPlayer")
            player.pause()
        } else {
            Log.d(TAG, "Resuming ExoPlayer")
            player.play()
        }
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun resume() {
        exoPlayer?.play()
    }

    /** Dimatikan sebentar saat silang audio/video, supaya audio tidak diputus ketika video bersuara. */
    fun setFocusHandling(on: Boolean) {
        val attributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
        exoPlayer?.setAudioAttributes(attributes, on)
    }

    fun play() {
        exoPlayer?.play()
    }

    /** true selama video yang bersuara: lagu baru disiapkan audionya, tapi tidak langsung berbunyi. */
    var holdStart = false

    /** Audio dipakai lagi: kalau lagu sekarang sudah siap tapi ditahan, dibunyikan. */
    fun releaseHold() {
        if (!holdStart) return
        holdStart = false
        val player = exoPlayer ?: return
        if (player.currentMediaItem?.mediaId == _playbackState.value.currentTrack?.id) player.play()
    }

    private val OUTPUT_LEVEL = 1f

    private var fadeJob: Runnable? = null

    /** Suara dinaikkan halus dari nol, mulai saat lagunya benar-benar berbunyi. */
    fun fadeIn() {
        val player = exoPlayer ?: return
        fadeJob?.let(mainHandler::removeCallbacks)
        player.volume = 0f
        var waited = 0
        var step = 0
        fadeJob = object : Runnable {
            override fun run() {
                if (!player.isPlaying && waited < 160) {
                    waited++
                } else {
                    step++
                    player.volume = OUTPUT_LEVEL * step / 10f
                }
                if (step < 10) mainHandler.postDelayed(this, if (step == 0) 50L else 40L)
            }
        }.also(mainHandler::post)
    }

    fun setVolume(volume: Float) {
        fadeJob?.let(mainHandler::removeCallbacks)
        exoPlayer?.volume = volume.coerceIn(0f, 1f) * OUTPUT_LEVEL
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs)
        updateProgress()
    }

    fun seekBy(deltaMs: Long) {
        exoPlayer?.let { player ->
            val totalDur = if (player.duration > 0) player.duration else Long.MAX_VALUE
            val newPos = (player.currentPosition + deltaMs).coerceIn(0L, totalDur)
            player.seekTo(newPos)
            updateProgress()
        }
    }

    fun updateProgress() {
        exoPlayer?.let { player ->
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            _playbackState.value = _playbackState.value.copy(
                currentPositionMs = pos,
                durationMs = if (dur > 0) dur else _playbackState.value.durationMs
            )
        }
    }

    fun releasePlayer() {
        saveLast()
        pendingNext = null
        nearEndFiredFor = null
        mainHandler.removeCallbacks(nearEndTicker)
        activeMediaSession = null
        activePlayer = null

        try {
            exoPlayer?.stop()
            exoPlayer?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Exception releasing ExoPlayer", e)
        }
        exoPlayer = null
        // State lama dibuang, supaya tombol play tidak menunjuk ke pemutar yang sudah mati.
        _playbackState.value = PlaybackState()
    }
}
