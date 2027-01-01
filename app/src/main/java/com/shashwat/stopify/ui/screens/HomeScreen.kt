package com.shashwat.stopify.ui.screens

import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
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

/** Lagu di HP beserta tab foldernya; [header] adalah judul dan chip milik Library. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DeviceMusicList(
    header: @Composable () -> Unit,
    rescan: Int,
    onPlayLocal: (List<SpotifyTrack>, Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(LocalMusic.permission) == PackageManager.PERMISSION_GRANTED)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var localSongs by remember { mutableStateOf(LocalMusic.cached) }
    LaunchedEffect(allowed, rescan, LocalMusic.revision, LibraryScan.running, com.shashwat.stopify.data.SongDb.revision) {
        if (!allowed) askPermission.launch(LocalMusic.permission) else localSongs = LocalMusic.load(context)
    }

    // "" = All (selalu ada); selain itu path folder.
    var folder by rememberSaveable { mutableStateOf("") }
    val folders = remember(localSongs) {
        localSongs.mapNotNull { LocalMusic.folders[it.uri] }.distinct()
            .sortedBy { it.substringAfterLast('/').lowercase() }
    }
    val selected = folder.takeIf { it in folders }.orEmpty()
    var searching by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(localSongs, selected, query) {
        // Saat mencari: semua folder, dan "-" atau "_" di nama file dianggap spasi.
        fun plain(text: String) = text.lowercase().replace(Regex("[_\\-.\\s]+"), " ")
        val words = plain(query).split(" ").filter { it.isNotEmpty() }
        fun matches(song: SpotifyTrack) = plain("${song.name} ${song.artist}").let { text -> words.all { it in text } }
        when {
            words.isNotEmpty() -> localSongs.filter(::matches)
            else -> localSongs.filter { selected.isEmpty() || LocalMusic.folders[it.uri] == selected }
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Tinggi status bar + tab melayang: baris folder menempel tepat di bawahnya.
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LibraryTabsHeight
    val folderScroll = rememberScrollState()
    val folderRow: @Composable () -> Unit = {
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        fun close() {
            searching = false
            typed = ""
            query = ""
            focusManager.clearFocus()
        }
        androidx.activity.compose.BackHandler(enabled = searching) { close() }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            val width by androidx.compose.animation.core.animateDpAsState(
                if (searching) maxWidth else 36.dp,
                androidx.compose.animation.core.tween(280), label = "cari"
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.width(width).height(36.dp).clip(CircleShape)
                        .background(scheme.surfaceContainerHigh.copy(alpha = 0.95f))
                        .clickable(enabled = !searching) { searching = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Search, contentDescription = "Cari file", tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp))
                    }
                    if (searching) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Search
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                                query = typed.trim()
                                focusManager.clearFocus()
                                scope.launch { listState.scrollToItem(0) }
                            }),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                            modifier = Modifier.weight(1f).focusRequester(focus)
                        )
                        Box(Modifier.size(36.dp).clickable { close() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, contentDescription = "Tutup", tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp))
                        }
                        // Keyboard muncul hanya saat baru dibuka, bukan saat kembali ke tab ini.
                        LaunchedEffect(Unit) { if (typed.isEmpty()) focus.requestFocus() }
                    }
                }
                Row(
                    Modifier.weight(1f).padding(start = 8.dp).horizontalScroll(folderScroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (listOf("") + folders).forEach { path ->
                        FolderTab(
                            label = when (path) {
                                "" -> "All"
                                else -> path.substringAfterLast('/')
                            },
                            selected = path == selected,
                            onClick = {
                                folder = path
                                scope.launch { listState.scrollToItem(0) }
                            }
                        )
                    }
                }
            }
        }
    }
    var headerHeight by remember { mutableIntStateOf(0) }
    val headerDp = with(androidx.compose.ui.platform.LocalDensity.current) { headerHeight.toDp() }
    Box(Modifier.fillMaxSize()) {
        // Daftar memenuhi layar, jadi lagu lewat di belakang tab dan chip folder.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = PrismTokens.Space.gutter, end = PrismTokens.Space.gutter, top = headerDp, bottom = 200.dp)
        ) {
            item(key = "info") {
                Column(Modifier.padding(top = 16.dp)) {
                    if (!allowed) {
                        Button(onClick = { askPermission.launch(LocalMusic.permission) }) { Text("Izinkan akses musik") }
                    } else {
                        Text(
                            if (shown.isEmpty()) {
                                if (query.isBlank()) "Belum ada file musik." else "Tidak ada yang cocok."
                            } else "${shown.size} lagu",
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
            itemsIndexed(shown, key = { _, t -> t.uri }) { i, t ->
                SongRow(track = t, onClick = { onPlayLocal(shown, i) })
            }
        }
        Column(Modifier.onSizeChanged { headerHeight = it.height }.padding(horizontal = PrismTokens.Space.gutter)) {
            header()
            folderRow()
        }
        DragScroller(listState, Modifier.align(Alignment.TopEnd).padding(top = topInset + 60.dp, bottom = 180.dp))
    }
}

/** Baris lagu polos tanpa nomor: cover, judul, artis. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun SongRow(track: SpotifyTrack, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    var menu by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val unavailable = com.shashwat.stopify.data.Offline.active &&
        !com.shashwat.stopify.data.Offline.playable(context, track)

    // Sisipkan ke antrean: next = tepat setelah lagu sekarang, selain itu paling akhir.
    fun enqueue(next: Boolean) {
        menu = false
        val player = com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(context)
        val current = player.playbackState.value.currentTrack
        if (current == null) {
            onClick()
            return
        }
        val queue = com.shashwat.stopify.PlaybackQueueStore.queue
        queue.removeAll { it.uri == track.uri }
        if (next) queue.add(0, track) else queue.add(track)
        player.clearPreloadedNext()
    }
    Box {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .graphicsLayer { alpha = if (unavailable) 0.35f else 1f }
            .combinedClickable(onClickLabel = "Play ${track.name}", onLongClick = { menu = true }) { if (!unavailable) onClick() }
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
        if (onDelete != null) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Opsi", tint = scheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Play Next") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = { enqueue(true) }
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = {
                            menu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
        if (onDelete == null) {
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("Putar selanjutnya") }, onClick = { enqueue(true) })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Masukkan ke antrean akhir") }, onClick = { enqueue(false) })
            }
        }
    }
}

@Composable
private fun FolderTab(label: String, selected: Boolean, color: Color? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) color ?: Color(0xFF2493FF) else scheme.surfaceContainerHigh.copy(alpha = 0.85f))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (selected) Color.White else color ?: scheme.onSurfaceVariant, maxLines = 1)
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
