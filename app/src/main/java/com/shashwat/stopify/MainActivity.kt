package com.shashwat.stopify

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.zIndex
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import com.shashwat.stopify.data.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.shashwat.stopify.player.PlaybackState
import com.shashwat.stopify.player.SpotifyAudioPlayer
import com.shashwat.stopify.ui.components.*
import com.shashwat.stopify.ui.player.*
import com.shashwat.stopify.ui.screens.*
import com.shashwat.stopify.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** false: tiap perangkat memutar sendiri, tidak mengikuti atau diperintah perangkat lain. */
private const val FOLLOW_REMOTE = false

class MainActivity : ComponentActivity() {

    companion object {
        var globalPrefs: android.content.SharedPreferences? = null
    }

    private val spotifyClient = SpotifyWebClient()
    private lateinit var audioPlayer: SpotifyAudioPlayer
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.MediaController>? = null

    /** Sekali saja: minta izin supaya tidak dibatasi penghemat baterai di background. */
    @android.annotation.SuppressLint("BatteryLife")
    private fun askUnrestrictedBattery(prefs: android.content.SharedPreferences) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || prefs.getBoolean("asked_battery", false)) return
        val power = getSystemService(android.os.PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        val asked = runCatching {
            startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:$packageName")
                )
            )
        }.isSuccess
        if (asked) prefs.edit().putBoolean("asked_battery", true).apply()
    }

    // Video yang sedang tampil mengecil jadi jendela kecil saat aplikasi ditinggalkan.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val wanted = com.shashwat.stopify.data.PlayPrefs.pip.value && com.shashwat.stopify.data.PlayPrefs.videoOn
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && wanted &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) runCatching {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
            )
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.shashwat.stopify.data.PlayPrefs.small.value = isInPictureInPictureMode
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.shashwat.stopify.data.DiscoveryCache.dir = java.io.File(filesDir, "discovery_playlists")
        enableEdgeToEdge()
        com.shashwat.stopify.player.PlayLog.init(this)
        com.shashwat.stopify.data.PlayPrefs.load(this)
        audioPlayer = SpotifyAudioPlayer.getInstance(this)
        // Dibuka lewat "Buka dengan". Tidak diulang saat activity dibuat ulang atau dibuka dari daftar aplikasi terbaru.
        if (savedInstanceState == null && intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            com.shashwat.stopify.data.ExternalOpen.capture(intent)
        }

        val sessionToken = androidx.media3.session.SessionToken(
            this,
            android.content.ComponentName(this, com.shashwat.stopify.player.PlaybackService::class.java)
        )
        controllerFuture = androidx.media3.session.MediaController.Builder(this, sessionToken).buildAsync()



        // Restore saved session tokens, cookies and playback history if present
        val prefs = getSharedPreferences("stopify_prefs", MODE_PRIVATE)
        globalPrefs = prefs
        val savedClientToken = prefs.getString("spotify_client_token", null)
        if (!savedClientToken.isNullOrEmpty()) {
            spotifyClient.setClientToken(savedClientToken)
        }
        val savedCookies = prefs.getString("spotify_cookies", null)
        if (!savedCookies.isNullOrEmpty() && SpotifyWebClient.hasValidSpDc(savedCookies)) {
            spotifyClient.updateCookies(savedCookies)
        }
        val savedAccessToken = prefs.getString("spotify_access_token", null)
        if (!savedAccessToken.isNullOrEmpty()) {
            spotifyClient.setAccessToken(savedAccessToken)
        }
        
        // Trigger token and cookie refresh in background webview (showing blocker only if no token is saved yet)
        SpotifyTokenManager.refreshAccessTokenInBackground(
            this,
            spotifyClient,
            showLoadingModal = false
        )

        // Set up the token refresh hook for automatic background generation when an API gives up (401)
        spotifyClient.tokenRefreshHook = {
            val token = SpotifyTokenManager.awaitTokenRefresh(this@MainActivity, spotifyClient)
            !token.isNullOrEmpty()
        }

        // Initialize download manager with spotifyClient
        com.shashwat.stopify.data.StopifyDownloadManager.getInstance(this).client = spotifyClient

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        askUnrestrictedBattery(prefs)

        // Tampilan tetap (pilihannya sudah tidak ada di Settings).
        prefs.edit().putString("stopify_theme_mode", AppThemeMode.AMOLED.name)
            .putString("stopify_color_mode", ThemeColorMode.DARK.name)
            .putString("stopify_glass_style", GlassStyle.LIQUID.name)
            .putBoolean("pref_dynamic_color", true).apply()

        setContent {
            // Hanya alamat cover yang dipantau di sini: posisi lagu tidak boleh menggambar ulang seluruh aplikasi.
            val coverUrlNow by remember {
                audioPlayer.playbackState.map { it.currentTrack?.coverUrl }.distinctUntilChanged()
            }.collectAsState(initial = audioPlayer.playbackState.value.currentTrack?.coverUrl)
            val context = LocalContext.current
            var artworkSeedColor by remember { mutableStateOf<Color?>(null) }
            val savedThemeModeStr = prefs.getString("stopify_theme_mode", AppThemeMode.AMOLED.name) ?: AppThemeMode.AMOLED.name
            var currentThemeMode by remember {
                mutableStateOf(
                    try {
                        AppThemeMode.valueOf(savedThemeModeStr)
                    } catch (e: Exception) {
                        AppThemeMode.AMOLED
                    }
                )
            }
            val savedColorModeStr = prefs.getString("stopify_color_mode", ThemeColorMode.DARK.name) ?: ThemeColorMode.DARK.name
            var currentColorMode by remember {
                mutableStateOf(
                    try {
                        ThemeColorMode.valueOf(savedColorModeStr)
                    } catch (e: Exception) {
                        ThemeColorMode.DARK
                    }
                )
            }

            var dynamicColorEnabled by remember { mutableStateOf(prefs.getBoolean("pref_dynamic_color", true)) }

            val savedGlassStr = prefs.getString("stopify_glass_style", GlassStyle.LIQUID.name) ?: GlassStyle.LIQUID.name
            var currentGlassStyle by remember {
                mutableStateOf(
                    try { GlassStyle.valueOf(savedGlassStr) } catch (e: Exception) { GlassStyle.LIQUID }
                )
            }

            // Dynamic color extraction from active track artwork
            LaunchedEffect(coverUrlNow, dynamicColorEnabled) {
                val coverUrl = coverUrlNow
                if (dynamicColorEnabled && !coverUrl.isNullOrEmpty()) {
                    try {
                        com.shashwat.stopify.ui.look.coverToneOf(context, coverUrl)
                            ?.let { artworkSeedColor = Color(0xFF000000.toInt() or it) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Fallback to default palette
                    }
                } else {
                    artworkSeedColor = null
                }
            }

            StopifyTheme(
                themeMode = currentThemeMode,
                colorMode = currentColorMode,
                seedColor = artworkSeedColor,
                dynamicColors = dynamicColorEnabled
            ) {
                CompositionLocalProvider(LocalGlassStyle provides currentGlassStyle) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    com.shashwat.stopify.ui.player.AiLinkHost()
                    com.shashwat.stopify.ui.screens.AiRenameHost()
                    SimpMusicApp(
                        client = spotifyClient,
                        player = audioPlayer,
                        themeMode = currentThemeMode,
                        onThemeChange = { newMode ->
                            currentThemeMode = newMode
                            prefs.edit().putString("stopify_theme_mode", newMode.name).apply()
                        },
                        colorMode = currentColorMode,
                        onColorModeChange = { newColorMode ->
                            currentColorMode = newColorMode
                            prefs.edit().putString("stopify_color_mode", newColorMode.name).apply()
                        },
                        dynamicColorEnabled = dynamicColorEnabled,
                        onDynamicColorToggle = { on ->
                            dynamicColorEnabled = on
                            prefs.edit().putBoolean("pref_dynamic_color", on).apply()
                        },
                        glassStyle = currentGlassStyle,
                        onGlassStyleChange = { g ->
                            currentGlassStyle = g
                            prefs.edit().putString("stopify_glass_style", g.name).apply()
                        },
                        prefs = prefs
                    )

                }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.shashwat.stopify.data.ExternalOpen.capture(intent)
    }

    override fun onDestroy() {
        releaseAi(this)
        super.onDestroy()
        controllerFuture?.let {
            androidx.media3.session.MediaController.releaseFuture(it)
        }
        // Pemutar dipegang PlaybackService (dilepas di onDestroy-nya). Melepasnya di sini membuat
        // notifikasi dan tombol play mati. Kalau tidak sedang memutar, service-nya dihentikan.
        if (isFinishing && !audioPlayer.wantsToPlay) {
            stopService(android.content.Intent(this, com.shashwat.stopify.player.PlaybackService::class.java))
        }
    }
}

@Composable
fun SimpMusicApp(
    modifier: Modifier = Modifier,
    client: SpotifyWebClient,
    player: SpotifyAudioPlayer,
    themeMode: AppThemeMode = AppThemeMode.DYNAMIC,
    onThemeChange: (AppThemeMode) -> Unit = {},
    colorMode: ThemeColorMode = ThemeColorMode.SYSTEM,
    onColorModeChange: (ThemeColorMode) -> Unit = {},
    dynamicColorEnabled: Boolean = true,
    onDynamicColorToggle: (Boolean) -> Unit = {},
    glassStyle: GlassStyle = GlassStyle.BLUR,
    onGlassStyleChange: (GlassStyle) -> Unit = {},
    prefs: android.content.SharedPreferences? = null
) {
    val coroutineScope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate) }
    val context = LocalContext.current
    val appContext = context.applicationContext
    var currentTab by remember { mutableStateOf(NavigationTab.LIBRARY) }
    var homeData by remember { mutableStateOf<SpotifyHomeData?>(null) }
    var isHomeLoading by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SpotifyMediaItem>>(emptyList()) }
    var isSearchLoading by remember { mutableStateOf(false) }
    var statusLog by remember { mutableStateOf("") }
    var showCookieDialog by remember { mutableStateOf(false) }
    var cookieDialogInitialTab by remember { mutableIntStateOf(0) }
    val hasCompletedOnboarding = prefs?.getBoolean("onboarding_completed", false) == true
    val hasAnySession = SpotifyWebClient.hasValidSpDc(client.customCookies) || 
            SpotifyWebClient.hasValidSpDc(prefs?.getString("spotify_cookies", null))
    var showOnboarding by remember { mutableStateOf(!hasCompletedOnboarding && !hasAnySession) }
    var showFullPlayer by remember { mutableStateOf(true) }
    // Tanpa posisi lagu: posisi berubah tiap 0,5 detik dan hanya dibaca oleh pemutar (lihat atLivePosition).
    val playbackState by remember {
        player.playbackState.map { it.copy(currentPositionMs = 0L) }.distinctUntilChanged()
    }.collectAsState(initial = player.playbackState.value.copy(currentPositionMs = 0L))
    val livePlayback = player.playbackState.collectAsState()
    val playbackQueue = remember { PlaybackQueueStore.queue }
    val previousTracks = remember { PlaybackQueueStore.previous }
    val playbackHistory = remember {
        mutableStateListOf<SpotifyTrack>().apply { prefs?.let { addAll(SpotifyHistoryManager.loadLocal(it)) } }
    }
    val isAutoQueueEnabled by com.shashwat.stopify.data.PlayPrefs.autoplay
    // Auto queue bookkeeping: which queue entries were picked by autoplay, and whether the song now
    // playing was chosen by the user (then autoplay starts fresh for it, unless it came from a group).
    val autoAdded = remember { mutableSetOf<String>() }
    var fillRequest by remember { mutableIntStateOf(0) }
    var needFreshAuto by remember { mutableStateOf(true) }
    var isShuffle by remember { mutableStateOf(false) }
    var isRepeat by remember { mutableStateOf(false) }

    // Navigation Subscreen overlays
    var viewingAlbumUri by remember { mutableStateOf<String?>(null) }
    var viewingPlaylistUri by remember { mutableStateOf<String?>(null) }
    var viewingArtistUri by remember { mutableStateOf<String?>(null) }
    var viewingArtistName by remember { mutableStateOf<String?>(null) }
    var viewingArtistCover by remember { mutableStateOf<String?>(null) }
    var viewingShowUri by remember { mutableStateOf<String?>(null) }
    var viewingShowName by remember { mutableStateOf<String?>(null) }
    var viewingShowCover by remember { mutableStateOf<String?>(null) }
    var viewingSettings by remember { mutableStateOf(false) }
    var viewingRecents by remember { mutableStateOf(false) }
    // Halaman Recents dipakai juga untuk "Most played".
    var recentsIsMost by remember { mutableStateOf(false) }
    var trackToAddToPlaylist by remember { mutableStateOf<SpotifyTrack?>(null) }
    var favoriteTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var userProfile by remember { mutableStateOf<SpotifyUserProfile?>(null) }
    var canvasEnabled by remember { mutableStateOf(false) } // video feature removed

    // Judul, artis, dan cover lagu lokal selalu diambil dari database.
    val dbContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    fun dress(track: SpotifyTrack) = com.shashwat.stopify.data.SongDb.dress(dbContext, track)

    // History: local plays are recorded instantly and persisted; Spotify's recents are merged underneath.
    fun recordLocalPlay(track: SpotifyTrack) {
        val merged = SpotifyHistoryManager.withPlay(playbackHistory.toList(), track)
        playbackHistory.clear()
        playbackHistory.addAll(merged)
        prefs?.let { SpotifyHistoryManager.saveLocal(it, merged) }
    }

    suspend fun mergeRemoteHistory() {
        val recentsRes = client.fetchSpotifyRecentlyPlayed(prefs)
        if (recentsRes.isSuccess) {
            val merged = SpotifyHistoryManager.mergeWithRemote(playbackHistory.toList(), recentsRes.getOrThrow())
            playbackHistory.clear()
            playbackHistory.addAll(merged)
            prefs?.let { SpotifyHistoryManager.saveLocal(it, merged) }
        }
    }

    // Initialize playback history and favorites purely from live Spotify data
    LaunchedEffect(Unit) {
        prefs?.let {
            client.loadFavoritesFromPrefs(it)
            favoriteTrackIds = it.getStringSet("favorite_tracks_set", emptySet())?.toSet() ?: emptySet()
            it.edit().remove("local_playback_history_v2").apply()
        }
        // Show the saved history immediately, then merge Spotify's recents in the background
        prefs?.let {
            playbackHistory.clear()
            playbackHistory.addAll(SpotifyHistoryManager.loadLocal(it))
        }

        coroutineScope.launch {
            val uRes = client.fetchCurrentUserProfile(prefs)
            if (uRes.isSuccess) {
                userProfile = uRes.getOrNull()
            }
        }
        coroutineScope.launch {
            mergeRemoteHistory()
        }
    }

    // Sekali saja: masukkan daftar lagu lama ke Liked Songs.
    LaunchedEffect(Unit) {
        val store = prefs ?: return@LaunchedEffect
        val result = runCatching { com.shashwat.stopify.data.LoveMigration.run(appContext, store) }.getOrNull()
            ?: return@LaunchedEffect
        client.loadFavoritesFromPrefs(store)
        favoriteTrackIds = store.getStringSet("favorite_tracks_set", emptySet())?.toSet() ?: emptySet()
    }

    LaunchedEffect(Unit) {
        val downloadManager = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext)
        downloadManager.downloadStatusMessage.collect { msg ->
            if (!msg.isNullOrEmpty()) {
                statusLog = msg
            }
        }
    }

    // Lagu yang sama dengan yang sudah liked (beda id) ikut merah di mana pun.
    var likedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    DisposableEffect(Unit) {
        fun reload() {
            favoriteTrackIds = com.shashwat.stopify.data.Liked.ids(appContext)
            likedKeys = com.shashwat.stopify.data.Liked.keys(appContext)
        }
        val store = prefs
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (com.shashwat.stopify.data.Liked.affects(key)) reload()
        }
        store?.registerOnSharedPreferenceChangeListener(listener)
        reload()
        onDispose { store?.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun isLiked(track: SpotifyTrack): Boolean =
        track.id in favoriteTrackIds || com.shashwat.stopify.data.Liked.key(appContext, track)?.let { it in likedKeys } == true

    val onToggleFavoriteLambda: (SpotifyTrack) -> Unit = { track ->
        val wasFav = isLiked(track)
        val newFav = !wasFav
        val key = com.shashwat.stopify.data.Liked.key(appContext, track)
        // Batal love: semua versi lagu ini dihapus. Love: hanya ditambah kalau memang belum ada.
        val targets = if (newFav) listOf(track) else com.shashwat.stopify.data.Liked.variants(appContext, track)
        val targetIds = targets.map { it.id }.toSet()
        favoriteTrackIds = if (newFav) favoriteTrackIds + targetIds else favoriteTrackIds - targetIds
        if (key != null) likedKeys = if (newFav) likedKeys + key else likedKeys - key
        statusLog = if (newFav) "Added to Favourites" else "Removed from Favourites"
        coroutineScope.launch {
            com.shashwat.stopify.data.ListenBrainz.onFavorite(appContext, track, newFav)
            targets.forEach { client.setTrackFavorite(it, newFav, prefs) }
        }
    }
    // Daftar lagu HP disiapkan supaya bisa dipakai saat offline.
    LaunchedEffect(com.shashwat.stopify.data.Offline.active) {
        if (com.shashwat.stopify.data.LocalMusic.cached.isEmpty()) {
            runCatching { com.shashwat.stopify.data.LocalMusic.load(appContext) }
        }
    }
    client.likedKey = { com.shashwat.stopify.data.Liked.key(appContext, it) }

    // Sinkron ListenBrainz saat aplikasi dibuka dan tiap kembali ke layar.
    val lbOwner = androidx.compose.ui.platform.LocalContext.current as? androidx.lifecycle.LifecycleOwner
    DisposableEffect(lbOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                coroutineScope.launch { com.shashwat.stopify.data.ListenBrainz.sync(appContext, client) }
            }
        }
        lbOwner?.lifecycle?.addObserver(observer)
        onDispose { lbOwner?.lifecycle?.removeObserver(observer) }
    }
    // Hasil sinkron: ikon love langsung ikut berubah.
    LaunchedEffect(com.shashwat.stopify.data.ListenBrainz.revision) {
        val store = prefs ?: return@LaunchedEffect
        client.loadFavoritesFromPrefs(store)
        favoriteTrackIds = store.getStringSet("favorite_tracks_set", emptySet())?.toSet() ?: emptySet()
    }

    // Lyrics background color and Spotify Canvas URL for player synchronization
    var currentTrackLyricsColor by remember { mutableStateOf<Color?>(null) }
    var currentCanvasUrl by remember { mutableStateOf<String?>(null) }
    var hasReported30sScrobble by remember { mutableStateOf(false) }
    var hasReportedStartedPlaying by remember { mutableStateOf(false) }

    // Fetch color lyrics and canvas for the current track whenever it changes or canvasEnabled changes
    LaunchedEffect(playbackState.currentTrack?.id, canvasEnabled) {
        val current = playbackState.currentTrack
        hasReported30sScrobble = false
        hasReportedStartedPlaying = false
        if (!canvasEnabled) {
            currentCanvasUrl = null
        }
        if (current != null) {
            val cached = client.getCachedColorLyrics(current.id)
            if (cached != null) {
                currentTrackLyricsColor = argbToColor(cached.backgroundColor)
            } else {
                val res = client.fetchColorLyrics(current.id, current.coverUrl)
                if (res.isSuccess) {
                    currentTrackLyricsColor = argbToColor(res.getOrThrow().backgroundColor)
                }
            }
            if (canvasEnabled) {
                currentCanvasUrl = client.fetchCanvasUrl(current.id)
            } else {
                currentCanvasUrl = null
            }
        } else {
            currentTrackLyricsColor = null
            currentCanvasUrl = null
        }
    }

    // Playback progress ticker and discrete state machine event reporting
    LaunchedEffect(playbackState.isPlaying, playbackState.currentTrack?.id) {
        while (playbackState.isPlaying) {
            player.updateProgress()
            val track = playbackState.currentTrack
            val positionMs = player.playbackState.value.currentPositionMs
            if (track != null) {
                // Report started_playing after playback begins (~1s)
                if (!hasReportedStartedPlaying && positionMs >= 1000L) {
                    hasReportedStartedPlaying = true
                    coroutineScope.launch {
                        client.reportPlaybackProgress(track, positionMs, prefs, "started_playing")
                    }
                }

                // 30s milestone report (played_threshold_reached) - scrobbles to Spotify Recently Played
                if (!hasReported30sScrobble && positionMs >= 30000L) {
                    hasReported30sScrobble = true
                    coroutineScope.launch {
                        client.reportPlaybackProgress(track, positionMs, prefs, "played_threshold_reached")
                        delay(2500)
                        mergeRemoteHistory()
                    }
                }
            }
            delay(500)
        }
    }

    // Only one load is ever in flight: a newer tap cancels the older resolve so stale results can't override it.
    val playJobHolder = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // Lagu yang dipilih dari Liked Songs: cari di Spotify, lalu YouTube Music, baru sumber aslinya.
    val likedPlay = remember {
        appContext.getSharedPreferences("stopify_prefs", android.content.Context.MODE_PRIVATE)
            .getStringSet("liked_play", null).orEmpty().toMutableSet()
    }

    /** Resolves (or finds offline) the audio and hands it to the player. Returns false if it could not start. */
    /** Spotify tidak dapat lagunya: YouTube 2 (link yang sama dengan Download YT) dulu, baru YouTube 1. */
    suspend fun youtubeBackup(track: SpotifyTrack): Boolean {
        var found = com.shashwat.stopify.data.YtDefault.temp(appContext, track.id)?.let { id ->
            statusLog = "Memakai link cadangan '${track.name}'..."
            kotlinx.coroutines.withTimeoutOrNull(10_000L) { com.shashwat.stopify.data.YtAudio.find(track, client, id) }
        }
        var chosen = false
        if (found == null) {
            found = com.shashwat.stopify.data.YtDefault.get(appContext, track.id)?.let { saved ->
                statusLog = "Memakai pilihanmu untuk '${track.name}'..."
                kotlinx.coroutines.withTimeoutOrNull(15_000L) { com.shashwat.stopify.data.YtAudio.find(track, client, saved.id) }
            }?.also { chosen = true; com.shashwat.stopify.data.YtDefault.clearTemp(appContext, track.id) }
        }
        if (found == null) {
            statusLog = "Mencari '${track.name}' di YouTube 2..."
            found = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                try {
                    com.shashwat.stopify.data.YtDownload.linkFor(appContext, track)?.let { com.shashwat.stopify.data.YtAudio.find(track, client, it) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            }
        }
        if (found == null) {
            statusLog = "Mencari '${track.name}' di YouTube 1..."
            found = kotlinx.coroutines.withTimeoutOrNull(20_000L) { com.shashwat.stopify.data.YtAudio.find(track, client) }
                ?.also { com.shashwat.stopify.data.YtDefault.setAuto(appContext, it.video.id, true) }
        }
        val audio = found ?: return false
        val second = !com.shashwat.stopify.data.YtDefault.isAuto(appContext, audio.video.id)
        player.setFallback(track.id, second)
        player.setBackup(track.id, true)
        statusLog = "Memutar '${track.name}' dari YouTube ${if (second) 2 else 1}"
        player.playTrack(track, audio.url, "", null)
        // Disimpan kalau benar-benar termuat; gagal dimuat = dibuang supaya dicari lagi.
        coroutineScope.launch {
            val state = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                player.playbackState.first {
                    it.currentTrack?.id != track.id || it.error != null || (!it.isBuffering && it.durationMs > 0)
                }
            }
            val now = state ?: player.playbackState.value
            if (now.currentTrack?.id != track.id) return@launch
            if (state != null && state.error == null) { if (!chosen) com.shashwat.stopify.data.YtDefault.saveTemp(appContext, track.id, audio.video.id) }
            else com.shashwat.stopify.data.YtDefault.clearTemp(appContext, track.id)
        }
        return true
    }

    suspend fun startStream(track: SpotifyTrack, forceFreshToken: Boolean): Boolean {
        player.setFallback(track.id, false)
        player.setBackup(track.id, false)
        if (com.shashwat.stopify.data.LocalMusic.isLocal(track.uri)) {
            statusLog = "Playing '${track.name}'"
            player.playTrack(track, track.uri, "", null)
            return true
        }
        val downloadManager = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext)
        val localAudio = downloadManager.getDownloadedAudioFile(track.id)
        if (localAudio != null && localAudio.exists()) {
            val token = client.getAccessToken().getOrElse { SpotifyWebClient.FALLBACK_BEARER_TOKEN }
            statusLog = "Playing offline '${track.name}'"
            player.playTrack(track, android.net.Uri.fromFile(localAudio).toString(), token, client.customClientToken)
            return true
        }
        com.shashwat.stopify.data.YtFiles.uriFor(appContext, track.id)?.let { file ->
            val token = client.getAccessToken().getOrElse { SpotifyWebClient.FALLBACK_BEARER_TOKEN }
            statusLog = "Playing offline '${track.name}'"
            player.playTrack(track, file.toString(), token, client.customClientToken)
            return true
        }
        // Tanpa internet: pakai file di HP dengan lagu yang sama.
        if (com.shashwat.stopify.data.Offline.active) {
            com.shashwat.stopify.data.Offline.localCopy(appContext, track)?.let { copy ->
                statusLog = "Playing offline '${track.name}'"
                player.playTrack(track, copy.uri, "", null)
                return true
            }
        }
        if (!com.shashwat.stopify.data.WifiGate.allowed) {
            statusLog = "Tidak ada Wi-Fi (mode hanya Wi-Fi aktif)"
            return false
        }
        player.setFallback(track.id, false)
        // Lagu yang sudah punya default YouTube langsung diputar dari sana; gagal = lanjut cara biasa.
        ((if (track.uri.startsWith("youtube:")) com.shashwat.stopify.data.YtDefault.get(appContext, track.id) else null) ?: com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(track))?.let { saved ->
            val found = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
                com.shashwat.stopify.data.YtAudio.find(track, client, saved.id)
            }
            if (found != null) {
                statusLog = "Memutar '${track.name}' dari YouTube"
                player.setFallback(track.id, !com.shashwat.stopify.data.YtDefault.isAuto(appContext, saved.id))
                player.playTrack(track, found.url, "", null)
                return true
            }
        }
        if (track.uri.startsWith("youtube:")) { // tidak ada di Spotify
            return com.shashwat.stopify.data.YtDefault.temp(appContext, track.id) != null && youtubeBackup(track)
        }
        statusLog = "Resolving stream for '${track.name}'..."
        if (forceFreshToken) SpotifyTokenManager.awaitTokenRefresh(appContext, client)
        // First failure usually means an expired session token: renew it silently and retry once.
        val streamRes = client.resolveTrackAudioStream(track.uri).let { first ->
            if (first.isSuccess) first else {
                SpotifyTokenManager.awaitTokenRefresh(appContext, client)
                client.resolveTrackAudioStream(track.uri)
            }
        }
        if (streamRes.isFailure) {
            com.shashwat.stopify.player.PlayLog.add("alamat lagu '${track.name}' gagal didapat: ${streamRes.exceptionOrNull()?.message}")
            statusLog = "Stream error: ${streamRes.exceptionOrNull()?.message}"
            return youtubeBackup(track)
        }
        val token = client.getAccessToken().getOrElse { SpotifyWebClient.FALLBACK_BEARER_TOKEN }
        statusLog = "Playing '${track.name}'"
        player.playTrack(track, streamRes.getOrThrow(), token, client.customClientToken)
        return true
    }

    // Naik tiap kali sebuah lagu diminta, supaya hitungan "loading kelamaan" mulai dari nol
    var playAttempt by remember { mutableIntStateOf(0) }

    // ---- Layar mati: lagu online gagal -> coba sekali lagi -> lompat diam-diam ke lagu offline. ----
    fun screenOff() = !appContext.getSystemService(android.os.PowerManager::class.java).isInteractive

    fun isOffline(t: SpotifyTrack) = com.shashwat.stopify.data.Offline.hasFile(appContext, t) ||
        (com.shashwat.stopify.data.Offline.active && com.shashwat.stopify.data.Offline.localCopy(appContext, t) != null)

    /** Lagu offline pengganti. Antrean tidak diubah, kecuali lagu yang dipakai keluar seperti biasa. */
    fun takeOffline(failed: SpotifyTrack): SpotifyTrack? {
        val queued = playbackQueue.indices.filter { playbackQueue[it].uri != failed.uri && isOffline(playbackQueue[it]) }
        if (queued.isNotEmpty()) return playbackQueue.removeAt(if (isShuffle) queued.random() else queued.first())
        // Tidak ada di antrean: ambil acak dari unduhan / file di HP.
        val saved = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext).downloadedTracks.value +
            com.shashwat.stopify.data.LocalMusic.cached
        val others = saved.filter { it.uri != failed.uri && isOffline(it) }
        val recent = previousTracks.takeLast(20).map { it.uri }.toSet()
        return others.filter { it.uri !in recent }.ifEmpty { others }.randomOrNull()
    }

    // true selama sebuah lagu masih dicoba dimuat, supaya pengawas layar mati tidak ikut campur.
    val loading = remember { booleanArrayOf(false) }

    /** CPU ditahan tetap bangun selama memuat; saat layar mati ExoPlayer belum memegang wake lock. */
    fun awake() = appContext.getSystemService(android.os.PowerManager::class.java)
        .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "stopify:load")
        .apply { setReferenceCounted(false); acquire(60_000L) }

    fun playTrackInternal(source: SpotifyTrack, addToHistory: Boolean = true, addToPrevious: Boolean = true, userChosen: Boolean = true, maxAttempts: Int = 3, resumeAt: Long = 0L, direct: Boolean = false) {
        appContext.getSharedPreferences("stopify_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("liked_play", likedPlay.toSet()).apply()
        if (!direct && source.uri in likedPlay && !source.uri.startsWith("spotify:") &&
            !com.shashwat.stopify.data.LocalMusic.isLocal(source.uri) && !isOffline(source) &&
            !com.shashwat.stopify.data.Offline.active && com.shashwat.stopify.data.WifiGate.allowed
        ) {
            playJobHolder[0]?.cancel()
            player.pause()
            player.notifyLoading(source)
            statusLog = "Mencari '${source.name}' di Spotify..."
            playJobHolder[0] = coroutineScope.launch {
                val wanted = com.shashwat.stopify.data.SongKey.tidy(com.shashwat.stopify.data.SongDb.dress(appContext, source))
                fun keyOf(t: SpotifyTrack) = com.shashwat.stopify.data.SongKey.tidy(t)
                    .let { com.shashwat.stopify.data.ListenBrainz.key(it.name, it.artist) }
                fun gap(t: SpotifyTrack) =
                    if (wanted.durationMs <= 0 || t.durationMs <= 0) 0L else kotlin.math.abs(t.durationMs - wanted.durationMs)
                fun best(list: List<SpotifyTrack>, name: SpotifyTrack) = list
                    .filter { it.uri.startsWith("spotify:track:") && keyOf(it) == keyOf(name) && gap(it) <= 30_000L }
                    .minByOrNull { gap(it) }
                var match = best(com.shashwat.stopify.data.Liked.songs(appContext) + playbackHistory.toList(), wanted)
                if (match == null) match = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    com.shashwat.stopify.data.SongName.prepare(source)
                    var hit: SpotifyTrack? = null
                    val names = listOf(wanted) + com.shashwat.stopify.data.SongName
                        .candidates(com.shashwat.stopify.data.SongDb.dress(appContext, source))
                        .map { com.shashwat.stopify.data.SongKey.tidy(it) }
                    for (name in names.distinctBy { keyOf(it) }) {
                        hit = client.searchTracks("${name.name} ${name.artist}").getOrNull()?.let { best(it, name) }
                        if (hit != null) break
                    }
                    hit
                }
                match?.let { found ->
                    // Pilihan dan link sementara ikut pindah ke ID yang ketemu.
                    if (com.shashwat.stopify.data.YtDefault.get(appContext, found.id) == null) com.shashwat.stopify.data.YtDefault.get(appContext, source.id)
                        ?.let { com.shashwat.stopify.data.YtDefault.save(appContext, found.id, it) }
                    if (com.shashwat.stopify.data.YtDefault.temp(appContext, found.id) == null) com.shashwat.stopify.data.YtDefault.temp(appContext, source.id)
                        ?.let { com.shashwat.stopify.data.YtDefault.saveTemp(appContext, found.id, it) }
                    com.shashwat.stopify.data.Liked.upgrade(appContext, source, found)
                }
                if (match != null) {
                    playTrackInternal(match, addToHistory, addToPrevious, userChosen, maxAttempts, resumeAt, true)
                    return@launch
                }
                if (youtubeBackup(source)) {
                    if (userChosen) fillRequest++
                    if (addToHistory) recordLocalPlay(source)
                    if (resumeAt > 0L) player.seekTo(resumeAt)
                } else {
                    playTrackInternal(source, addToHistory, addToPrevious, userChosen, maxAttempts, resumeAt, true)
                }
            }
            return
        }
        // Offline: lagu yang tidak ada filenya dilompati, lanjut ke yang bisa diputar.
        if (com.shashwat.stopify.data.Offline.active && !isOffline(source)) {
            val next = takeOffline(source)
            if (next != null) playTrackInternal(next, addToHistory, addToPrevious, false, maxAttempts)
            else statusLog = "Offline: tidak ada lagu yang bisa diputar"
            return
        }
        val track = dress(source)
        if (userChosen || player.playbackState.value.currentTrack == null) fillRequest++
        if (userChosen) {
            // A song the user picked: the earlier autoplay picks are dropped and a fresh set is made for it.
            playbackQueue.removeAll { it.uri in autoAdded }
            autoAdded.clear()
            needFreshAuto = true
        }
        if (addToHistory) recordLocalPlay(track)
        // Instantly notify player of loading state so buffering spinners show immediately
        player.notifyLoading(track)
        playAttempt++

        val current = playbackState.currentTrack
        if (addToPrevious && current != null && current.uri != track.uri) {
            previousTracks.add(current)
            if (previousTracks.size > 50) previousTracks.removeAt(0)
        }

        playJobHolder[0]?.cancel()
        loading[0] = true
        playJobHolder[0] = coroutineScope.launch {
            val lock = awake()
            var started = false
            var attempt = 0
            // Layar mati: paling banyak 2 kali (pertama + 1 ulang), tiap kali lebih singkat.
            while (!started && attempt < (if (screenOff() && !isOffline(track)) minOf(maxAttempts, 2) else maxAttempts)) {
                val quick = screenOff() && !isOffline(track)
                val loaded = kotlinx.coroutines.withTimeoutOrNull(if (quick) 12_000L else 120_000L) {
                    startStream(track, forceFreshToken = attempt > 0 || maxAttempts < 3)
                } == true
                if (loaded) {
                    // Watchdog: a track still buffering after 20s, or one that errors, is retried.
                    val state = kotlinx.coroutines.withTimeoutOrNull(if (quick) 10_000L else 20_000L) {
                        player.playbackState.first { it.currentTrack?.id == track.id && (!it.isBuffering || it.error != null) }
                    }
                    if (state != null && state.error == null) started = true
                } else {
                    delay(600)
                }
                attempt++
                if (!started) com.shashwat.stopify.player.PlayLog.add("percobaan $attempt gagal untuk '${track.name}' (dimuat=$loaded)")
            }
            // Sengaja tidak di finally: kalau dibatalkan lagu baru, penandanya milik lagu baru itu.
            loading[0] = false
            if (!started) {
                if (screenOff() && !isOffline(track)) {
                    // Tanpa notifikasi: langsung lompat ke offline.
                    val offline = takeOffline(track)
                    if (offline != null) playTrackInternal(offline, userChosen = false)
                    else player.pause()
                } else {
                    player.notifyFailed(track, "Couldn't load this track. Tap play to try again.")
                }
                if (lock.isHeld) lock.release()
                return@launch
            }
            if (resumeAt > 0L) player.seekTo(resumeAt)
            if (lock.isHeld) lock.release()

            if (addToHistory && !com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) && !track.uri.startsWith("youtube:")) {
                launch {
                    client.reportPlaybackToApi(track, 0L, prefs)
                    client.connectService.updateConnectClusterState(
                        track = track,
                        isPlaying = true,
                        positionMs = 0L,
                        deviceId = SpotifyWebClient.getDeviceId(prefs)
                    )
                }
            }
            playbackQueue.firstOrNull()?.takeUnless { com.shashwat.stopify.data.LocalMusic.isLocal(it.uri) || it.uri.startsWith("youtube:") }?.let { nextQ -> launch { client.preResolveTrack(nextQ.uri) } }

        }
    }

    fun playFromYouTube(track: SpotifyTrack, resumeAt: Long, videoId: String? = null, fallback: Boolean = false) {
        playJobHolder[0]?.cancel()
        loading[0] = false
        playJobHolder[0] = coroutineScope.launch {
            player.pause()
            player.notifyLoading(track)
            statusLog = "Mencari '${track.name}' di YouTube..."
            val found = kotlinx.coroutines.withTimeoutOrNull(45_000L) {
                // Default lama dicoba dulu; kalau sudah mati, cari lagi.
                val link = com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(track)?.id
                val own = com.shashwat.stopify.data.YtDefault.get(appContext, track.id)?.id
                val saved = if (fallback) com.shashwat.stopify.data.YtDefault.temp(appContext, track.id) ?: own ?: link
                    else own ?: link ?: com.shashwat.stopify.data.VideoPick.lastUsed(appContext, track)
                if (videoId != null) com.shashwat.stopify.data.YtAudio.find(track, client, videoId)
                    ?.also { com.shashwat.stopify.data.YtDefault.setAuto(appContext, it.video.id, false) }
                else saved?.let { com.shashwat.stopify.data.YtAudio.find(track, client, it) }
                    // Cadangan otomatis tanpa link yang jalan: YouTube 2 dulu.
                    ?: (if (fallback) kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                        try {
                            com.shashwat.stopify.data.YtDownload.linkFor(appContext, track)?.let { com.shashwat.stopify.data.YtAudio.find(track, client, it) }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                    } else null)
                    ?: com.shashwat.stopify.data.YtAudio.find(track, client)
                        ?.also { com.shashwat.stopify.data.YtDefault.setAuto(appContext, it.video.id, true) }
            }
            if (player.playbackState.value.currentTrack?.id != track.id) return@launch
            if (found == null) {
                player.notifyFailed(track, "Audio YouTube tidak didapat. Tap play untuk coba lagi.")
                return@launch
            }
            statusLog = "Memutar '${track.name}' dari YouTube"
            player.setFallback(track.id, !com.shashwat.stopify.data.YtDefault.isAuto(appContext, found.video.id))
            // Suara yang dipilih lewat tombol ganti tetap boleh diganti lagi.
            player.setBackup(track.id, fallback || (videoId != null && player.isBackup(track.id)))
            player.playTrack(track, found.url, "", null)
            if (resumeAt > 0) player.seekTo(resumeAt)
            // Baru dijadikan default kalau suaranya benar-benar bisa dimuat.
            val state = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                player.playbackState.first { it.currentTrack?.id == track.id && (it.error != null || (!it.isBuffering && it.durationMs > 0)) }
            }
            // Pindah karena macet hanya disimpan sementara: putaran berikutnya coba Spotify lagi.
            if (state != null) {
                if (fallback && state.error == null) com.shashwat.stopify.data.YtDefault.saveTemp(appContext, track.id, found.video.id)
                else if (fallback || videoId != null) com.shashwat.stopify.data.YtDefault.clearTemp(appContext, track.id)
            }
            if (!fallback && state != null && state.error == null) {
                com.shashwat.stopify.data.YtDefault.save(appContext, track.id, found.video)
                com.shashwat.stopify.data.YtDefault.clearTemp(appContext, track.id)
                com.shashwat.stopify.data.VideoPick.setLast(appContext, track, found.video.id)
            }
        }
    }

    /** Label sumber diketuk: lagu yang sama dicari di Spotify. */
    fun playFromSpotify(track: SpotifyTrack, resumeAt: Long) {
        playJobHolder[0]?.cancel()
        loading[0] = false
        playJobHolder[0] = coroutineScope.launch {
            // YouTube tetap bunyi selama dicari; baru diganti kalau Spotify ketemu.
            android.widget.Toast.makeText(appContext, "Mencari di Spotify...", android.widget.Toast.LENGTH_SHORT).show()
            statusLog = "Mencari '${track.name}' di Spotify..."
            val url = kotlinx.coroutines.withTimeoutOrNull(30_000L) {
                val uri = if (track.uri.startsWith("spotify:")) track.uri else {
                    fun keyOf(t: SpotifyTrack) = com.shashwat.stopify.data.SongKey.tidy(t)
                        .let { com.shashwat.stopify.data.ListenBrainz.key(it.name, it.artist) }
                    var match: String? = null
                    // Judul YouTube diurai dulu, tiap kemungkinan dicoba.
                    com.shashwat.stopify.data.SongName.prepare(track)
                    for (name in com.shashwat.stopify.data.SongName.candidates(com.shashwat.stopify.data.SongDb.dress(appContext, track))) {
                        val wanted = com.shashwat.stopify.data.SongKey.tidy(name)
                        match = client.searchTracks("${wanted.name} ${wanted.artist}").getOrNull()?.firstOrNull {
                            it.uri.startsWith("spotify:") && keyOf(it) == keyOf(wanted) &&
                                (wanted.durationMs <= 0 || kotlin.math.abs(it.durationMs - wanted.durationMs) <= 7_000)
                        }?.uri
                        if (match != null) break
                    }
                    match
                }
                uri?.let { client.resolveTrackAudioStream(it).getOrNull() }
            }
            if (player.playbackState.value.currentTrack?.id != track.id) return@launch
            if (url == null) {
                // Langkah YouTube pilihan dilewati: cari YouTube 2, lalu YouTube 1. Pilihanmu tidak dihapus.
                android.widget.Toast.makeText(appContext, "Tidak ketemu di Spotify, mencari YouTube lain", android.widget.Toast.LENGTH_SHORT).show()
                val skip = com.shashwat.stopify.data.YtDefault.get(appContext, track.id)?.id
                var found = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                    try {
                        com.shashwat.stopify.data.YtDownload.linkWithout(appContext, track, skip)
                            ?.let { com.shashwat.stopify.data.YtAudio.find(track, client, it) }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                }
                val second = found != null
                if (found == null) found = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                    com.shashwat.stopify.data.YtAudio.find(track, client)
                }?.also { com.shashwat.stopify.data.YtDefault.setAuto(appContext, it.video.id, true) }
                if (player.playbackState.value.currentTrack?.id != track.id) return@launch
                val other = found
                if (other == null) {
                    android.widget.Toast.makeText(appContext, "YouTube lain tidak didapat", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val at = player.playbackState.value.currentPositionMs.takeIf { it > 0L } ?: resumeAt
                playAttempt++
                player.setFallback(track.id, second)
                player.setBackup(track.id, true)
                player.playTrack(track, other.url, "", null)
                if (at > 0L) player.seekTo(at)
                return@launch
            }
            // Default YouTube dilepas supaya lain kali tetap Spotify; link lamanya masih diingat VideoPick.
            com.shashwat.stopify.data.YtDefault.clear(appContext, track.id)
            val token = client.getAccessToken().getOrElse { SpotifyWebClient.FALLBACK_BEARER_TOKEN }
            player.setFallback(track.id, false)
            statusLog = "Playing '${track.name}'"
            // Lanjut dari posisi sekarang, karena lagunya terus jalan selama dicari.
            val at = player.playbackState.value.currentPositionMs.takeIf { it > 0L } ?: resumeAt
            playAttempt++
            player.playTrack(track, url, token, client.customClientToken)
            if (at > 0L) player.seekTo(at)
        }
    }

    // Muter terus lebih lama dari batas di Pengaturan: pindah ke audio YouTube (atau tawarkan dulu)
    LaunchedEffect(Unit) {
        var played: String? = null
        player.playbackState
            .map { s ->
                if (s.isPlaying && !s.isBuffering) played = s.currentTrack?.id
                Triple(s.currentTrack?.id, s.isBuffering || s.error != null, playAttempt)
            }
            .distinctUntilChanged()
            .collectLatest { (id, stalled, _) ->
                if (id == null || !stalled) return@collectLatest
                delay(15_000L) // batas loading sebelum pindah ke audio YouTube
                if (screenOff()) return@collectLatest // diurus pengawas layar mati
                val state = player.playbackState.value
                val track = state.currentTrack ?: return@collectLatest
                if (track.id != id || com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) ||
                    track.uri.startsWith("spotify:episode:") || (FOLLOW_REMOTE && client.connectCluster.value.playingElsewhere)
                ) return@collectLatest
                if (com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext)
                        .getDownloadedAudioFile(track.id) != null ||
                    com.shashwat.stopify.data.YtFiles.uriFor(appContext, track.id) != null
                ) return@collectLatest
                val resumeAt = if (played == track.id) state.currentPositionMs else 0L
                com.shashwat.stopify.player.PlayLog.add("loading lebih dari 15 detik, pindah ke YouTube: '${track.name}'")
                playFromYouTube(track, resumeAt, fallback = true)
            }
    }

    // Gagal memuat saat layar menyala: muat ulang sendiri sekali, baru pesannya dibiarkan.
    LaunchedEffect(Unit) {
        var retried: String? = null
        player.playbackState
            .map { Triple(it.currentTrack?.id, it.error, it.isPlaying) }
            .distinctUntilChanged()
            .collectLatest { (id, error, playing) ->
                // Sudah berhasil bunyi: kegagalan berikutnya boleh dicoba lagi.
                if (playing && error == null) retried = null
                if (id == null || error == null || retried == id) return@collectLatest
                delay(1_500L)
                if (loading[0] || screenOff()) return@collectLatest
                val track = player.playbackState.value.currentTrack ?: return@collectLatest
                retried = id
                com.shashwat.stopify.player.PlayLog.add("COBA ULANG otomatis: '${track.name}'")
                val at = player.playbackState.value.currentPositionMs
                playTrackInternal(track, addToHistory = false, addToPrevious = false, userChosen = false, resumeAt = at)
            }
    }

    // Layar mati dan lagu online macet / error di tengah jalan atau saat pindah otomatis.
    LaunchedEffect(Unit) {
        player.playbackState
            .map { Triple(it.currentTrack?.id, it.isPlaying, it.error) }
            .distinctUntilChanged()
            .collectLatest { (id, isPlaying, error) ->
                if (id == null || isPlaying) return@collectLatest
                // Tunggu sebentar; error langsung ditangani supaya CPU tidak keburu tidur.
                if (error == null) delay(10_000L)
                val state = player.playbackState.value
                val track = state.currentTrack ?: return@collectLatest
                if (track.id != id || loading[0] || !screenOff() || (FOLLOW_REMOTE && client.connectCluster.value.playingElsewhere) ||
                    isOffline(track) || (error == null && !player.isStalled())
                ) return@collectLatest
                playTrackInternal(
                    track, addToHistory = false, addToPrevious = false, userChosen = false,
                    maxAttempts = 1, resumeAt = state.currentPositionMs
                )
            }
    }

    // ---- Antrean per kelompok: isinya hanya dari daftar asal lagu yang dipilih. ----
    val group = remember { PlaybackQueueStore.group }
    var freeMix by remember { mutableStateOf(false) }

    fun songKey(t: SpotifyTrack) = com.shashwat.stopify.data.Liked.key(appContext, t) ?: t.uri

    /** 20 lagu berikutnya dari kelompok (berputar). Kosong kalau kelompoknya cuma 1-3 lagu. */
    fun fromGroup(after: SpotifyTrack): List<SpotifyTrack> {
        // Sedang acak sumber: sambungannya juga acak, tetap dari daftar yang sama.
        if (QueueMix.sourceOn && group.any { it.uri == after.uri }) return group.filter { it.uri != after.uri }.shuffled().take(20)
        if (group.size <= 3) return emptyList()
        val at = group.indexOfFirst { it.uri == after.uri }
        if (at < 0) return emptyList()
        return (group.drop(at + 1) + group.take(at)).take(20)
    }

    /** Tombol "Acak" di Queue: satu sumber dengan lagu yang diputar, dari semua albumnya. */
    var mixing by remember { mutableStateOf(false) }
    suspend fun mixFree() {
        if (mixing) return
        mixing = true
        try {
            val cur = player.playbackState.value.currentTrack
            val mixed = com.shashwat.stopify.data.RandomMix.pick(
                appContext, client, prefs, cur, playbackHistory.toList()
            )
            // Lagu diganti selagi mengambil daftar: hasil lama dibuang.
            if (player.playbackState.value.currentTrack?.uri != cur?.uri) return
            if (mixed.isEmpty()) {
                android.widget.Toast.makeText(appContext, "Tidak ada lagu untuk diacak", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            player.clearPreloadedNext()
            playbackQueue.clear()
            autoAdded.clear()
            group.clear()
            freeMix = true
            QueueMix.sourceOn = false
            isShuffle = false
            playbackQueue.addAll(mixed)
        } finally {
            mixing = false
        }
    }

    /**
     * Tombol acak bawah di Queue: 20 lagu acak hanya dari sumber lagu yang sedang diputar.
     * Diambil dari seluruh isi sumbernya (mis. 50 lagu playlist), bukan cuma 20 yang tampil.
     */
    suspend fun mixSource() {
        val cur = player.playbackState.value.currentTrack ?: return
        val local = com.shashwat.stopify.data.LocalMusic.isLocal(cur.uri)
        val curKey = songKey(cur)
        var source: List<SpotifyTrack> =
            if (group.size > 1 && group.any { songKey(it) == curKey }) group.toList() else emptyList()
        if (source.isEmpty() && local) {
            val all = com.shashwat.stopify.data.LocalMusic.cached.ifEmpty {
                runCatching { com.shashwat.stopify.data.LocalMusic.load(appContext) }.getOrDefault(emptyList())
            }
            // Daftar asal terakhir (tab All atau folder); kalau lagu ini bukan dari sana, pakai semua.
            val kept = prefs?.getStringSet("local_group", null).orEmpty()
            source = if (cur.uri in kept) all.filter { it.uri in kept } else all
        }
        // Aplikasi sempat ditutup: ambil lagi isi playlist asalnya.
        if (source.isEmpty() && !local && prefs != null) {
            com.shashwat.stopify.data.PlaylistRemoval.sourceOf(prefs, cur.uri)?.let { (uri, _) ->
                source = kotlinx.coroutines.withTimeoutOrNull(8_000L) {
                    client.fetchPlaylistDetails(uri, prefs).getOrNull()?.tracks
                }.orEmpty()
            }
        }
        val offline = com.shashwat.stopify.data.Offline.active
        val pool = source.filter {
            it.isPlayable && com.shashwat.stopify.data.LocalMusic.isLocal(it.uri) == local && (!offline || local || isOffline(it))
        }.distinctBy { songKey(it) }
        val mixed = pool.filter { songKey(it) != curKey }.shuffled().take(20)
        if (mixed.isEmpty()) {
            android.widget.Toast.makeText(appContext, "Tidak ada daftar sumber untuk diacak", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        player.clearPreloadedNext()
        playbackQueue.clear()
        autoAdded.clear()
        group.clear()
        group.addAll(pool)
        freeMix = false
        isShuffle = false
        QueueMix.sourceOn = true
        playbackQueue.addAll(mixed)
    }

    SideEffect {
        QueueMix.run = { coroutineScope.launch { mixFree() } }
        QueueMix.runSource = { coroutineScope.launch { mixSource() } }
        QueueMix.repeat = { isRepeat }
        QueueMix.toggleRepeat = { isRepeat = !isRepeat }
        QueueMix.play = { index ->
            if (index in playbackQueue.indices) playTrackInternal(playbackQueue.removeAt(index), userChosen = false)
        }
    }

    fun playNextTrack() {
        if (playbackQueue.isEmpty()) {
            val cur = playbackState.currentTrack
            if (freeMix) {
                coroutineScope.launch {
                    mixFree()
                    if (playbackQueue.isNotEmpty()) playNextTrack()
                }
                return
            }
            cur?.let { playbackQueue.addAll(fromGroup(it)) }
        }
        if (playbackQueue.isNotEmpty()) {
            val next = playbackQueue.removeAt(if (isShuffle) playbackQueue.indices.random() else 0)
            playTrackInternal(next, userChosen = false)
            // Pre-resolve subsequent track
            playbackQueue.firstOrNull()?.let { nextNext ->
                coroutineScope.launch { client.preResolveTrack(nextNext.uri) }
            }
        } else {
            val current = playbackState.currentTrack
            if (current != null && isAutoQueueEnabled && com.shashwat.stopify.data.Offline.active) {
                takeOffline(current)?.let { playTrackInternal(it, userChosen = false) }
                return
            }
            if (current != null && isAutoQueueEnabled && current.uri.startsWith("youtube:")) {
                coroutineScope.launch {
                    mixFree()
                    if (playbackQueue.isNotEmpty()) playNextTrack()
                }
                return
            }
            if (current != null && isAutoQueueEnabled && !com.shashwat.stopify.data.LocalMusic.isLocal(current.uri)) {
                statusLog = "Autoqueue fetching next tracks for '${current.artist}'..."
                coroutineScope.launch {
                    val autoTracks = client.fetchAutoplayQueue(current, (playbackHistory.take(30) + previousTracks.takeLast(20)).map { it.uri }.toSet())
                    val filtered = autoTracks.filter { it.uri != current.uri }
                    if (filtered.isNotEmpty()) {
                        val next = filtered.first()
                        if (filtered.size > 1) {
                            playbackQueue.addAll(filtered.drop(1))
                            playbackQueue.firstOrNull()?.let { client.preResolveTrack(it.uri) }
                        }
                        playTrackInternal(next, userChosen = false)
                    }
                }
            }
        }
    }

    fun playPreviousTrack() {
        if (player.playbackState.value.currentPositionMs > 3000L) {
            player.seekTo(0L)
            return
        }
        while (com.shashwat.stopify.data.Offline.active && previousTracks.isNotEmpty() && !isOffline(previousTracks.last())) {
            previousTracks.removeAt(previousTracks.lastIndex)
        }
        if (previousTracks.isNotEmpty()) {
            val prev = previousTracks.removeAt(previousTracks.lastIndex)
            playTrackInternal(prev, addToPrevious = false, userChosen = false)
        } else {
            player.seekTo(0L)
        }
    }

    // File lagu dihapus: keluarkan dari antrean dan riwayat, lanjut ke lagu berikutnya bila sedang diputar
    DisposableEffect(player) {
        com.shashwat.stopify.data.LocalMusic.onDeleted = { uri ->
            playJobHolder[0]?.takeIf { player.playbackState.value.currentTrack?.uri == uri }?.cancel()
            player.clearPreloadedNext()
            playbackQueue.removeAll { it.uri == uri }
            if (player.playbackState.value.currentTrack?.uri == uri) {
                if (playbackQueue.isNotEmpty()) playNextTrack() else player.stopAndClear()
            }
            previousTracks.removeAll { it.uri == uri }
            playbackHistory.removeAll { it.uri == uri }
            prefs?.let { SpotifyHistoryManager.saveLocal(it, playbackHistory.toList()) }
        }
        onDispose { }
    }

    // Autoqueue and history scrobble on track completion hook
    DisposableEffect(player) {
        player.onTrackCompleted = { completedTrack ->
            coroutineScope.launch {
                if (isRepeat) {
                    playTrackInternal(completedTrack, addToHistory = false, addToPrevious = false, userChosen = false)
                    return@launch
                }
                if (!com.shashwat.stopify.data.LocalMusic.isLocal(completedTrack.uri) && !completedTrack.uri.startsWith("youtube:")) launch {
                    client.reportPlaybackToApi(completedTrack, completedTrack.durationMs, prefs, isFinished = true)
                }
                if (playbackQueue.isEmpty() && !freeMix && fromGroup(completedTrack).isEmpty() && isAutoQueueEnabled &&
                    !com.shashwat.stopify.data.Offline.active && !completedTrack.uri.startsWith("spotify:episode:") &&
                    !completedTrack.uri.startsWith("youtube:")
                ) {
                    // Playlist habis: berhenti dulu, siapkan 20 lagu berikutnya.
                    player.pause()
                    player.seekTo(0L)
                    fillRequest++
                    return@launch
                }
                playNextTrack()
            }
        }
        player.onSkipToNext = {
            playNextTrack()
        }
        player.onLoveFromNotification = onToggleFavoriteLambda
        player.onSkipToPrevious = {
            playPreviousTrack()
        }
        player.onNearEnd = { cur ->
            coroutineScope.launch {
                if (isRepeat || (FOLLOW_REMOTE && client.connectCluster.value.playingElsewhere)) return@launch
                var next: SpotifyTrack? = if (playbackQueue.isNotEmpty()) {
                    if (isShuffle) playbackQueue.random() else playbackQueue.first()
                } else null
                if (next == null && isAutoQueueEnabled && cur.uri.startsWith("spotify:episode:")) {
                    val auto = client.fetchAutoplayQueue(cur, (playbackHistory.take(30) + previousTracks.takeLast(20)).map { it.uri }.toSet())
                        .filter { it.uri != cur.uri }
                    if (auto.isNotEmpty()) {
                        playbackQueue.addAll(auto)
                        next = auto.first()
                    }
                }
                val n = next ?: return@launch
                if (n.uri in likedPlay && !n.uri.startsWith("spotify:") &&
                    !com.shashwat.stopify.data.LocalMusic.isLocal(n.uri) && !isOffline(n)) return@launch
                val local = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext).getDownloadedAudioFile(n.id)
                player.setFallback(n.id, false)
                player.setBackup(n.id, false)
                var url: String? = if (com.shashwat.stopify.data.LocalMusic.isLocal(n.uri)) n.uri
                else if (local != null) android.net.Uri.fromFile(local).toString()
                else com.shashwat.stopify.data.YtFiles.uriFor(appContext, n.id)?.toString()
                    ?: ((if (n.uri.startsWith("youtube:")) com.shashwat.stopify.data.YtDefault.get(appContext, n.id) else null) ?: com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(n))
                    ?.let { saved ->
                        com.shashwat.stopify.data.YtAudio.find(n, client, saved.id)?.url
                            ?.also { player.setFallback(n.id, !com.shashwat.stopify.data.YtDefault.isAuto(appContext, saved.id)) }
                    }
                    ?: client.resolveTrackAudioStream(n.uri).getOrNull()
                    ?: if (!n.uri.startsWith("spotify:")) null else {
                        SpotifyTokenManager.awaitTokenRefresh(appContext, client)
                        client.resolveTrackAudioStream(n.uri).getOrNull()
                    }
                // Spotify gagal: YouTube disiapkan dari sekarang, jangan menunggu lagunya habis dulu.
                if (url == null && !com.shashwat.stopify.data.LocalMusic.isLocal(n.uri) &&
                    !n.uri.startsWith("spotify:episode:") && !com.shashwat.stopify.data.Offline.active &&
                    com.shashwat.stopify.data.WifiGate.allowed
                ) {
                    var second = true
                    var found = com.shashwat.stopify.data.YtDefault.temp(appContext, n.id)?.let { id ->
                        kotlinx.coroutines.withTimeoutOrNull(10_000L) { com.shashwat.stopify.data.YtAudio.find(n, client, id) }
                    }
                    var chosen = false
                    if (found == null) found = com.shashwat.stopify.data.YtDefault.get(appContext, n.id)?.let { saved ->
                        kotlinx.coroutines.withTimeoutOrNull(15_000L) { com.shashwat.stopify.data.YtAudio.find(n, client, saved.id) }
                    }?.also { chosen = true; com.shashwat.stopify.data.YtDefault.clearTemp(appContext, n.id) }
                    if (found == null) found = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                        try {
                            com.shashwat.stopify.data.YtDownload.linkFor(appContext, n)
                                ?.let { com.shashwat.stopify.data.YtAudio.find(n, client, it) }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                    }
                    if (found == null) {
                        second = false
                        found = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                            com.shashwat.stopify.data.YtAudio.find(n, client)
                        }
                    }
                    url = found?.url
                    found?.let {
                        if (!second) com.shashwat.stopify.data.YtDefault.setAuto(appContext, it.video.id, true)
                        second = !com.shashwat.stopify.data.YtDefault.isAuto(appContext, it.video.id)
                        if (!chosen) com.shashwat.stopify.data.YtDefault.saveTemp(appContext, n.id, it.video.id)
                    }
                    if (url != null) {
                        player.setFallback(n.id, second)
                        player.setBackup(n.id, true)
                    }
                }
                val ready = url ?: return@launch
                // Selagi dicari, lagu sudah ganti atau lagu ini dikeluarkan dari antrean: batal.
                if (player.playbackState.value.currentTrack?.id == cur.id && playbackQueue.any { it.uri == n.uri }) {
                    val token = client.getAccessToken().getOrElse { SpotifyWebClient.FALLBACK_BEARER_TOKEN }
                    player.prepareNext(dress(n), ready, token, client.customClientToken)
                }
            }
        }
        player.onAutoAdvanced = { finished, started ->
            val idx = playbackQueue.indexOfFirst { it.uri == started.uri }
            if (idx >= 0) playbackQueue.removeAt(idx)
            previousTracks.add(finished)
            if (previousTracks.size > 50) previousTracks.removeAt(0)
            recordLocalPlay(started)
            coroutineScope.launch {
                if (!com.shashwat.stopify.data.LocalMusic.isLocal(finished.uri) && !finished.uri.startsWith("youtube:")) client.reportPlaybackToApi(finished, finished.durationMs, prefs, isFinished = true)
                if (!com.shashwat.stopify.data.LocalMusic.isLocal(started.uri) && !started.uri.startsWith("youtube:")) client.reportPlaybackToApi(started, 0L, prefs)
            }
        }
        // Callbacks stay registered when the activity goes away: playback must keep advancing with the screen off.
        onDispose { player.onLoveFromNotification = null }
    }

    val autoTrack = playbackState.currentTrack

    // Playlist baru yang isinya kurang dari 5: dilengkapi acak sampai 20, campuran lokal dan online.
    // Hanya saat diminta (fillRequest), jadi antrean yang sedang berkurang tidak diisi terus.
    LaunchedEffect(fillRequest) {
        if (fillRequest == 0) return@LaunchedEffect
        delay(600) // tunggu pemanggil selesai menyusun antreannya
        val cur = player.playbackState.value.currentTrack ?: return@LaunchedEffect
        if (!isAutoQueueEnabled || cur.uri.startsWith("spotify:episode:") || playbackQueue.size >= 5) return@LaunchedEffect
        if (freeMix || ((group.size > 3 || QueueMix.sourceOn) && group.any { it.uri == cur.uri })) return@LaunchedEffect
        val curLocal = com.shashwat.stopify.data.LocalMusic.isLocal(cur.uri)
        val network = appContext.getSystemService(android.net.ConnectivityManager::class.java)
        val connected = network.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val used = (playbackQueue.map { it.uri } + cur.uri).toSet()
        // Yang baru saja diputar ditaruh belakangan.
        val recent = previousTracks.takeLast(40).map { it.uri }.toSet()
        val usedKeys = (playbackQueue + cur).map { songKey(it) }.toSet()
        fun mixed(list: List<SpotifyTrack>) = list.filter {
            it.uri !in used && songKey(it) !in usedKeys && com.shashwat.stopify.data.LocalMusic.isLocal(it.uri) == curLocal &&
                it.uri.startsWith("youtube:") == cur.uri.startsWith("youtube:")
        }.distinctBy { songKey(it) }
            .shuffled().sortedBy { it.uri in recent }
        val local = mixed(com.shashwat.stopify.data.LocalMusic.cached.ifEmpty {
            runCatching { com.shashwat.stopify.data.LocalMusic.load(appContext) }.getOrDefault(emptyList())
        })
        val suggested = if (connected && !com.shashwat.stopify.data.LocalMusic.isLocal(cur.uri)) {
            runCatching { client.fetchAutoplayQueue(cur, recent) }.getOrDefault(emptyList())
        } else emptyList()
        val online = if (connected) mixed(suggested + playbackHistory.filter { it.uri.startsWith("spotify:track:") }) else emptyList()
        val need = (20 - playbackQueue.size).coerceAtLeast(0)
        val added = (if (curLocal) local else online).take(need)
        autoAdded.addAll(added.map { it.uri })
        playbackQueue.addAll(added)
    }

    /**
     * Plays a list (album, playlist, artist top songs, podcast episodes) from [startIndex]: the songs after it
     * become the queue in order (shuffled when asked), so the rest of the context plays before autoplay takes over.
     */
    fun playContext(tracks: List<SpotifyTrack>, startIndex: Int, shuffle: Boolean) {
        val start = tracks.getOrNull(startIndex)?.takeIf { it.isPlayable }
            ?: tracks.firstOrNull { it.isPlayable } ?: return
        val local = com.shashwat.stopify.data.LocalMusic.isLocal(start.uri)
        val startKey = songKey(start)
        // Satu jenis saja (offline atau online), tanpa lagu kembar.
        val saved = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(appContext)
        val allOnPhone = tracks.all { com.shashwat.stopify.data.LocalMusic.isLocal(it.uri) || saved.isDownloaded(it.id) }
        val playable = tracks.filter {
            it.isPlayable && (allOnPhone || com.shashwat.stopify.data.LocalMusic.isLocal(it.uri) == local) &&
                (it.uri == start.uri || songKey(it) != startKey)
        }.distinctBy { songKey(it) }
        val first = if (shuffle) playable.random() else playable.first { songKey(it) == startKey }
        val at = playable.indexOf(first)
        val rest = if (shuffle) playable.filter { it != first }.shuffled() else playable.drop(at + 1) + playable.take(at)
        freeMix = false
        QueueMix.sourceOn = false
        if (local) prefs?.edit()?.putStringSet("local_group", playable.map { it.uri }.toSet())?.apply()
        group.clear()
        // Saat diacak, sambungan antrean setelah 20 lagu juga mengikuti urutan acak yang sama.
        group.addAll(if (shuffle) listOf(first) + rest else playable)
        playbackQueue.clear()
        autoAdded.clear() // isi grup ini pilihan pengguna, jangan dibuang sebagai isian otomatis
        playbackQueue.addAll(rest.take(20))
        playTrackInternal(first)
    }

    // Web YT Music dipanaskan setelah aplikasi tampil, supaya tabnya langsung siap.
    val warmContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_500L)
        runCatching { com.shashwat.stopify.ui.player.warmCoverShelf(warmContext) }
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000L)
    }

    // Play dan love dari web player Spotify diteruskan ke pemutar aplikasi.
    SideEffect {
        com.shashwat.stopify.ui.screens.SpotifyLink.client = client
        com.shashwat.stopify.ui.screens.SpotifyLink.openAlbum = { viewingAlbumUri = it }
        com.shashwat.stopify.ui.screens.SpotifyLink.isLiked = { isLiked(it) }
        com.shashwat.stopify.ui.screens.SpotifyLink.onPlayContext = { list, index, shuffle ->
            isShuffle = false
            playContext(list, index, shuffle)
        }
        com.shashwat.stopify.ui.screens.YtMusicLink.onPlay = { list, index ->
            isShuffle = false
            playContext(list, index, false)
        }
        com.shashwat.stopify.ui.screens.YtMusicLink.onPlayNext = { playbackQueue.add(0, it) }
        com.shashwat.stopify.ui.screens.YtMusicLink.onAddQueue = { playbackQueue.add(it) }
        com.shashwat.stopify.ui.screens.YtMusicLink.isLiked = { isLiked(it) }
        com.shashwat.stopify.ui.screens.YtMusicLink.onLike = onToggleFavoriteLambda
        com.shashwat.stopify.ui.screens.SpotifyLink.onPlay = { list, index ->
            isShuffle = false
            playContext(list, index, false)
        }
        com.shashwat.stopify.ui.screens.SpotifyLink.onLike = { track, liked ->
            if (isLiked(track) != liked) onToggleFavoriteLambda(track)
        }
    }

    /**
     * Resolves and plays or opens any media item.
     * Songs and albums clicked on Home play immediately!
     */
    fun playMediaItem(item: SpotifyMediaItem, autoPlayAlbums: Boolean = false) {
        if (item.uri.contains(":track:") || item.type == SpotifyItemType.TRACK) {
            playTrackInternal(item.toTrack())
            return
        }
        if (item.uri.contains(":episode:") || item.type == SpotifyItemType.EPISODE) {
            playTrackInternal(item.toTrack().copy(artist = item.subtitle, album = item.subtitle))
            return
        }
        if (item.uri.contains(":show:") || item.type == SpotifyItemType.PODCAST) {
            viewingShowUri = item.uri
            viewingShowName = item.name
            viewingShowCover = item.coverUrl
            return
        }
        if (item.uri.contains(":artist:") || item.type == SpotifyItemType.ARTIST) {
            viewingArtistUri = item.uri
            viewingArtistName = item.name
            viewingArtistCover = item.coverUrl
            return
        }
        if (item.uri.contains(":playlist:") || item.uri.startsWith("spotify:user:") || item.type == SpotifyItemType.PLAYLIST) {
            viewingPlaylistUri = item.uri
            return
        }
        if (item.uri.contains(":album:") || item.type == SpotifyItemType.ALBUM) {
            if (!autoPlayAlbums) {
                // Tapping an album opens its screen (track list + Play all); it never starts playback by itself.
                viewingAlbumUri = item.uri
                return
            }
            coroutineScope.launch {
                statusLog = "Playing '${item.name}'..."
                val albumRes = client.fetchAlbumDetails(item.uri)
                if (albumRes.isSuccess) {
                    val album = albumRes.getOrThrow()
                    if (album.tracks.isNotEmpty()) {
                        playContext(album.tracks, 0, false)
                        return@launch
                    }
                }
                viewingAlbumUri = item.uri
            }
            return
        }
        statusLog = "Selected: ${item.name}"
    }

    // Seeking right after a stream is started is lost; wait until the track is loaded first.
    suspend fun seekWhenReady(trackId: String, ms: Long) {
        if (ms <= 0L) return
        kotlinx.coroutines.withTimeoutOrNull(20_000L) {
            player.playbackState.first { it.currentTrack?.id == trackId && !it.isBuffering && it.durationMs > 0 && it.error == null }
        }
        player.seekTo(ms)
    }

    // Gagal memutar: coba lagi sendiri 3 kali, lalu lanjut ke lagu berikutnya.
    val retries = remember { mutableMapOf<String, Int>() }
    var skipped by remember { mutableIntStateOf(0) }
    LaunchedEffect(playbackState.currentTrack?.id, playbackState.error, playAttempt) {
        val track = playbackState.currentTrack ?: return@LaunchedEffect
        if (playbackState.error == null || (FOLLOW_REMOTE && client.connectCluster.value.playingElsewhere)) return@LaunchedEffect
        val tried = retries[track.id] ?: 0
        delay(2000L * (tried + 1))
        // Pemuatan yang masih berjalan punya percobaan ulangnya sendiri.
        if (playJobHolder[0]?.isActive == true) playJobHolder[0]?.join()
        val now = player.playbackState.value
        if (now.currentTrack?.id != track.id || now.error == null) return@LaunchedEffect
        if (tried < 3) {
            retries[track.id] = tried + 1
            val position = now.currentPositionMs
            playTrackInternal(track, addToHistory = false, addToPrevious = false, userChosen = false)
            // Lanjut dari posisi terakhir; dijalankan terpisah karena efek ini berganti saat memuat ulang.
            if (position > 0L) coroutineScope.launch { seekWhenReady(track.id, position) }
        } else if (playbackQueue.isNotEmpty() && skipped < 3) {
            // Dibatasi 3 lagu berturut-turut, supaya antrean tidak habis saat internet mati.
            skipped++
            retries.remove(track.id)
            playNextTrack()
        }
    }
    // Sudah benar-benar berbunyi: hitungan percobaan diulang dari nol.
    LaunchedEffect(playbackState.currentTrack?.id, playbackState.isPlaying) {
        if (!playbackState.isPlaying) return@LaunchedEffect
        delay(5000)
        playbackState.currentTrack?.let { retries.remove(it.id) }
        skipped = 0
    }

    // Spotify Connect Remote Control sync (handles play/pause/seek/skip from browser, desktop, phone)
    DisposableEffect(client, player) {
        client.onRemoteCommandListener = object : SpotifyRemoteCommandListener {
            override fun onPlay(contextUri: String?, trackUri: String?, seekToMs: Long?) {
                coroutineScope.launch {
                    val target = trackUri ?: contextUri
                    if (!target.isNullOrEmpty()) {
                        if (target.contains(":track:")) {
                            val remoteTrack = SpotifyTrack(
                                id = target.removePrefix("spotify:track:"),
                                uri = target,
                                name = "Playing via Spotify Connect",
                                artist = "",
                                album = "",
                                coverUrl = null,
                                durationMs = 0L,
                                isPlayable = true
                            )
                            client.invalidateConnectPlay()
                            playTrackInternal(remoteTrack)
                            seekToMs?.let { seekWhenReady(remoteTrack.id, it) }
                        } else {
                            playMediaItem(SpotifyMediaItem(
                                id = target.substringAfterLast(":"),
                                uri = target,
                                name = "Remote Context",
                                subtitle = "",
                                coverUrl = null,
                                type = if (target.contains(":album:")) SpotifyItemType.ALBUM else SpotifyItemType.PLAYLIST
                            ), autoPlayAlbums = true)
                        }
                    } else {
                        player.play()
                    }
                }
            }

            override fun onPause() {
                player.pause()
            }

            override fun onResume() {
                player.play()
            }

            override fun onSeekTo(positionMs: Long) {
                player.seekTo(positionMs)
            }

            override fun onSkipNext() {
                playNextTrack()
            }

            override fun onSkipPrev() {
                playPreviousTrack()
            }

            override fun onSetVolume(fraction: Float) {
                player.setVolume(fraction)
            }
        }

        if (!FOLLOW_REMOTE) client.onRemoteCommandListener = null

        onDispose {
            client.onRemoteCommandListener = null
        }
    }

    // Tell Spotify when playback is paused or resumed (what other devices show). Spotify's own player does
    // this with the same state report as its progress updates; the first start is reported on load.
    var lastReportedPlaying by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(playbackState.isPlaying, playbackState.currentTrack?.uri, playbackState.isBuffering) {
        val t = playbackState.currentTrack ?: return@LaunchedEffect
        if ((FOLLOW_REMOTE && client.connectCluster.value.playingElsewhere) || playbackState.isBuffering) return@LaunchedEffect
        val prev = lastReportedPlaying
        lastReportedPlaying = playbackState.isPlaying
        if (prev == null || prev == playbackState.isPlaying) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            client.reportPauseState(t, player.playbackState.value.currentPositionMs, paused = !playbackState.isPlaying)
        }
    }

    // Home loads silently. Existing content is never cleared or replaced by a spinner;
    // failures retry quietly in the background with backoff.
    fun loadHome(force: Boolean = false) {
        if (isHomeLoading) return
        if (homeData != null && !force) return
        isHomeLoading = true
        coroutineScope.launch {
            var attempt = 0
            while (attempt < 4) {
                val res = client.fetchHomeSections()
                if (res.isSuccess) {
                    val fresh = res.getOrThrow()
                    if (fresh.sections.isNotEmpty() || homeData == null) homeData = fresh
                    break
                }
                attempt++
                delay(1500L * attempt)
            }
            mergeRemoteHistory()
            isHomeLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadHome()
    }

    // A fresh token only retries Home when it never loaded; it never reloads visible content.
    LaunchedEffect(Unit) {
        SpotifyTokenManager.tokenRefreshEvents.collect {
            if (homeData == null) loadHome()
        }
    }

    val searchJob = remember { arrayOf<kotlinx.coroutines.Job?>(null) }
    fun performSearch(query: String) {
        searchJob[0]?.cancel()
        if (query.isBlank()) {
            searchResults = emptyList()
            isSearchLoading = false
            return
        }
        isSearchLoading = true
        searchJob[0] = coroutineScope.launch {
            val res = client.searchMulti(query, null)
            if (res.isSuccess) {
                searchResults = res.getOrThrow()
            }
            isSearchLoading = false
        }
    }

    // Sub-screens stack in the order they were opened: whichever opened last sits on top (an album opened from
    // an artist page must cover it, and back must close it first).
    val zCounter = remember { intArrayOf(0) }
    val settingsZ = remember(viewingSettings) { if (viewingSettings) ++zCounter[0] else 0 }
    val albumZ = remember(viewingAlbumUri) { if (viewingAlbumUri != null) ++zCounter[0] else 0 }
    val playlistZ = remember(viewingPlaylistUri) { if (viewingPlaylistUri != null) ++zCounter[0] else 0 }
    val artistZ = remember(viewingArtistUri) { if (viewingArtistUri != null) ++zCounter[0] else 0 }
    val recentsZ = remember(viewingRecents) { if (viewingRecents) ++zCounter[0] else 0 }
    val showZ = remember(viewingShowUri) { if (viewingShowUri != null) ++zCounter[0] else 0 }

    // Back handling
    BackHandler(enabled = viewingShowUri != null || viewingRecents || viewingSettings || viewingAlbumUri != null || viewingPlaylistUri != null || viewingArtistUri != null) {
        val top = maxOf(maxOf(settingsZ, albumZ), maxOf(maxOf(playlistZ, artistZ), maxOf(recentsZ, showZ)))
        when (top) {
            showZ -> viewingShowUri = null
            recentsZ -> viewingRecents = false
            settingsZ -> viewingSettings = false
            albumZ -> viewingAlbumUri = null
            playlistZ -> viewingPlaylistUri = null
            else -> viewingArtistUri = null
        }
    }

    // Registered after the other handlers so back closes the full player first
    // File musik dari "Buka dengan": langsung diputar.
    LaunchedEffect(com.shashwat.stopify.data.ExternalOpen.pending) {
        val uri = com.shashwat.stopify.data.ExternalOpen.pending ?: return@LaunchedEffect
        val opened = com.shashwat.stopify.data.ExternalOpen.resolve(appContext, uri)
        // File di luar pustaka tidak masuk riwayat: izin membacanya hanya sementara.
        playTrackInternal(opened.track, addToHistory = opened.inLibrary)
        showFullPlayer = true
        com.shashwat.stopify.data.ExternalOpen.pending = null
    }

    BackHandler(enabled = showFullPlayer && (playbackState.currentTrack != null || playbackHistory.isNotEmpty())) { showFullPlayer = false }

    // ── Spotify Connect sync ──────────────────────────────────────────────────
    // Keep the Dealer socket up while signed in, mirror what other devices play, and let the user move playback.
    val cluster by client.connectCluster.collectAsState()
    var showDevices by remember { mutableStateOf(false) }
    var localPlayStartedAt by remember { mutableLongStateOf(0L) }
    var remoteTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val remoteNow = if (FOLLOW_REMOTE && cluster.playingElsewhere) cluster.nowPlaying else null
    val remoteDeviceName = if (FOLLOW_REMOTE && cluster.playingElsewhere) cluster.activeDevice?.name else null

    LaunchedEffect(client.customCookies) {
        if (SpotifyWebClient.hasValidSpDc(client.customCookies)) {
            val token = client.getAccessToken().getOrNull()
            if (token != null) client.ensureDeviceRegistered(token)
        }
    }
    LaunchedEffect(playbackState.isPlaying) {
        if (playbackState.isPlaying) localPlayStartedAt = System.currentTimeMillis()
    }
    // Another device took over: stop here instead of playing two things at once.
    LaunchedEffect(cluster.activeDeviceId) {
        // Web player tersembunyi milik aplikasi sendiri (dipakai ambil token, mis. saat cari lirik)
        // bukan "perangkat lain": lagunya jangan dijeda karena itu.
        if (FOLLOW_REMOTE && cluster.playingElsewhere && cluster.activeDeviceId != client.webPlayerDeviceId && playbackState.isPlaying &&
            System.currentTimeMillis() - localPlayStartedAt > 6000L
        ) {
            player.pause()
            statusLog = "Playing on ${cluster.activeDevice?.name ?: "another device"}"
        }
    }
    LaunchedEffect(remoteNow?.isPlaying, remoteNow?.trackUri) {
        while (remoteNow?.isPlaying == true) {
            remoteTick = System.currentTimeMillis()
            delay(500)
        }
    }
    val remoteTrack = remember(remoteNow?.trackUri, remoteNow?.title, remoteNow?.coverUrl) {
        remoteNow?.let {
            SpotifyTrack(
                id = it.trackUri.substringAfterLast(":"),
                uri = it.trackUri,
                name = it.title.ifBlank { "Playing on another device" },
                artist = it.artist,
                album = "",
                coverUrl = it.coverUrl,
                durationMs = it.durationMs
            )
        }
    }
    val dbRevision = com.shashwat.stopify.data.SongDb.revision
    val localNow = remember(playbackState.currentTrack, dbRevision) { playbackState.currentTrack?.let { dress(it) } }
    val lastPlayed = remember(playbackState.currentTrack == null, dbRevision) {
        com.shashwat.stopify.player.LastPlayed.track(appContext)?.let { dress(it) }
    }
    val uiTrack: SpotifyTrack? = remoteTrack ?: localNow ?: lastPlayed
        ?: remember(playbackHistory.firstOrNull(), dbRevision) { playbackHistory.firstOrNull()?.let { dress(it) } }
    val uiPlayback: PlaybackState = if (remoteNow != null && remoteTrack != null) {
        PlaybackState(
            currentTrack = remoteTrack,
            isPlaying = remoteNow.isPlaying,
            currentPositionMs = remoteNow.livePositionMs(remoteTick),
            durationMs = remoteNow.durationMs
        )
    } else if (localNow == null && lastPlayed != null) {
        PlaybackState(
            currentPositionMs = com.shashwat.stopify.player.LastPlayed.position(appContext, lastPlayed.id),
            durationMs = lastPlayed.durationMs
        )
    } else playbackState.copy(currentTrack = localNow)
    // Dipanggil di dalam slot pemutar, sehingga hanya pemutar yang digambar ulang saat posisi berubah.
    fun atLivePosition(base: PlaybackState): PlaybackState =
        if ((remoteNow != null && remoteTrack != null) || (localNow == null && lastPlayed != null)) base
        else base.copy(currentPositionMs = livePlayback.value.currentPositionMs)
    val remoteId = cluster.activeDeviceId

    fun playOrResume(track: SpotifyTrack) {
        val loading = playJobHolder[0]?.isActive == true && playbackState.currentTrack != null
        if (playbackState.currentTrack == null || playbackState.error != null ||
            (!loading && !player.hasLoaded(track.id))
        ) {
            // Aplikasi baru dibuka lagi: muat ulang lagunya lalu lanjut dari posisi terakhir.
            val position = com.shashwat.stopify.player.LastPlayed.position(appContext, track.id)
            playTrackInternal(track, addToHistory = false, addToPrevious = false, userChosen = false)
            if (position > 0L) coroutineScope.launch { seekWhenReady(track.id, position) }
        } else player.togglePlayPause()
    }

    fun remote(block: suspend (String) -> Unit) {
        val id = remoteId ?: return
        coroutineScope.launch { block(id) }
    }

    fun selectDevice(d: ConnectDevice) {
        showDevices = false
        if (d.isActive) return
        coroutineScope.launch {
            if (d.isSelf) {
                // Pull playback back to this phone from whichever device has it.
                val rt = remoteTrack
                val pos = remoteNow?.livePositionMs() ?: 0L
                val wasPlaying = remoteNow?.isPlaying == true
                remoteId?.let { client.connectControl.pause(it) }
                if (rt != null) {
                    // Forget the earlier "play" command for this song, so Spotify makes this device the active one again.
                    client.invalidateConnectPlay()
                    playTrackInternal(rt, addToHistory = false, addToPrevious = false, userChosen = false)
                    seekWhenReady(rt.id, pos)
                    if (!wasPlaying) player.pause()
                }
            } else {
                val ok = client.connectControl.transfer(d.id, playbackState.isPlaying)
                if (ok) {
                    client.invalidateConnectPlay()
                    if (playbackState.isPlaying) player.pause()
                    statusLog = "Playing on ${d.name}"
                } else statusLog = "Could not reach ${d.name}"
            }
        }
    }

    val backdrop = rememberBackdrop(MaterialTheme.colorScheme.background)

    CompositionLocalProvider(LocalBackdrop provides backdrop) {
        Box(
            modifier = modifier.fillMaxSize()
        ) {
        // Content container that serves as the backdrop source for glass surfaces
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (com.shashwat.stopify.ui.screens.MapOnScreen.active) Modifier
                    else Modifier.layerBackdrop(backdrop)
                )
        ) {
            // Main Tab Content
        when (currentTab) {
            NavigationTab.SEARCH -> {
                SimpSearchScreen(
 onPlayList = { l, i -> playContext(l, i, false) },
                    searchQuery = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = { performSearch(it) },
                    searchResults = searchResults,
                    isSearching = isSearchLoading,
                    playbackState = playbackState,
                    onMediaItemClick = { playMediaItem(it) },
                    onPlayTrack = { playTrackInternal(it) },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewAlbum = { viewingAlbumUri = it },
                    onViewArtist = { artistUri, artistName ->
                        viewingArtistUri = artistUri
                        viewingArtistName = artistName
                        viewingArtistCover = null
                    },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavorite = { isLiked(it) }
                )
            }
            NavigationTab.LIBRARY -> {
                SimpLibraryScreen(
                    homeData = homeData,
                    onRefresh = { loadHome(force = true) },
                    onOpenRecents = { recentsIsMost = false; viewingRecents = true },
                    onOpenMostPlayed = { recentsIsMost = true; viewingRecents = true },
                    onPlayLocal = { list, index -> playContext(list, index, false) },
                    onPlayRecentRow = { list, index ->
                        likedPlay.addAll(list.map { it.uri })
                        playContext(list, index, false)
                    },
                    client = client,
                    playbackHistory = playbackHistory,
                    playbackState = playbackState,
                    onOpenSettings = { viewingSettings = true },
                    onPlayTrack = { playTrackInternal(it) },
                    onPlayCollection = { uri, name ->
                        if (uri.contains(":track:")) {
                            // If track uri, play directly!
                            val tr = SpotifyTrack(
                                id = uri.substringAfterLast(":"),
                                uri = uri,
                                name = name,
                                artist = "",
                                album = "",
                                coverUrl = null,
                                durationMs = 0L
                            )
                            playTrackInternal(tr)
                        } else if (uri.contains(":album:")) {
                            viewingAlbumUri = uri
                        } else if (uri.contains(":artist:")) {
                            viewingArtistUri = uri
                            viewingArtistName = name
                            viewingArtistCover = null
                        } else if (uri.contains(":show:")) {
                            viewingShowUri = uri
                            viewingShowName = name
                            viewingShowCover = null
                        } else if (uri.contains(":audiobook:")) {
                            statusLog = "Audiobooks aren't playable here yet"
                        } else {
                            viewingPlaylistUri = uri
                        }
                    },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewAlbum = { viewingAlbumUri = it },
                    onViewArtist = { artistUri, artistName ->
                        viewingArtistUri = artistUri
                        viewingArtistName = artistName
                        viewingArtistCover = null
                    },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavorite = { isLiked(it) },
                    userProfile = userProfile,
                    backEnabled = viewingShowUri == null && !viewingRecents && !viewingSettings && viewingAlbumUri == null &&
                        viewingPlaylistUri == null && viewingArtistUri == null && !(showFullPlayer && uiTrack != null),
                    onOnlineSearch = { performSearch(it) },
                    onlineResults = { header, query, setQuery ->
                        SimpSearchScreen(
 onPlayList = { l, i -> playContext(l, i, false) },
                            header = header,
                            searchQuery = query,
                            onQueryChange = setQuery,
                            onSearch = { performSearch(it) },
                            searchResults = searchResults,
                            isSearching = isSearchLoading,
                            playbackState = playbackState,
                            onMediaItemClick = { playMediaItem(it) },
                            onPlayTrack = { playTrackInternal(it) },
                            onPlayNext = { track ->
                                playbackQueue.add(0, track)
                                statusLog = "'${track.name}' will play next"
                            },
                            onAddToQueue = { track ->
                                playbackQueue.add(track)
                                statusLog = "Added '${track.name}' to queue"
                            },
                            onAddToPlaylist = { trackToAddToPlaylist = it },
                            onViewAlbum = { viewingAlbumUri = it },
                            onViewArtist = { artistUri, artistName ->
                                viewingArtistUri = artistUri
                                viewingArtistName = artistName
                                viewingArtistCover = null
                            },
                            onToggleFavorite = onToggleFavoriteLambda,
                            isFavorite = { isLiked(it) }
                        )
                    }
                )
            }
        }

        // Subscreen Overlays (Animated slide-in). They live inside the backdrop source so glass
        // on top of a sub-screen refracts that sub-screen, not the tab underneath it.
        AnimatedVisibility(
            visible = viewingAlbumUri != null,
            modifier = Modifier.fillMaxSize().zIndex(albumZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            viewingAlbumUri?.let { albUri ->
                SimpAlbumScreen(
                    albumUri = albUri,
                    client = client,
                    playbackState = playbackState,
                    onBack = { viewingAlbumUri = null },
                    onPlayTrack = { playTrackInternal(it) },
                    onPlayContext = { l, i, sh -> playContext(l, i, sh) },
                    onTogglePlayback = { player.togglePlayPause() },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewArtist = { artistUri, artistName ->
                        viewingArtistUri = artistUri
                        viewingArtistName = artistName
                        viewingArtistCover = null
                    },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavorite = { isLiked(it) }
                )
            }
        }

        AnimatedVisibility(
            visible = viewingPlaylistUri != null,
            modifier = Modifier.fillMaxSize().zIndex(playlistZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            viewingPlaylistUri?.let { plUri ->
                SimpPlaylistScreen(
                    playlistUri = plUri,
                    client = client,
                    playbackState = playbackState,
                    onBack = { viewingPlaylistUri = null },
                    onPlayTrack = {
                        if (plUri.contains("library:tracks") || plUri.contains("collection/tracks")) likedPlay.add(it.uri)
                        else likedPlay.remove(it.uri)
                        playTrackInternal(it)
                    },
                    onPlayContext = { l, i, sh ->
                        likedPlay.clear()
                        if (plUri.contains("library:tracks") || plUri.contains("collection/tracks")) likedPlay.addAll(l.map { it.uri })
                        playContext(l, i, sh)
                    },
                    onTogglePlayback = { player.togglePlayPause() },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewAlbum = { viewingAlbumUri = it },
                    onViewArtist = { artistUri, artistName ->
                        viewingArtistUri = artistUri
                        viewingArtistName = artistName
                        viewingArtistCover = null
                    },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavorite = { isLiked(it) }
                )
            }
        }

        AnimatedVisibility(
            visible = viewingArtistUri != null,
            modifier = Modifier.fillMaxSize().zIndex(artistZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            viewingArtistUri?.let { artUri ->
                SimpArtistScreen(
                    artistUri = artUri,
                    artistName = viewingArtistName ?: "Artist",
                    artistCoverUrl = viewingArtistCover,
                    client = client,
                    playbackState = playbackState,
                    onBack = { viewingArtistUri = null },
                    onPlayTrack = { playTrackInternal(it) },
                    onPlayContext = { l, i, sh -> playContext(l, i, sh) },
                    onTogglePlayback = { player.togglePlayPause() },
                    onViewArtist = { u, n -> viewingArtistUri = u; viewingArtistName = n; viewingArtistCover = null },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewAlbum = { viewingAlbumUri = it },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavorite = { isLiked(it) }
                )
            }
        }

        AnimatedVisibility(
            visible = viewingShowUri != null,
            modifier = Modifier.fillMaxSize().zIndex(showZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            viewingShowUri?.let { shUri ->
                SimpShowScreen(
                    showUri = shUri,
                    showName = viewingShowName ?: "Podcast",
                    showCoverUrl = viewingShowCover,
                    client = client,
                    playbackState = playbackState,
                    onBack = { viewingShowUri = null },
                    onPlayContext = { l, i, sh -> playContext(l, i, sh) },
                    onTogglePlayback = { player.togglePlayPause() },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = viewingRecents,
            modifier = Modifier.fillMaxSize().zIndex(recentsZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            com.shashwat.stopify.ui.screens.SimpRecentsScreen(
                tracks = if (recentsIsMost) {
                    val revision = com.shashwat.stopify.data.MostPlayed.revision
                    val appContext = androidx.compose.ui.platform.LocalContext.current
                    remember(revision, dbRevision) { com.shashwat.stopify.data.MostPlayed.top(appContext).map { dress(it) } }
                } else remember(dbRevision) { derivedStateOf { playbackHistory.map { dress(it) } } }.value,
                mostPlayed = recentsIsMost,
                playbackState = playbackState,
                onBack = { viewingRecents = false },
                onPlayTrack = { likedPlay.add(it.uri); playTrackInternal(it) },
                onPlayAll = { list ->
                    likedPlay.addAll(list.map { it.uri })
                    if (list.isNotEmpty()) playContext(list, 0, false)
                },
                onPlayNext = { track ->
                    playbackQueue.add(0, track)
                    statusLog = "'${track.name}' will play next"
                },
                onAddToQueue = { track ->
                    playbackQueue.add(track)
                    statusLog = "Added '${track.name}' to queue"
                },
                onAddToPlaylist = { trackToAddToPlaylist = it },
                onViewAlbum = { viewingAlbumUri = it },
                onViewArtist = { artistUri, artistName ->
                    viewingArtistUri = artistUri
                    viewingArtistName = artistName
                        viewingArtistCover = null
                },
                onToggleFavorite = onToggleFavoriteLambda,
                isFavorite = { isLiked(it) }
            )
        }

        AnimatedVisibility(
            visible = viewingSettings,
            modifier = Modifier.fillMaxSize().zIndex(settingsZ.toFloat()),
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            SimpSettingsScreen(
                client = client,
                currentThemeMode = themeMode,
                onThemeChange = onThemeChange,
                currentColorMode = colorMode,
                onColorModeChange = onColorModeChange,
                currentGlassStyle = glassStyle,
                onGlassStyleChange = onGlassStyleChange,
                dynamicColorEnabled = dynamicColorEnabled,
                onDynamicColorToggle = onDynamicColorToggle,
                onOpenCookieManager = { showCookieDialog = true },
                onPlayTrack = { playTrackInternal(it) },
                onPlayNext = { track ->
                    playbackQueue.add(0, track)
                    statusLog = "'${track.name}' will play next"
                },
                onAddToQueue = { track ->
                    playbackQueue.add(track)
                    statusLog = "Added '${track.name}' to queue"
                },
                onAddToPlaylist = { trackToAddToPlaylist = it },
                onBack = { viewingSettings = false },
                onViewAlbum = { viewingAlbumUri = it },
                onViewArtist = { artistUri, artistName ->
                    viewingArtistUri = artistUri
                    viewingArtistName = artistName
                        viewingArtistCover = null
                },
                onToggleFavorite = onToggleFavoriteLambda,
                isFavorite = { isLiked(it) },
                userProfile = userProfile,
                canvasEnabled = canvasEnabled,
                onCanvasToggle = { enabled ->
                    canvasEnabled = enabled
                    prefs?.edit()?.putBoolean("pref_canvas_enabled", enabled)?.apply()
                    if (!enabled) {
                        currentCanvasUrl = null
                    }
                }
            )
        }

        } // end of backdrop source

    // Bottom dock: player strip + navigation fused into one object
    SimpDock(
        modifier = Modifier.align(Alignment.BottomCenter).zIndex(1000f),
        currentTab = currentTab,
        onTabSelect = { tab ->
            viewingAlbumUri = null
            viewingPlaylistUri = null
            viewingArtistUri = null
            viewingSettings = false
            viewingRecents = false
            currentTab = tab
        },
        hasPlayer = uiTrack != null,
        coverUrl = uiTrack?.coverUrl,
        player = {
            uiTrack?.let { currentTrack ->
                SimpBottomMiniPlayer(
                    track = currentTrack,
                    playbackState = atLivePosition(uiPlayback),
                    backdrop = backdrop,
                    onTogglePlayPause = {
                        if (remoteNow != null) remote { if (remoteNow.isPlaying) client.connectControl.pause(it) else client.connectControl.resume(it) }
                        else playOrResume(currentTrack)
                    },
                    onNextTrack = { if (remoteNow != null) remote { client.connectControl.skipNext(it) } else playNextTrack() },
                    onPreviousTrack = { if (remoteNow != null) remote { client.connectControl.skipPrev(it) } else playPreviousTrack() },
                    onSeekTo = { if (remoteNow != null) remote { id -> client.connectControl.seekTo(id, it) } else player.seekTo(it) },
                    onExpand = { showFullPlayer = true },
                    isFavorite = isLiked(currentTrack),
                    onToggleFavorite = { onToggleFavoriteLambda(currentTrack) },
                    backgroundColor = if (dynamicColorEnabled) currentTrackLyricsColor else null,
                    deviceName = remoteDeviceName
                )
            }
        }
    )

    if (showDevices) {
        ConnectDevicesSheet(
            cluster = cluster,
            onDismiss = { showDevices = false },
            onSelect = { selectDevice(it) },
            onVolume = { d, v ->
                if (d.isSelf) player.setVolume(v)
                else coroutineScope.launch { client.connectControl.setVolume(d.id, v) }
            }
        )
    }

    // Full Screen Player Dialog / Sheet
        AnimatedVisibility(
            visible = showFullPlayer && uiTrack != null,
            modifier = Modifier
                .zIndex(2000f)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            enter = slideInVertically(tween(480, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))) { it } +
                fadeIn(tween(320)) + scaleIn(tween(480, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)), initialScale = 0.96f),
            exit = slideOutVertically(tween(340, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))) { it } +
                fadeOut(tween(260)) + scaleOut(tween(340), targetScale = 0.96f)
        ) {
            uiTrack?.let { currentTrack ->
                val fullBackdrop = rememberBackdrop(MaterialTheme.colorScheme.background)
                CompositionLocalProvider(LocalBackdrop provides fullBackdrop) {
                Box(Modifier.fillMaxSize().layerBackdrop(fullBackdrop)) {
                SimpFullPlayer(
                    track = currentTrack,
                    playbackState = atLivePosition(uiPlayback),
                    client = client,
                    deviceName = remoteDeviceName,
                    onOpenDevices = { showDevices = true },
                    audioSessionId = { player.audioSessionId },
                    onTogglePlayPause = {
                        if (remoteNow != null) remote { if (remoteNow.isPlaying) client.connectControl.pause(it) else client.connectControl.resume(it) }
                        else playOrResume(currentTrack)
                    },
                    isShuffle = remoteNow?.shuffle ?: isShuffle,
                    isRepeat = remoteNow?.let { it.repeatContext || it.repeatTrack } ?: isRepeat,
                    onToggleShuffle = {
                        if (remoteNow != null) {
                            val on = !remoteNow.shuffle
                            remote { client.connectControl.setShuffle(it, on) }
                        } else isShuffle = !isShuffle
                    },
                    onToggleRepeat = {
                        if (remoteNow != null) {
                            val on = !(remoteNow.repeatContext || remoteNow.repeatTrack)
                            remote { client.connectControl.setRepeat(it, if (on) 1 else 0) }
                        } else isRepeat = !isRepeat
                    },
                    onNext = { if (remoteNow != null) remote { client.connectControl.skipNext(it) } else playNextTrack() },
                    onPrevious = { if (remoteNow != null) remote { client.connectControl.skipPrev(it) } else playPreviousTrack() },
                    onSeekTo = { if (remoteNow != null) remote { id -> client.connectControl.seekTo(id, it) } else player.seekTo(it) },
                    onCollapse = { showFullPlayer = false },
                    onPlayYouTube = { t, videoId ->
                        player.updateProgress()
                        val at = player.playbackState.value.currentPositionMs
                        playFromYouTube(t, at.takeIf { it < t.durationMs - 5_000L } ?: 0L, videoId)
                    },
                    onToggleSource = { t, label ->
                        player.updateProgress()
                        val at = player.playbackState.value.currentPositionMs.takeIf { it < t.durationMs - 5_000L } ?: 0L
                        if (label.startsWith("YouTube")) playFromSpotify(t, at) else playFromYouTube(t, at)
                    },
                    onPlayOriginal = { t -> playTrackInternal(t, addToHistory = false, addToPrevious = false, userChosen = false) },
                    playbackQueue = playbackQueue,
                    onClearQueue = { playbackQueue.clear() },
                    recentTracks = playbackHistory,
                    onPlayRecent = { likedPlay.add(it.uri); playTrackInternal(it, userChosen = false) },
                    onPlayTrackFromQueue = { index ->
                        if (index in playbackQueue.indices) {
                            val target = playbackQueue.removeAt(index)
                            playTrackInternal(target, userChosen = false)
                        }
                    },
                    onMoveQueueItem = { from, to ->
                        if (from in playbackQueue.indices && to in playbackQueue.indices) {
                            val item = playbackQueue.removeAt(from)
                            playbackQueue.add(to, item)
                        }
                    },
                    onRemoveFromQueue = { index ->
                        if (index in playbackQueue.indices) {
                            playbackQueue.removeAt(index)
                        }
                    },
                    onAddToPlaylist = { trackToAddToPlaylist = it },
                    onViewAlbum = { albUri ->
                        showFullPlayer = false
                        viewingAlbumUri = albUri
                    },
                    onPlayNext = { track ->
                        playbackQueue.add(0, track)
                        statusLog = "'${track.name}' will play next"
                    },
                    onAddToQueue = { track ->
                        playbackQueue.add(track)
                        statusLog = "Added '${track.name}' to queue"
                    },
                    onViewArtist = { artistUri, artistName ->
                        showFullPlayer = false
                        viewingArtistUri = artistUri
                        viewingArtistName = artistName
                        viewingArtistCover = null
                        viewingArtistCover = playbackState.currentTrack?.coverUrl
                    },
                    onToggleFavorite = onToggleFavoriteLambda,
                    isFavoriteTrack = playbackState.currentTrack?.let { isLiked(it) } ?: false,
                    isFavorite = { isLiked(it) }
                )
                }
                }
            }
        }

        // Add to Playlist Dialog
        if (trackToAddToPlaylist != null) {
            AddToPlaylistDialog(
                track = trackToAddToPlaylist!!,
                client = client,
                prefs = prefs,
                onDismiss = { trackToAddToPlaylist = null },
                onTrackAdded = { plName ->
                    statusLog = "Added to '$plName'!"
                    trackToAddToPlaylist = null
                }
            )
        }

        // Cookie & Session Manager Dialog
        if (showCookieDialog) {
            SpotifyCookieDialog(
                client = client,
                initialTab = cookieDialogInitialTab,
                onDismiss = {
                    showCookieDialog = false
                    if (SpotifyWebClient.hasValidSpDc(client.customCookies) || SpotifyWebClient.hasValidSpDc(prefs?.getString("spotify_cookies", null))) {
                        prefs?.edit()?.putBoolean("onboarding_completed", true)?.apply()
                        showOnboarding = false
                    }
                },
                onCookiesUpdated = {
                    prefs?.edit()?.putBoolean("onboarding_completed", true)?.apply()
                    showOnboarding = false
                    statusLog = "Session updated"
                }
            )
        }

        // Onboarding Screen (shown on first launch)
        if (showOnboarding) {
            com.shashwat.stopify.ui.screens.OnboardingScreen(
                onSelectWebLogin = {
                    cookieDialogInitialTab = 0
                    showCookieDialog = true
                },
                onSelectCookiesTxt = {
                    cookieDialogInitialTab = 1
                    showCookieDialog = true
                },
                onSkip = {
                    prefs?.edit()?.putBoolean("onboarding_completed", true)?.apply()
                    showOnboarding = false
                }
            )
        }
        }
    }
}
/** Jembatan tombol di layar Queue (pemutar dan video) ke pengatur antrean. */
object QueueMix {
    var run: () -> Unit = {}
    var runSource: () -> Unit = {}
    var sourceOn by mutableStateOf(false)
    var repeat: () -> Boolean = { false }
    var toggleRepeat: () -> Unit = {}
    var play: (Int) -> Unit = {}
}
