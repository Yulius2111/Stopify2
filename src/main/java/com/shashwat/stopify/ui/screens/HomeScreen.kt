package com.shashwat.stopify.ui.screens

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.platform.LocalContext
import com.shashwat.stopify.data.LocalMusic
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import com.shashwat.stopify.ui.components.RoundAction
import com.shashwat.stopify.ui.components.PrismChip
import com.shashwat.stopify.ui.components.ScreenHeader
import com.shashwat.stopify.ui.components.SectionHeader
import com.shashwat.stopify.ui.components.SpectrumLine
import com.shashwat.stopify.ui.theme.PaneShape
import com.shashwat.stopify.ui.theme.PrismTokens
import com.shashwat.stopify.ui.theme.glassEdge
import com.shashwat.stopify.ui.theme.ink3
import com.shashwat.stopify.ui.theme.pane
import com.shashwat.stopify.data.SpotifyHomeData
import com.shashwat.stopify.data.SpotifyItemType
import com.shashwat.stopify.data.SpotifyMediaItem
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyUserProfile
import com.shashwat.stopify.ui.components.SimpArtistCircleCard
import com.shashwat.stopify.ui.components.SimpSquareCard
import java.util.Calendar

/**
 * Home. Never shows a blocking loader and never clears what is on screen:
 * shelves appear when they arrive, and a background refresh swaps data in place.
 * Songs play on tap; albums and playlists open their own screen (decided by the caller).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SimpHomeScreen(
    homeData: SpotifyHomeData?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecents: () -> Unit = {},
    onMediaItemClick: (SpotifyMediaItem) -> Unit,
    recentlyPlayed: List<SpotifyTrack> = emptyList(),
    onPlayTrack: (SpotifyTrack) -> Unit = {},
    onPlayLocal: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> },
    userProfile: SpotifyUserProfile? = null,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState()
) {
    val scheme = MaterialTheme.colorScheme
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val firstName = userProfile?.displayName?.trim()?.substringBefore(' ').orEmpty()
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(LocalMusic.permission) == PackageManager.PERMISSION_GRANTED)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var rescan by remember { mutableIntStateOf(0) }
    var localSongs by remember { mutableStateOf(LocalMusic.cached) }
    var scanning by remember { mutableStateOf(false) }
    val spin = remember { Animatable(0f) }
    LaunchedEffect(allowed, rescan) {
        if (!allowed) {
            askPermission.launch(LocalMusic.permission)
            return@LaunchedEffect
        }
        scanning = true
        try {
            val started = System.currentTimeMillis()
            localSongs = LocalMusic.load(context)
            // Scan biasanya sekejap; tahan minimal satu putaran supaya kelihatan.
            delay((800L - (System.currentTimeMillis() - started)).coerceAtLeast(0L))
        } finally {
            scanning = false
        }
    }
    LaunchedEffect(scanning) {
        while (scanning) {
            spin.animateTo(spin.value + 360f, tween(800, easing = LinearEasing))
        }
        spin.snapTo(0f)
    }

    // "" = All (selalu ada); selain itu path folder.
    var folder by rememberSaveable { mutableStateOf("") }
    val folders = remember(localSongs) {
        localSongs.mapNotNull { LocalMusic.folders[it.uri] }.distinct()
            .sortedBy { it.substringAfterLast('/').lowercase() }
    }
    val selected = folder.takeIf { it in folders }.orEmpty()
    val shown = remember(localSongs, selected) {
        if (selected.isEmpty()) localSongs else localSongs.filter { LocalMusic.folders[it.uri] == selected }
    }
    val scope = rememberCoroutineScope()
    // Posisi baris tab di dalam daftar: header, (recent), judul musik, lalu tab.
    val tabsIndex = if (recentlyPlayed.isNotEmpty()) 3 else 2

    Box(modifier.fillMaxSize().background(scheme.background).statusBarsPadding()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = PrismTokens.Space.gutter, end = PrismTokens.Space.gutter, bottom = 200.dp)
        ) {
            // Masthead: Prism's page title, light and large, with round glass actions
        item(key = "masthead") {
            ScreenHeader(
                title = if (firstName.isNotEmpty()) firstName else "Your music",
                subtitle = greeting,
                start = 0.dp,
                end = 0.dp
            ) {
                RoundAction(Icons.Rounded.Refresh, "Refresh", Modifier.graphicsLayer { rotationZ = spin.value }, onClick = { onRefresh(); rescan++ })
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                        .border(1.dp, glassEdge(), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "Open settings") { onOpenSettings() },
                    contentAlignment = Alignment.Center
                ) {
                    if (!userProfile?.avatarUrl.isNullOrEmpty()) {
                        AsyncImage(
                            model = userProfile!!.avatarUrl,
                            contentDescription = "Settings",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = (userProfile?.displayName?.firstOrNull() ?: 'S').uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Recents ledger
        if (recentlyPlayed.isNotEmpty()) {
            item(key = "ledger") {
                Column(Modifier.padding(top = 8.dp)) {
                    SectionHeader(title = "Recently played", strapline = "${recentlyPlayed.size} songs", onMore = onOpenRecents)
                    Spacer(Modifier.height(4.dp))
                    recentlyPlayed.take(5).forEach { t -> SongRow(track = t, onClick = { onPlayTrack(t) }) }
                }
            }
        }

        // Songs stored on the phone
        item(key = "local") {
            Column(Modifier.padding(top = 16.dp)) {
                SectionHeader(
                    title = "Musik di perangkat",
                    strapline = if (allowed) "${shown.size} lagu" else null
                )
                if (!allowed) {
                    Button(onClick = { askPermission.launch(LocalMusic.permission) }) { Text("Izinkan akses musik") }
                } else if (localSongs.isEmpty()) {
                    Text("Belum ada file musik.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
        }
        if (allowed && localSongs.isNotEmpty()) {
            stickyHeader(key = "tabs") {
                LazyRow(
                    Modifier.fillMaxWidth().background(scheme.background).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(listOf("") + folders) { path ->
                        FolderTab(
                            label = if (path.isEmpty()) "All" else path.substringAfterLast('/'),
                            selected = path == selected,
                            onClick = {
                                folder = path
                                if (listState.firstVisibleItemIndex > tabsIndex) scope.launch { listState.scrollToItem(tabsIndex) }
                            }
                        )
                    }
                }
            }
            itemsIndexed(shown, key = { _, t -> t.uri }) { i, t ->
                SongRow(track = t, onClick = { onPlayLocal(shown, i) })
            }
        }
        }
        DragScroller(listState, Modifier.align(Alignment.TopEnd).padding(top = 8.dp, bottom = 180.dp))
    }
}

/** Baris lagu polos tanpa nomor: cover, judul, artis. */
@Composable
private fun SongRow(track: SpotifyTrack, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Play ${track.name}") { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(url = track.coverUrl, size = 48.dp, radius = 8.dp)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.name,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FolderTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) Color(0xFF2493FF) else scheme.surfaceContainerHigh)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (selected) Color.White else scheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Tombol di tepi kanan: tahan lalu geser untuk menjelajah daftar dari atas ke bawah. */
@Composable
private fun DragScroller(state: LazyListState, modifier: Modifier = Modifier) {
    if (!state.canScrollForward && !state.canScrollBackward) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf<Float?>(null) }
    fun last() = (state.layoutInfo.totalItemsCount - state.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
    val position by remember(state) {
        derivedStateOf {
            if (!state.canScrollForward) 1f else (state.firstVisibleItemIndex.toFloat() / last()).coerceIn(0f, 1f)
        }
    }
    BoxWithConstraints(modifier.fillMaxHeight().width(32.dp)) {
        val travel = (constraints.maxHeight - with(LocalDensity.current) { 56.dp.toPx() }).coerceAtLeast(1f)
        Column(
            Modifier
                .offset { IntOffset(0, ((dragging ?: position) * travel).roundToInt()) }
                .size(32.dp, 56.dp)
                .clip(CircleShape)
                .background(Color(0xE60B3A6B))
                .pointerInput(travel) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = position },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            val next = ((dragging ?: position) + dy / travel).coerceIn(0f, 1f)
                            dragging = next
                            val target = if (next >= 0.999f) state.layoutInfo.totalItemsCount - 1 else (next * last()).roundToInt()
                            scope.launch { state.scrollToItem(target.coerceAtLeast(0)) }
                        }
                    )
                },
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            repeat(2) { Box(Modifier.size(18.dp, 2.dp).background(Color.White.copy(alpha = 0.6f))) }
        }
    }
}

@Composable
private fun Cover(url: String?, size: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Album, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
        if (!url.isNullOrEmpty()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
