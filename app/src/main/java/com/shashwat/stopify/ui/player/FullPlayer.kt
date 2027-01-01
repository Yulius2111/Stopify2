package com.shashwat.stopify.ui.player

import androidx.compose.ui.zIndex
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import com.shashwat.stopify.ui.theme.ArtworkShape
import com.shashwat.stopify.ui.theme.PaneShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.shashwat.stopify.ui.theme.LocalDynamicColors
import com.shashwat.stopify.ui.theme.LocalIsDark
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import com.shashwat.stopify.ui.look.MeshGradientBackground
import com.shashwat.stopify.ui.look.ThinSlider
import com.shashwat.stopify.ui.look.playerTintOf
import com.shashwat.stopify.ui.look.rememberArtworkColors
import com.shashwat.stopify.ui.look.rememberPauseScale
import com.shashwat.stopify.data.SpotifyColorLyrics
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.player.PlaybackState
import com.shashwat.stopify.ui.components.SimpPlayerControlLayout
import com.shashwat.stopify.ui.components.PrismScrubber
import com.shashwat.stopify.ui.theme.spectrumRing
import com.shashwat.stopify.ui.theme.glassFill
import com.shashwat.stopify.ui.theme.glassEdge
import com.shashwat.stopify.ui.components.TrackOptionsMenu
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun argbToColor(argb: Int): Color {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return Color(red = r, green = g, blue = b, alpha = 1f)
}

/**
 * Full-screen player. One column, top to bottom: header, artwork, title row, scrubber, transport, tool row.
 * Gestures: swipe down anywhere on the header or artwork to close, swipe the artwork sideways for
 * previous / next. Back also closes it (handled by the caller).
 */
@Composable
fun SimpFullPlayer(
    track: SpotifyTrack,
    playbackState: PlaybackState,
    client: SpotifyWebClient? = null,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCollapse: () -> Unit,
    playbackQueue: List<SpotifyTrack> = emptyList(),
    onClearQueue: () -> Unit = {},
    onPlayTrackFromQueue: (Int) -> Unit = {},
    recentTracks: List<SpotifyTrack> = emptyList(),
    onPlayRecent: (SpotifyTrack) -> Unit = {},
    onMoveQueueItem: (from: Int, to: Int) -> Unit = { _, _ -> },
    onRemoveFromQueue: (Int) -> Unit = {},
    onAddToPlaylist: (SpotifyTrack) -> Unit = {},
    onViewAlbum: (String) -> Unit = {},
    onPlayNext: (SpotifyTrack) -> Unit = {},
    onAddToQueue: (SpotifyTrack) -> Unit = {},
    onViewArtist: (String, String) -> Unit = { _, _ -> },
    onToggleFavorite: (SpotifyTrack) -> Unit = {},
    isFavoriteTrack: Boolean = false,
    isFavorite: ((SpotifyTrack) -> Boolean)? = null,
    isShuffle: Boolean = false,
    isRepeat: Boolean = false,
    onToggleShuffle: () -> Unit = {},
    onToggleRepeat: () -> Unit = {},
    deviceName: String? = null,
    onOpenDevices: () -> Unit = {},
    audioSessionId: () -> Int = { 0 },
    onPlayYouTube: (SpotifyTrack, String) -> Unit = { _, _ -> },
    onPlayOriginal: (SpotifyTrack) -> Unit = {},
    onToggleSource: (SpotifyTrack, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    var showQueue by remember { mutableStateOf(false) }
    var videoMode by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var openInSync by remember { mutableStateOf(false) } // dibuka lewat tombol Sync

    var colorLyrics by remember(track.id) { mutableStateOf<SpotifyColorLyrics?>(null) }
    var isLyricsLoading by remember(track.id) { mutableStateOf(false) }

    val lyricsContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(track.id, client) {
        isLyricsLoading = true
        // Judul YouTube diurai dulu; kalau belum ketemu yang sinkron, dicoba kemungkinan berikutnya.
        var best: SpotifyColorLyrics? = null
        com.shashwat.stopify.data.SongName.prepare(track)
        for (name in com.shashwat.stopify.data.SongName.candidates(track)) {
            val result = try { com.shashwat.stopify.data.LyricsFinder.find(lyricsContext, client, name) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (result != null && (best == null || result.syncType != "UNSYNCED")) best = result
            if (best != null && best.syncType != "UNSYNCED") break
        }
        colorLyrics = best
        isLyricsLoading = false
    }
    val offsets = remember { lyricsContext.getSharedPreferences("lyrics_offset", 0) }
    // Geseran default +0,5 untuk lirik sinkron. Awalan "o2:" membuat simpanan lama tidak dipakai.
    val offsetKey = "o2:${track.id}"
    var customOffset by remember(track.id) {
        mutableStateOf(if (offsets.contains(offsetKey)) offsets.getLong(offsetKey, 0L) else null)
    }
    fun offsetFor(lyrics: SpotifyColorLyrics?): Long = customOffset
        ?: if (lyrics?.syncType == "LINE_SYNCED" && lyrics.providerDisplayName != "Buatan sendiri") 500L else 0L
    var showLyricsSearch by remember { mutableStateOf(false) }
    var showYouTube by remember(track.id) { mutableStateOf(false) }
    val ytVersion = com.shashwat.stopify.data.YtDefault.version
    val ytDefault = remember(track.id, ytVersion) { com.shashwat.stopify.data.YtDefault.get(lyricsContext, track.id) }
    fun setOffset(value: Long) {
        customOffset = value
        offsets.edit().putLong(offsetKey, value).apply()
        if (value != 0L) com.shashwat.stopify.data.LyricsFinder.markAdjusted(lyricsContext, track)
    }
    val collapseNow by rememberUpdatedState(onCollapse)
    // Back leaves the app (music keeps playing); pulling the record down goes to the app's home.
    BackHandler { (lyricsContext as? android.app.Activity)?.moveTaskToBack(true) }

    val durationMs = playbackState.durationMs.takeIf { it > 0 } ?: track.durationMs
    val positionMs = if (isScrubbing) (scrubProgress * durationMs).toLong() else playbackState.currentPositionMs
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    // Immersive look, ported from myspoti: mesh of the cover's colours behind a black room,
    // a pale tint for secondary text, the cover collapsing into a header when a panel opens.
    val palette = rememberArtworkColors(track.coverUrl)
    val tint = remember(palette) { playerTintOf(palette) }
    val look = remember(palette) { playerLookOf(palette) }
    val fg = Color.White
    val fgMuted = tint.copy(alpha = 0.55f)
    val isFav = isFavorite?.invoke(track) ?: isFavoriteTrack

    // Tulisan di piringan: nama dari database kalau cocok. Ada di database atau sudah diunduh = offline.
    val dbRevision = com.shashwat.stopify.data.SongDb.revision
    val discBase = remember(track.id, track.name, track.artist, dbRevision) {
        val saved = com.shashwat.stopify.data.SongDb.find(lyricsContext, track)
        val downloaded = com.shashwat.stopify.data.StopifyDownloadManager.getInstance(lyricsContext.applicationContext)
            .getDownloadedAudioFile(track.id)?.exists() == true ||
            com.shashwat.stopify.data.YtFiles.uriFor(lyricsContext, track.id) != null
        DiscText(
            saved?.first?.takeIf { it.isNotBlank() } ?: track.name,
            saved?.second?.takeIf { it.isNotBlank() && it != "Tanpa artis" } ?: track.artist,
            saved != null || downloaded
        )
    }

    // Sumber suara yang sedang diputar, ditulis di piringan.
    val from = remember(track.id, playbackState.isBuffering, playbackState.isPlaying) {
        when (com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext).sourceLabel(track)) {
            "YouTube1" -> "YouTube 1"
            "YouTube2" -> "YouTube 2"
            "Spotitfy" -> "Spotify"
            else -> if (com.shashwat.stopify.data.LocalMusic.isLocal(track.uri) ||
                com.shashwat.stopify.data.Offline.active) "Local" else ""
        }
    }
    val discText = discBase.copy(from = from)

    // Bitrate untuk tulisan di piringan; dicek lagi sampai pemutar mengetahuinya.
    val kbps by produceState<Int?>(null, track.id, playbackState.isBuffering) {
        value = null
        val player = com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext)
        repeat(10) {
            value = player.bitrateKbps(track.id)
            if (value != null) return@produceState
            kotlinx.coroutines.delay(1_000L)
        }
    }

    // Tombol video: langsung ke layar video landscape (cover berputar) selagi link dicari.
    // Link dicari satu lagu saja; lagu berikutnya baru dicari setelah video ditonton 60%.
    val sideways = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var aiPeek by remember { mutableStateOf(false) }
    val links = remember { mutableStateMapOf<String, String>() } // id lagu ke id video; "" = tidak ketemu
    val videoScope = rememberCoroutineScope()
    fun linkOf(t: SpotifyTrack): String? = com.shashwat.stopify.data.VideoPick.saved(lyricsContext, t)
        ?: links[t.id]
        // ID audio dari YT Music bukan video klip: tidak dipakai di mode video.
        ?: com.shashwat.stopify.data.VideoPick.proven(lyricsContext, t)
            ?.takeIf { it != com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(t)?.id }
    val upNext = playbackQueue.firstOrNull()
    val link = remember(track.id, videoMode, links.size) { if (videoMode) linkOf(track) else null }
    val nextLink = remember(upNext?.id, videoMode, links.size) { if (videoMode) upNext?.let { linkOf(it) } else null }
    fun named(t: SpotifyTrack): SpotifyTrack {
        val saved = com.shashwat.stopify.data.SongDb.find(lyricsContext, t)
        return t.copy(
            name = saved?.first?.takeIf { it.isNotBlank() } ?: t.name,
            artist = saved?.second?.takeIf { it.isNotBlank() && it != "Tanpa artis" } ?: t.artist
        )
    }
    var nearEndOf by remember { mutableStateOf<String?>(null) } // lagu yang videonya sudah lewat 60%
    var karaokeOn by remember { mutableStateOf(false) } // selalu mati tiap mode video dibuka
    val noKaraoke = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    // Lagu yang sekarang perlu dicari linknya: lagu ini dulu, lalu lagu berikutnya.
    val seeking = when {
        !videoMode -> null
        // Karaoke aktif: pencarian video biasa dibatalkan, kecuali untuk lagu yang karaokenya tidak ada.
        karaokeOn -> listOfNotNull(track, upNext).firstOrNull { it.id in noKaraoke && linkOf(it) == null }
        linkOf(track) == null -> track
        nearEndOf == track.id -> upNext?.takeIf { linkOf(it) == null }
        else -> null
    }
    val aiSearching = seeking != null
    fun closeVideo() {
        videoMode = false
        karaokeOn = false
        noKaraoke.clear()
        aiPeek = false
        nearEndOf = null
        links.clear()
    }
    fun openVideo() {
        if (videoMode) return
        videoMode = true
    }
    // Selama mode video (termasuk karaoke), satu halaman AI Mode disiagakan.
    DisposableEffect(videoMode) {
        if (videoMode) startAiStandby(lyricsContext)
        onDispose { stopAiStandby() }
    }
    seeking?.let { wanted ->
        key(wanted.id) {
            // Urutan: pasangan YouTube Music, video resmi, baru AI Mode. Pilihan tersimpan sudah dicek linkOf.
            var useAi by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val found = com.shashwat.stopify.data.YtmVideo.find(
                    named(wanted), com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(wanted)?.id
                )
                if (found != null) links[wanted.id] = found else useAi = true
            }
            if (useAi) AiVideoSeek(
                named(wanted), peek = aiPeek, onPeek = { aiPeek = it },
                onDone = { id ->
                    if (id != null) {
                        links[wanted.id] = id
                    } else {
                        // AI tidak menemukan: pakai pencarian YouTube biasa.
                        videoScope.launch {
                            val found = autoIds(named(wanted)).firstOrNull().orEmpty()
                            if (videoMode) links[wanted.id] = found
                        }
                    }
                }
            )
        }
    }
    // Mencatat waktu baris yang diketuk; dipakai layar lirik penuh dan layar piringan.
    val choices = remember { lyricsContext.getSharedPreferences("lyric_choice", android.content.Context.MODE_PRIVATE) }
    // "" = otomatis, "pick" = dari daftar, "color" = Spotify dari daftar, "own" = cari atau sinkron sendiri.
    var choice by remember(track.id) { mutableStateOf(choices.getString(track.id, "").orEmpty()) }
    fun stampLine(index: Int) {
        colorLyrics?.let { old ->
            val lyricsOffset = offsetFor(old)
            val player = com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext)
            player.updateProgress()
            // 200 ms: kira-kira jeda reaksi jari.
            // Geseran ±0,1 dilebur ke waktu tiap baris, lalu kembali ke nol.
            val at = (player.playbackState.value.currentPositionMs - 200).coerceAtLeast(0L)
            // Lirik yang sudah lengkap waktunya: baris yang diketuk dan sesudahnya ikut bergeser,
            // jadi jarak antarbaris tetap. Yang belum: hanya baris itu yang dicatat.
            val complete = old.syncType == "LINE_SYNCED" &&
                old.lines.none { it.words.isNotBlank() && it.startTimeMs == Long.MAX_VALUE }
            val tapped = old.lines[index].startTimeMs
            val shift = if (complete && tapped != Long.MAX_VALUE) at - (tapped - lyricsOffset) else null
            val lines = old.lines.mapIndexed { i, line ->
                val time = when {
                    shift != null && line.startTimeMs != Long.MAX_VALUE -> {
                        val plain = (line.startTimeMs - lyricsOffset).coerceAtLeast(0L)
                        if (i >= index) (plain + shift).coerceAtLeast(0L) else minOf(plain, at)
                    }
                    i == index -> at
                    old.syncType == "UNSYNCED" || line.startTimeMs == Long.MAX_VALUE -> Long.MAX_VALUE
                    else -> (line.startTimeMs - lyricsOffset).coerceAtLeast(0L)
                }
                line.copy(startTimeMs = time)
            }
            val made = old.copy(syncType = "LINE_SYNCED", lines = lines, providerDisplayName = "Buatan sendiri")
            colorLyrics = made
            customOffset = null
            offsets.edit().remove(offsetKey).apply()
            com.shashwat.stopify.data.LyricsFinder.markAdjusted(lyricsContext, track)
            choice = "own"
            choices.edit().putString(track.id, "own").apply()
            com.shashwat.stopify.data.LyricsFinder.save(lyricsContext, track.id, made)
            com.shashwat.stopify.data.LyricsFinder.saveHomemade(lyricsContext, track, made)
        }
    }

    // Dialog pilihan YouTube; dipakai di tampilan tegak maupun landscape.
    @Composable
    fun YouTubeSheet() {
        if (showYouTube) {
            val context = lyricsContext
            val prefs = remember { context.getSharedPreferences("stopify_prefs", 0) }
            val source = remember(track.uri) { com.shashwat.stopify.data.PlaylistRemoval.sourceOf(prefs, track.uri) }
            YtDefaultDialog(
                track = track,
                playlistName = source?.second,
                onPick = { showYouTube = false; onPlayYouTube(track, it) },
                onOriginal = {
                    showYouTube = false
                    com.shashwat.stopify.data.YtDefault.clear(context, track.id)
                    onPlayOriginal(track)
                },
                onDelete = {
                    showYouTube = false
                    val (playlistUri, _) = source ?: return@YtDefaultDialog
                    if (com.shashwat.stopify.data.PlaylistRemoval.isLiked(playlistUri)) {
                        if (isFav) onToggleFavorite(track)
                    } else {
                        // Disembunyikan di app dulu, supaya tetap hilang walau Spotify menolak.
                        com.shashwat.stopify.data.PlaylistRemoval.hide(prefs, playlistUri, track.uri)
                        client?.let { c ->
                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                val id = if (playlistUri.contains("local_")) playlistUri else playlistUri.substringAfterLast(":")
                                c.removeTrackFromPlaylist(id, track.uri, prefs)
                            }
                        }
                    }
                    playbackQueue.indices.reversed().filter { playbackQueue[it].uri == track.uri }.forEach(onRemoveFromQueue)
                    onNext()
                },
                onDismiss = { showYouTube = false }
            )
        }
    }

    // Sumber lirik otomatis. Daftar manual hanya terbuka kalau hasilnya mentok per baris.
    var picked by remember(track.id) { mutableStateOf(com.shashwat.stopify.data.WordLyrics.readPick(lyricsContext, track.id)) }
    var plusLyrics by remember(track.id) { mutableStateOf<SpotifyColorLyrics?>(null) }
    var autoDone by remember(track.id) { mutableStateOf(false) }
    var showSources by remember(track.id) { mutableStateOf(false) }
    // Putaran: naik kalau lagu yang sama mulai lagi dari awal (diulang).
    var round by remember(track.id) { mutableStateOf(0) }
    var pastHalf by remember(track.id) { mutableStateOf(false) }
    val late = playbackState.currentPositionMs > 15_000 // sudah lewat 15 detik, lalu kembali ke awal = diulang
    val early = playbackState.currentPositionMs < 5_000
    LaunchedEffect(track.id, late, early) {
        if (late) pastHalf = true
        else if (early && pastHalf) {
            pastHalf = false
            round++
        }
    }
    LaunchedEffect(track.id, client, round) {
        autoDone = false
        var found: SpotifyColorLyrics? = null
        com.shashwat.stopify.data.SongName.prepare(track)
        for (name in com.shashwat.stopify.data.SongName.candidates(track)) {
            found = try {
                com.shashwat.stopify.data.WordLyrics.find(lyricsContext, client, name)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (found != null) break
        }
        if (found != null) plusLyrics = found
        autoDone = true
    }
    fun choose(value: String) {
        choice = value
        choices.edit().putString(track.id, value).apply()
    }
    val hasWord = plusLyrics?.let { com.shashwat.stopify.data.LyricsParsers.level(it.lines, track.durationMs) == 2 } == true
    val shown = when {
        choice == "own" -> colorLyrics
        choice == "pick" && picked != null -> picked
        hasWord -> plusLyrics
        choice == "color" -> colorLyrics
        else -> plusLyrics ?: colorLyrics
    }
    val fromPlus = shown != null && shown !== colorLyrics
    // Tampilan Lyrics+ jadi default untuk lirik berwaktu (per kata atau per kalimat) dari sumber mana pun.
    val plusActive = shown?.isTimed() == true
    val lyricsOffset = offsetFor(shown)
    if (videoMode) {
        Box(Modifier.zIndex(10f)) {
            YtVideoLayer(
                track, upNext, discText, onNext, onPrevious,
                preferred = link,
                nextLink = nextLink,
                onNearEnd = { nearEndOf = track.id },
                nextNamed = remember(upNext?.id) { upNext?.let { named(it) } },
                karaokeOn = karaokeOn,
                onKaraoke = { karaokeOn = it; noKaraoke.clear(); if (it) aiPeek = false },
                onNoKaraoke = { noKaraoke.add(it) },
                isFavorite = isFav,
                onToggleFavorite = { onToggleFavorite(track) }
            ) { closeVideo() }
        }
    }
    var showLyricFind by remember(track.id) { mutableStateOf(false) }
    val searchWeb = { showLyricFind = true }
    fun openSources() { showSources = true }
    // Sinkron manual: teks yang sedang dipilih ikut dipakai, bukan kembali ke sumber lama.
    fun takeOwn() {
        if (choice == "pick") shown?.let { colorLyrics = it }
        choose("own")
    }

    // Dipakai di tampilan tegak maupun landscape.
    @Composable
    fun LyricsSheets() {
        if (showLyricFind) {
            val name = com.shashwat.stopify.data.SongName.candidates(track).first()
            LyricFindDialog(name.name, name.artist) { showLyricFind = false }
        }

        if (showSources) {
            LyricsSourceDialog(
                track = com.shashwat.stopify.data.SongName.candidates(track).first(),
                client = client,
                color = colorLyrics,
                current = shown,
                onAuto = { choose(""); showSources = false },
                onPick = {
                    picked = it
                    com.shashwat.stopify.data.WordLyrics.savePick(lyricsContext, track.id, it)
                    choose("pick")
                    showSources = false
                },
                onDismiss = { showSources = false }
            )
        }

        if (showLyricsSearch) {
            LyricsSearchDialog(
                track = track,
                offsetMs = lyricsOffset,
                onOffset = { setOffset(it) },
                onPick = {
                    colorLyrics = it
                    choose(if (hasWord) "own" else "color")
                    com.shashwat.stopify.data.LyricsFinder.save(lyricsContext, track.id, it)
                    showLyricsSearch = false
                },
                onDismiss = { showLyricsSearch = false }
            )
        }

        if (showLyrics) {
            BackHandler { showLyrics = false }
            FullScreenLyricsViewer(
                track = track,
                lyrics = shown,
                isLoading = isLyricsLoading,
                currentPositionMs = positionMs + lyricsOffset,
                onSeekTo = { onSeekTo((it - lyricsOffset).coerceAtLeast(0L)) },
                onClose = { showLyrics = false },
                startSync = openInSync,
                // Ketukan di sela tidak tembus ke pemutar di belakangnya.
                modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
                offsetMs = lyricsOffset,
                onOffset = { setOffset(it) },
                onStamp = { if (fromPlus) takeOwn() else stampLine(it) }
            )
        }
    }

    val shelf = coverShelf
    shelf.playing = playbackState.isPlaying
    shelf.onPlay = { item -> if (item.queueIndex >= 0) onPlayTrackFromQueue(item.queueIndex) else onPlayRecent(item.track) }
    shelf.build = {
        val old = recentTracks.filter { it.uri != track.uri }.distinctBy { it.uri }.take(10).reversed()
        val list = old.map { ShelfItem(it, -1) } + ShelfItem(track, -1) +
            playbackQueue.take(20).mapIndexed { i, t -> ShelfItem(t, i) }
        list to old.size
    }
    val shelfKey = track.uri + playbackQueue.take(20).joinToString { it.uri }
    LaunchedEffect(shelfKey, shelf.visible, sideways) { if (!shelf.visible && !sideways) { kotlinx.coroutines.delay(120); shelf.layout(null); shelf.prepare() } }
    val shelfProgress by rememberUpdatedState(fraction)
    val shelfStyle = run {
        fun hex(c: Color) = "'#%06x'".format(c.toArgb() and 0xFFFFFF)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(look.accent.toArgb(), hsv)
        if (hsv[1] > 0.08f) hsv[1] = hsv[1].coerceIn(0.22f, 0.38f)
        hsv[2] = 0.86f
        val q = org.json.JSONObject::quote
        "{vinyl:${hex(androidx.compose.ui.graphics.lerp(look.background, look.accent, 0.22f))}," +
            "rim:${hex(androidx.compose.ui.graphics.lerp(look.background, look.accent, 0.46f))}," +
            "riak:${hex(androidx.compose.ui.graphics.lerp(look.accent, Color.White, 0.25f))}," +
            "judul:${hex(Color(android.graphics.Color.HSVToColor(hsv)))}," +
            "nama:${q(track.name)},artis:${q(discText.artist)}," +
            "status:'${discText.from}',kbps:${q(kbps?.let { " • ${it}kbps" }.orEmpty())}}"
    }
    // selagi diam cukup jarang; selagi rak terbuka ikut irama lagu
    LaunchedEffect(shelfStyle) { shelf.style(shelfStyle) }
    if (!sideways) LaunchedEffect(shelf.visible, track.id) {
        do {
            shelf.sync(shelfProgress)
            kotlinx.coroutines.delay(if (shelf.visible) 100L else 1000L)
        } while (true)
    }

    // Layar tetap menyala hanya di pemutar utama, tegak maupun landscape (tablet).
    val screen = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(screen, videoMode) {
        if (!videoMode) screen.keepScreenOn = true
        onDispose { if (!videoMode) screen.keepScreenOn = false }
    }

    // Landscape gets the record-player layout; portrait keeps the layout below.
    if (sideways) {
        val landscapeSource = remember(track.id, playbackState.isBuffering, playbackState.isPlaying) {
            com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext).sourceLabel(track)
        }
        Box(modifier) {
            VinylLandscapePlayer(
                coverUrl = track.coverUrl,
                fraction = fraction,
                paused = !playbackState.isPlaying && !playbackState.waiting,
                discText = discText.copy(kbps = kbps),
                look = look,
                lines = shown?.lines.orEmpty(),
                lyricsLoading = isLyricsLoading,
                synced = shown?.syncType == "LINE_SYNCED",
                canSync = !isLyricsLoading && !shown?.lines.isNullOrEmpty(),
                trackId = track.id,
                positionMs = positionMs + lyricsOffset,
                isPlaying = playbackState.isPlaying,
                loading = playbackState.waiting,
                animate = !videoMode,
                isFavorite = isFav,
                onToggleFavorite = { onToggleFavorite(track) },
                onTogglePlayPause = onTogglePlayPause,
                onPrevious = onPrevious,
                onNext = onNext,
                onSeek = { onSeekTo((it - lyricsOffset).coerceAtLeast(0L)) },
                onStamp = { if (fromPlus) takeOwn() else stampLine(it) },
                offsetMs = lyricsOffset,
                onOffset = { setOffset(it) },
                onCollapse = onCollapse,
                // Tunggu geser keluar selesai dulu, supaya layar video tidak dipakai ulang setengah jalan.
                onVideo = { if (aiSearching) aiPeek = true else openVideo() },
                canPick = true,
                onWeb = null,
                plusActive = plusActive,
                onPlus = { openSources() },
                onOwn = { takeOwn() },
                onPeek = { aiPeek = true },
                videoSearching = aiSearching,
                onFindLyrics = { if (!isLyricsLoading) searchWeb() },
                // Label sumber sama seperti tegak: Spotitfy / YouTube1 / YouTube2.
                badge = if (landscapeSource != null) ({
                    SourceControls(landscapeSource, com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext).isBackup(track.id), { onToggleSource(track, landscapeSource) }) { showYouTube = true }
                }) else if (ytDefault != null) ({ YouTubeBadge { showYouTube = true } }) else null,
                modifier = Modifier,
                shelf = shelf,
                shelfKey = shelfKey
            )
            YouTubeSheet()
            LyricsSheets()
        }
        return
    }

    // 0 = antrian tertutup, 1 = terbuka penuh; di antaranya mengikuti jari
    val sheet = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    val scope = rememberCoroutineScope()
    val sheetShown by remember { derivedStateOf { sheet.value > 0f } }
    val bg by animateColorAsState(look.background, tween(500), label = "playerBg")
    val accent by animateColorAsState(look.accent, tween(500), label = "playerAccent")
    val grey = Color.White.copy(alpha = 0.55f)

    LaunchedEffect(sheetShown) { if (sheetShown && shelf.visible) shelf.close() }
    LaunchedEffect(track.id) { if (shelf.visible) shelf.close() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { } }
            // geser kanan-kiri di mana saja = telusuri cover (bar progres tetap untuk seek)
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                var total = 0f
                var active = false
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking(); total = 0f; active = sheet.value == 0f; if (active) { shelf.layout(null); shelf.sync(shelfProgress); shelf.begin() } },
                    onDragEnd = { if (active) shelf.release(tracker.calculateVelocity().x * 360f / size.width) },
                    onDragCancel = { if (active) shelf.release(0f) },
                    onHorizontalDrag = { change, dx ->
                        if (active) {
                            change.consume()
                            total += dx
                            tracker.addPosition(change.uptimeMillis, Offset(total, 0f))
                            shelf.dragTo(total * 360f / size.width)
                        }
                    }
                )
            }
    ) {
        if (plusActive) AppleBackdrop(track.coverUrl)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (shelf.drawn) 0f else 1f }) {
            RecordBackdrop(track.id, track.coverUrl, playbackState.isPlaying && !showLyrics && !videoMode, look, fraction, !playbackState.isPlaying && !playbackState.waiting, discText.copy(kbps = kbps)) { sheet.value }
        }
        CoverShelfView(shelf)

        val density = LocalDensity.current
        val headerPx = WindowInsets.statusBars.getTop(density) + with(density) { MiniHeader.toPx() }
        val travelPx = (constraints.maxHeight - headerPx).coerceAtLeast(1f)
        val sheetHeight = with(density) { travelPx.toDp() }
        fun dragSheet(dy: Float) {
            scope.launch { sheet.snapTo((sheet.value - dy / travelPx).coerceIn(0f, 1f)) }
        }
        // dilepas: kibasan cepat menentukan arah, kalau pelan ke posisi terdekat
        fun settleSheet(velocity: Float, target: Float? = null) {
            val to = target ?: if (velocity < -250f) 1f else if (velocity > 250f) 0f else if (sheet.value > 0.5f) 1f else 0f
            scope.launch {
                sheet.animateTo(to, spring(stiffness = Spring.StiffnessMediumLow), initialVelocity = -velocity / travelPx)
            }
        }
        val sheetDrag = Modifier.pointerInput(travelPx) {
            val tracker = VelocityTracker()
            var pulled = 0f
            var wasClosed = true
            detectVerticalDragGestures(
                onDragStart = { tracker.resetTracking(); pulled = 0f; wasClosed = sheet.value == 0f },
                onDragEnd = {
                    if (wasClosed && sheet.value == 0f && pulled > 100f) collapseNow()
                    else {
                        val velocity = tracker.calculateVelocity().y
                        // Dari tertutup, sedikit tarikan (di bawah 1% layar) sudah cukup untuk membuka.
                        settleSheet(velocity, if (wasClosed && sheet.value > 0.008f && velocity < 250f) 1f else null)
                    }
                },
                onDragCancel = { settleSheet(0f) },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    pulled += dy
                    tracker.addPosition(change.uptimeMillis, Offset(0f, pulled))
                    // Saat membuka, lembar bergerak lebih jauh daripada jari supaya terasa peka
                    dragSheet(if (wasClosed && dy < 0f) dy * 3f else dy)
                }
            )
        }
        // daftar antrian: geser ke bawah saat sudah di paling atas ikut menurunkan lembarnya
        val listScroll = remember(travelPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y >= 0f || sheet.value >= 1f) return Offset.Zero
                    dragSheet(available.y)
                    return Offset(0f, available.y)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    dragSheet(available.y)
                    return Offset(0f, available.y)
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (sheet.value >= 1f) return Velocity.Zero
                    settleSheet(available.y)
                    return available
                }
            }
        }

        val stageHeight = maxHeight * 0.38f
        var dragDown by remember { mutableFloatStateOf(0f) }

        // Swipe the record down to close.
        Box(
            Modifier
                .fillMaxWidth()
                .height(stageHeight)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragDown = 0f },
                        onDragEnd = { if (dragDown > 140f) onCollapse() },
                        onVerticalDrag = { _, dy -> dragDown += dy }
                    )
                }
        )

        if (!shelf.visible) ArmSeek(fraction, { isScrubbing = true; scrubProgress = it }) {
            onSeekTo((scrubProgress * durationMs).toLong())
            isScrubbing = false
        }

        CoverShelfTaps(shelf)

        Column(
            modifier = Modifier.fillMaxSize()
                .graphicsLayer { alpha = (1f - sheet.value * 2f).coerceIn(0f, 1f) }
                .navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(stageHeight))

            StageLyrics(
                shown?.lines.orEmpty(), shown?.syncType == "LINE_SYNCED", isLyricsLoading,
                positionMs + lyricsOffset, accent, { if (it != Long.MAX_VALUE) onSeekTo((it - lyricsOffset).coerceAtLeast(0L)) },
                { searchWeb() },
                Modifier.weight(1f).fillMaxWidth(),
                apple = plusActive
            )

            // tarik ke atas dari area kontrol = buka antrian; tarik ke bawah = tutup player
            Column(
                Modifier.fillMaxWidth().then(sheetDrag),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Spacer(Modifier.height(8.dp))

            if (playbackState.error != null) {
                Text(
                    "Gagal memutar. Dicoba lagi otomatis, atau ketuk.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.clickable { onTogglePlayPause() }.padding(top = 8.dp)
                )
            }

            // ---- Progress ----
            ThinSlider(
                value = if (isScrubbing) scrubProgress else fraction,
                onValueChange = { isScrubbing = true; scrubProgress = it },
                onValueChangeFinished = {
                    onSeekTo((scrubProgress * durationMs).toLong())
                    isScrubbing = false
                },
                loading = playbackState.isBuffering && !isScrubbing,
                idleHeight = 5.dp,
                activeHeight = 9.dp,
                activeColor = accent.copy(alpha = 0.7f),
                inactiveColor = Color.White.copy(alpha = 0.08f)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTimeMs(positionMs), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = grey)
                Text(formatTimeMs(durationMs), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = grey)
            }

            // ---- Transport ----
            // Label sumber di kiri, 5dp di atas tombol kontrol.
            val ownLyrics = shown?.let { it.lines.isNotEmpty() && it.providerDisplayName == "Buatan sendiri" } == true
            val source = remember(track.id, playbackState.isBuffering, playbackState.isPlaying) {
                com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext).sourceLabel(track)
            }
            if (ownLyrics || ytDefault != null || source != null) {
                // Digeser 8dp supaya tepi label sejajar dengan waktu di atasnya (area ketuknya lebih lebar).
                Row(Modifier.fillMaxWidth().offset(x = (-8).dp), verticalAlignment = Alignment.CenterVertically) {
                    if (source != null) SourceControls(source, com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(lyricsContext).isBackup(track.id), { onToggleSource(track, source) }) { showYouTube = true }
                    else if (ytDefault != null) YouTubeBadge { showYouTube = true }
                    if (ownLyrics) Box(Modifier.padding(start = 8.dp).size(8.dp).background(accent, CircleShape))
                }
                Spacer(Modifier.height(5.dp))
            } else Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ImmBare(PlayerIcons.Rewind, "Previous", 60.dp, 68.dp, onPrevious)
                val playAlpha = if (playbackState.waiting) blinkAlpha(true) else 1f
                Box(Modifier.graphicsLayer { alpha = playAlpha }) {
                    ImmBare(
                        when {
                            playbackState.error != null -> Icons.Rounded.Refresh
                            playbackState.isPlaying -> PlayerIcons.Pause
                            else -> PlayerIcons.Play
                        },
                        if (playbackState.isPlaying) "Pause" else "Play", 72.dp, 84.dp, onTogglePlayPause
                    )
                }
                ImmBare(PlayerIcons.Forward, "Next", 60.dp, 68.dp, onNext)
            }

            // ---- Menu and love, more, queue ----
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                    PlayerDownloadButton(track)
                    ImmBare(
                        if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (isFav) "Remove from favourites" else "Add to favourites",
                        28.dp, 44.dp, { onToggleFavorite(track) },
                        tint = if (isFav) Color(0xFFFF3B4E) else grey
                    )
                }
                if (!shown?.lines.isNullOrEmpty()) {
                    Box(Modifier.align(Alignment.Center)) { LyricsChip("MORE  ↗", accent) { openInSync = false; showLyrics = true } }
                }
                Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button) { openSources() }, contentAlignment = Alignment.Center) {
                        LyricsSourceIcon(true, Modifier.size(28.dp))
                    }
                    ImmBare(PlayerIcons.Video, "Video", 30.dp, 44.dp, { if (aiSearching) aiPeek = true else openVideo() }, tint = Color.White.copy(alpha = blinkAlpha(aiSearching)))
                }
            }
            Spacer(Modifier.height(12.dp))
            }
        }

        if (sheetShown) {
            BackHandler { settleSheet(0f, 0f) }
            // judul di kiri, piringan kecil (digambar oleh RecordBackdrop) di kanan
            Row(
                Modifier
                    .statusBarsPadding()
                    .fillMaxWidth()
                    .height(MiniHeader)
                    .graphicsLayer { alpha = (sheet.value * 2f - 1f).coerceIn(0f, 1f) }
                    .then(sheetDrag)
                    .clickable { settleSheet(0f, 0f) }
                    .padding(start = 20.dp, end = MiniDisc + 28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(track.name, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = grey, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent.copy(alpha = 0.65f)))
                    }
                }
                val miniAlpha = if (playbackState.waiting) blinkAlpha(true) else 1f
                Box(Modifier.graphicsLayer { alpha = miniAlpha }) {
                    ImmBare(
                        if (playbackState.isPlaying) PlayerIcons.Pause else PlayerIcons.Play,
                        "Play or pause", 28.dp, 48.dp, onTogglePlayPause
                    )
                }
            }

            QueueSheet(
                current = track,
                queue = playbackQueue,
                look = look,
                isPlaying = playbackState.isPlaying,
                isShuffle = isShuffle,
                isRepeat = isRepeat,
                onClose = { settleSheet(0f, 0f) },
                onTogglePlayPause = onTogglePlayPause,
                onPlay = onPlayTrackFromQueue,
                onMove = onMoveQueueItem,
                onRemove = onRemoveFromQueue,
                onClear = onClearQueue,
                onToggleShuffle = onToggleShuffle,
                onToggleRepeat = onToggleRepeat,
                modifier = Modifier
                    .height(sheetHeight)
                    .offset { IntOffset(0, (headerPx + travelPx * (1f - sheet.value)).roundToInt()) }
                    .nestedScroll(listScroll),
                drag = sheetDrag
            )
        }

        TrackOptionsMenu(
            expanded = showOptions,
            onDismissRequest = { showOptions = false },
            track = track,
            onPlayNext = { onPlayNext(track) },
            onAddToQueue = { onAddToQueue(track) },
            onAddToPlaylist = { onAddToPlaylist(track) },
            onToggleFavorite = { onToggleFavorite(track) },
            isFavorite = isFav,
            onOpenDevices = onOpenDevices,
            onFindLyrics = { showLyricsSearch = true }
        )

        YouTubeSheet()

        LyricsSheets()
    }
}

/** Label sumber audio; kalau YouTube-nya cadangan, di sebelahnya ada tombol ganti suara (jaga-jaga salah lagu). */
@Composable
internal fun SourceControls(label: String, backup: Boolean, onToggle: () -> Unit, onOptions: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SourceBadge(label, onToggle)
        if (backup && label.startsWith("YouTube")) SwapSoundButton(onOptions)
    }
}

/** Label kecil sumber audio. Ketuk = pindah Spotify/YouTube. */
@Composable
internal fun SourceBadge(label: String, onClick: () -> Unit) {
    // Area ketuk dibuat lebih besar daripada labelnya.
    Box(Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(
            label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(4.dp))
                .background(if (label.startsWith("YouTube")) Color(0xFFD32F2F) else Color(0xFF1B8F3E))
                .padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}

/** Tombol bulat panah melingkar: berputar sekali, lalu muncul pilihan suara untuk lagu ini. */
@Composable
private fun SwapSoundButton(onClick: () -> Unit) {
    val angle = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val open by rememberUpdatedState(onClick)
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(role = Role.Button) {
                if (!angle.isRunning) scope.launch {
                    angle.animateTo(360f, tween(450))
                    angle.snapTo(0f)
                    open()
                }
            }
            .semantics { contentDescription = "Pilih suara lain" },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Refresh, null, tint = Color.White,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = angle.value })
    }
}

@Composable
internal fun ImmBare(icon: ImageVector, description: String, iconSize: Dp, touch: Dp, onClick: () -> Unit, tint: Color = Color.White) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val color by animateColorAsState(tint, tween(250), label = "buttonTint")
    Box(
        modifier = Modifier
            .size(touch)
            .pressScale(source)
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { MorphIcon(icon, color, Modifier.size(iconSize)) }
}

@Composable
private fun LyricsChip(text: String, accent: Color, onClick: (() -> Unit)?) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
        color = accent,
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.14f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    size: Dp = 48.dp,
    iconSize: Dp = 26.dp,
    glass: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(if (glass) Modifier.background(glassFill(1.4f)).border(1.dp, glassEdge(), CircleShape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun PlayerTool(icon: ImageVector, label: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

@Composable
fun SpotifyColorLyricsCard(
    lyrics: SpotifyColorLyrics,
    currentPositionMs: Long,
    onLineClick: (Long) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDark.current
    val cardScheme = MaterialTheme.colorScheme
    val dynamicOn = LocalDynamicColors.current
    val pal = remember(lyrics.backgroundColor, isDark, dynamicOn, cardScheme) {
        lyricsPalette(if (dynamicOn) argbToColor(lyrics.backgroundColor) else null, isDark, cardScheme)
    }
    val bgColor = pal.top
    val highlightColor = pal.active
    val normalTextColor = pal.inactive

    val activeIndex = remember(lyrics.lines, currentPositionMs) {
        lyrics.lines.indexOfLast { it.startTimeMs <= currentPositionMs }
    }

    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = bgColor),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(440.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Lyrics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = highlightColor
                    )
                    if (lyrics.syncType == "LINE_SYNCED") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = highlightColor.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "SYNCED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = highlightColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = highlightColor.copy(alpha = 0.18f),
                    modifier = Modifier.clickable { onExpand() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "MORE",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = highlightColor
                        )
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Full screen lyrics",
                            tint = highlightColor,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(lyrics.lines) { index, line ->
            InterludeDots(lyrics.lines, index, currentPositionMs)
                    val isCurrent = index == activeIndex
                    val isPast = index < activeIndex

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLineClick(line.startTimeMs) }
                            .padding(vertical = 4.dp)
                    ) {
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(cardScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(
                            text = karaoke(line, isCurrent, currentPositionMs, voiceColor(line, highlightColor)),
                            textAlign = voiceAlign(line),
                            style = if (isCurrent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isCurrent) highlightColor else if (isPast) highlightColor.copy(alpha = 0.65f) else normalTextColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Lyrics provided by ${lyrics.providerDisplayName}",
                style = MaterialTheme.typography.labelSmall,
                color = highlightColor.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = ms / 1000
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return String.format("%02d:%02d", minutes, seconds)
}
