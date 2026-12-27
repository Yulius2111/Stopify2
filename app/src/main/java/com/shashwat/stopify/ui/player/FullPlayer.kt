package com.shashwat.stopify.ui.player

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
    canvasUrl: String? = null,
    canvasEnabled: Boolean = true,
    deviceName: String? = null,
    onOpenDevices: () -> Unit = {},
    audioSessionId: () -> Int = { 0 },
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    var showQueue by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }

    var colorLyrics by remember(track.id) { mutableStateOf<SpotifyColorLyrics?>(null) }
    var isLyricsLoading by remember(track.id) { mutableStateOf(false) }
    var fetchedCanvas by remember(track.id) { mutableStateOf<String?>(null) }
    val activeCanvasUrl = if (canvasEnabled) (canvasUrl ?: fetchedCanvas) else null

    LaunchedEffect(track.id, client, canvasEnabled, canvasUrl) {
        if (canvasEnabled && canvasUrl == null && client != null) {
            fetchedCanvas = try { client.fetchCanvasUrl(track.id) } catch (e: Exception) { null }
        }
    }
    LaunchedEffect(track.id, client) {
        if (client != null) {
            isLyricsLoading = true
            colorLyrics = try { client.fetchColorLyrics(track.id, track.coverUrl).getOrNull() } catch (e: Exception) { null }
            isLyricsLoading = false
        }
    }

    val durationMs = playbackState.durationMs.takeIf { it > 0 } ?: track.durationMs
    val positionMs = if (isScrubbing) (scrubProgress * durationMs).toLong() else playbackState.currentPositionMs
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    // Immersive look, ported from myspoti: mesh of the cover's colours behind a black room,
    // a pale tint for secondary text, the cover collapsing into a header when a panel opens.
    val palette = rememberArtworkColors(track.coverUrl)
    val tint = remember(palette) { playerTintOf(palette) }
    val onVideo = activeCanvasUrl != null
    val fg = Color.White
    val fgMuted = tint.copy(alpha = 0.55f)
    val isFav = isFavorite?.invoke(track) ?: isFavoriteTrack

    // Landscape gets the record-player layout; portrait keeps the layout below.
    if (androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    ) {
        VinylLandscapePlayer(
            coverUrl = track.coverUrl,
            lines = colorLyrics?.lines.orEmpty(),
            lyricsLoading = isLyricsLoading,
            positionMs = positionMs,
            isPlaying = playbackState.isPlaying,
            isFavorite = isFav,
            onToggleFavorite = { onToggleFavorite(track) },
            onTogglePlayPause = onTogglePlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onSeek = onSeekTo,
            onCollapse = onCollapse,
            modifier = modifier
        )
        return
    }

    var showQueuePage by rememberSaveable { mutableStateOf(false) }
    val look = remember(palette) { playerLookOf(palette) }
    val bg by animateColorAsState(look.background, tween(500), label = "playerBg")
    val accent by animateColorAsState(look.accent, tween(500), label = "playerAccent")
    val grey = Color.White.copy(alpha = 0.55f)

    val context = androidx.compose.ui.platform.LocalContext.current
    val equalizerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { }
    fun openEqualizer() {
        val intent = android.content.Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId())
            .putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC)
        try {
            equalizerLauncher.launch(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "No equalizer on this phone", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    val pageScroll = rememberScrollState()
    LaunchedEffect(track.id) { pageScroll.animateScrollTo(0) }

    // Pulling down while already at the top closes the player; pushing up reveals the lyrics.
    val collapseNow by rememberUpdatedState(onCollapse)
    val pullToClose = remember {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    pulled = if (available.y > 0f) pulled + available.y else 0f
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled > 220f) collapseNow()
                pulled = 0f
                return Velocity.Zero
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        if (onVideo) {
            CanvasVideo(url = activeCanvasUrl!!, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
        }

        val screenHeight = maxHeight
        var dragX by remember { mutableFloatStateOf(0f) }

        Column(Modifier.fillMaxSize().nestedScroll(pullToClose).verticalScroll(pageScroll)) {
        Column(
            modifier = Modifier.fillMaxWidth().height(screenHeight).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))

            // ---- Cover ----
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(minOf(maxWidth, maxHeight))
                        .graphicsLayer { alpha = if (onVideo) 0f else 1f }
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black.copy(alpha = 0.18f))
                        .pointerInput(track.id) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragX = 0f },
                                onDragEnd = { if (dragX < -120f) onNext() else if (dragX > 120f) onPrevious() },
                                onHorizontalDrag = { _, dx -> dragX += dx }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (!track.coverUrl.isNullOrEmpty()) {
                        AsyncImage(
                            model = track.coverUrl,
                            contentDescription = "Cover of ${track.album.ifBlank { track.name }}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.Album, null, tint = grey, modifier = Modifier.size(64.dp))
                    }
                }
            }

            // ---- Title, artist, love, menu ----
            Spacer(Modifier.height(24.dp))
            Text(
                track.name,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = grey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(onClickLabel = "Open artist") {
                        val uri = track.artistUri ?: if (track.artist.isNotBlank()) "spotify:artist:${track.artist}" else null
                        if (uri != null) onViewArtist(uri, track.artist)
                    }
                )
                ImmBare(
                    if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (isFav) "Remove from favourites" else "Add to favourites",
                    26.dp, 44.dp, { onToggleFavorite(track) },
                    tint = if (isFav) Color(0xFFFF3B4E) else grey
                )
                ImmBare(Icons.Rounded.MoreVert, "Track options", 26.dp, 44.dp, { showOptions = true }, tint = grey)
            }

            if (playbackState.error != null) {
                Text(
                    "Couldn't play this track. Tap to retry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.clickable { onTogglePlayPause() }.padding(top = 8.dp)
                )
            }

            // ---- Progress ----
            Spacer(Modifier.height(40.dp))
            ThinSlider(
                value = if (isScrubbing) scrubProgress else fraction,
                onValueChange = { isScrubbing = true; scrubProgress = it },
                onValueChangeFinished = {
                    onSeekTo((scrubProgress * durationMs).toLong())
                    isScrubbing = false
                },
                loading = playbackState.isBuffering && !isScrubbing,
                idleHeight = 4.dp,
                activeHeight = 8.dp,
                activeColor = accent.copy(alpha = 0.65f),
                inactiveColor = Color.White.copy(alpha = 0.08f)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTimeMs(positionMs), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = grey)
                Text(formatTimeMs(durationMs), style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = grey)
            }

            // ---- Transport ----
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ImmBare(PlayerIcons.Rewind, "Previous", 52.dp, 64.dp, onPrevious, tint = accent)
                if (playbackState.isBuffering) {
                    Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(38.dp), strokeWidth = 3.dp, color = accent)
                    }
                } else {
                    ImmBare(
                        when {
                            playbackState.error != null -> Icons.Rounded.Refresh
                            playbackState.isPlaying -> Icons.Rounded.Pause
                            else -> Icons.Rounded.PlayArrow
                        },
                        if (playbackState.isPlaying) "Pause" else "Play", 72.dp, 76.dp, onTogglePlayPause, tint = accent
                    )
                }
                ImmBare(PlayerIcons.Forward, "Next", 52.dp, 64.dp, onNext, tint = accent)
            }

            // ---- Equalizer, sung line, queue ----
            Spacer(Modifier.height(36.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ImmBare(PlayerIcons.Sliders, "Equalizer", 24.dp, 44.dp, { openEqualizer() }, tint = grey)
                val line = colorLyrics?.lines?.lastOrNull { it.startTimeMs <= positionMs }?.words
                    ?: colorLyrics?.lines?.firstOrNull()?.words
                Text(
                    line.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clickable { showLyrics = true }.padding(horizontal = 12.dp, vertical = 12.dp)
                )
                ImmBare(PlayerIcons.QueueShuffle, "Queue", 26.dp, 44.dp, { showQueuePage = true }, tint = Color.White.copy(alpha = 0.85f))
            }
            Spacer(Modifier.height(12.dp))
        }

        // Swipe up: the lyrics card.
        val words = colorLyrics
        val cardModifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp).navigationBarsPadding()
        if (words != null && words.lines.isNotEmpty()) {
            SpotifyColorLyricsCard(
                lyrics = words,
                currentPositionMs = positionMs,
                onLineClick = onSeekTo,
                onExpand = { showLyrics = true },
                modifier = cardModifier
            )
        } else {
            Box(cardModifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                if (isLyricsLoading) CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
                else Text("No lyrics for this track.", color = grey)
            }
        }
        }

        if (showQueuePage) BackHandler { showQueuePage = false }
        AnimatedVisibility(
            visible = showQueuePage,
            enter = slideInVertically(tween(320, easing = EmphasizedDecelerate)) { it / 3 } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(220, easing = EmphasizedAccelerate)) { it / 3 } + fadeOut(tween(180))
        ) {
            QueueScreen(
                current = track,
                queue = playbackQueue,
                look = look,
                fraction = fraction,
                isPlaying = playbackState.isPlaying,
                isShuffle = isShuffle,
                isRepeat = isRepeat,
                onClose = { showQueuePage = false },
                onTogglePlayPause = onTogglePlayPause,
                onPlay = onPlayTrackFromQueue,
                onMove = onMoveQueueItem,
                onRemove = onRemoveFromQueue,
                onClear = onClearQueue,
                onToggleShuffle = onToggleShuffle,
                onToggleRepeat = onToggleRepeat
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
            onViewAlbum = {
                showOptions = false
                val albUri = track.albumUri ?: if (track.album.isNotBlank()) "spotify:album:${track.id}" else null
                if (albUri != null) onViewAlbum(albUri)
            },
            onViewArtist = {
                showOptions = false
                val artUri = track.artistUri ?: if (track.artist.isNotBlank()) "spotify:artist:${track.artist}" else null
                if (artUri != null) onViewArtist(artUri, track.artist)
            }
        )

        if (showLyrics) {
            BackHandler { showLyrics = false }
            FullScreenLyricsViewer(
                track = track,
                lyrics = colorLyrics,
                isLoading = isLyricsLoading,
                currentPositionMs = positionMs,
                onSeekTo = onSeekTo,
                onClose = { showLyrics = false }
            )
        }
    }
}

@Composable
private fun ImmBare(icon: ImageVector, description: String, iconSize: Dp, touch: Dp, onClick: () -> Unit, tint: Color = Color.White) {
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
                            text = line.words.ifEmpty { "♪" },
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
