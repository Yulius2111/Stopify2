package com.shashwat.stopify.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import com.shashwat.stopify.PlaybackQueueStore
import com.shashwat.stopify.data.LocalMusic
import com.shashwat.stopify.data.PlaylistRemoval
import com.shashwat.stopify.data.SpotifyPlaylistDetails
import com.shashwat.stopify.data.StopifyDownloadManager
import com.shashwat.stopify.data.YtDownload
import com.shashwat.stopify.player.SpotifyAudioPlayer
import com.shashwat.stopify.ui.components.AddToPlaylistDialog
import com.shashwat.stopify.ui.components.SearchAndAddTracksDialog
import kotlinx.coroutines.launch
import com.shashwat.stopify.data.LibraryKind
import com.shashwat.stopify.data.PlaylistStore
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.ui.screens.SpotifyLink

private const val LIKED = "spotify:user:library:tracks"

/** Playlist terakhir yang dibuka, supaya panel kembali ke sana saat dibuka lagi. */
private var lastOpen: Pair<String, String>? = null

/** Playlist mini di mode video: fiturnya sama dengan halaman playlist. */
@Composable
internal fun VideoPlaylists(
    currentUri: String,
    playing: Boolean,
    onTogglePlay: () -> Unit,
    onPlay: (List<SpotifyTrack>, Int, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("stopify_prefs", 0) }
    val scope = rememberCoroutineScope()
    fun arrange(list: List<SpotifyPlaylistSummary>) =
        PlaylistStore.sort(list.filter { it.kind == LibraryKind.PLAYLIST }, PlaylistStore.order(prefs))
    var playlists by remember { mutableStateOf(arrange(PlaylistStore.merge(prefs, emptyList()))) }
    var open by remember { mutableStateOf(lastOpen) } // uri, nama
    var detail by remember { mutableStateOf<SpotifyPlaylistDetails?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var addTo by remember { mutableStateOf<SpotifyTrack?>(null) }
    var addSongs by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun show(target: Pair<String, String>?) {
        lastOpen = target
        open = target
        detail = null
    }

    LaunchedEffect(Unit) {
        SpotifyLink.client?.fetchFullLibrary(prefs)?.onSuccess { playlists = arrange(PlaylistStore.merge(prefs, it)) }
    }
    LaunchedEffect(open, reload, PlaylistRemoval.version) {
        val uri = open?.first ?: return@LaunchedEffect
        loading = true
        detail = SpotifyLink.client?.fetchPlaylistDetails(uri, prefs)?.getOrNull()
        loading = false
    }

    Column(
        modifier
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            // Ketukan di area kosong panel tidak tembus ke video.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Text(
            open?.let { "‹  " + it.second } ?: "Playlists",
            Modifier.fillMaxWidth().clickable(enabled = open != null) { show(null) }.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        val target = open
        if (target == null) LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
            item { PanelRow("Liked Songs", "", null) { show(LIKED to "Liked Songs") } }
            items(playlists) { p -> PanelRow(p.name, p.ownerName, p.coverUrl) { show(p.uri to p.name) } }
        } else {
            val list = detail
            val uri = target.first
            val custom = uri.contains("local_")
            val liked = PlaylistRemoval.isLiked(uri)
            val id = uri.substringAfterLast(":")
            var saved by remember(uri) { mutableStateOf(PlaylistStore.saved(prefs).any { it.id == id }) }
            fun play(index: Int, shuffle: Boolean) {
                val tracks = list?.tracks ?: return
                PlaylistRemoval.playingFrom(prefs, uri, list.name, tracks)
                onPlay(tracks, index, shuffle)
            }
            if (list == null) {
                if (loading) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                } else Text("Lagu tidak bisa diambil", Modifier.padding(16.dp), color = Color.White)
            } else {
                Text(
                    "${list.tracks.size} songs", Modifier.padding(horizontal = 16.dp),
                    color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val here = list.tracks.any { it.uri == currentUri }
                    RoundIcon(if (here && playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play") {
                        if (here) onTogglePlay() else play(0, false)
                    }
                    RoundIcon(Icons.Rounded.Shuffle, "Shuffle") { play(0, true) }
                    if (custom) {
                        RoundIcon(Icons.Rounded.Add, "Add Songs") { addSongs = true }
                        RoundIcon(Icons.Rounded.DeleteOutline, "Delete Playlist") { confirmDelete = true }
                    } else if (!liked) RoundIcon(if (saved) Icons.Rounded.Check else Icons.Rounded.Add, "Simpan playlist") {
                        if (saved) PlaylistStore.remove(prefs, id)
                        else PlaylistStore.save(prefs, SpotifyPlaylistSummary(id, "spotify:playlist:$id",
                            list.name, list.ownerName, list.coverUrl, list.tracks.size))
                        saved = !saved
                    }
                }
                if (list.tracks.isEmpty()) Text("This playlist is empty", Modifier.padding(16.dp), color = Color.White)
                else LazyColumn(contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(list.tracks.size) { i ->
                        val t = list.tracks[i]
                        PanelRow(t.name, t.artist, t.coverUrl, t.uri == currentUri, number = i + 1,
                            trailing = { TrackMenu(t) { addTo = t } }) { play(i, false) }
                    }
                }
            }
        }
    }

    val client = SpotifyLink.client ?: return
    addTo?.let { track ->
        AddToPlaylistDialog(track, client, prefs, onDismiss = { addTo = null }, onTrackAdded = { addTo = null; reload++ })
    }
    detail?.let { list ->
        if (addSongs) SearchAndAddTracksDialog(
            playlistId = list.id, playlistName = list.name, client = client, prefs = prefs,
            onDismiss = { addSongs = false }, onTrackAdded = { reload++ }
        )
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Playlist") },
            text = { Text("Are you sure you want to delete '${list.name}'?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        client.deletePlaylist(list.id, prefs)
                        confirmDelete = false
                        playlists = playlists.filter { it.id != list.id }
                        show(null)
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, Modifier.size(22.dp), tint = Color.White) }
}

/** Titik tiga per lagu, isinya sama dengan menu lagu di halaman playlist. */
@Composable
private fun TrackMenu(track: SpotifyTrack, onAddToPlaylist: () -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(32.dp).clip(CircleShape).clickable { expanded = true }, contentAlignment = Alignment.Center) {
            Text("⋮", color = Color.White, fontSize = 18.sp)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            val downloads = remember { StopifyDownloadManager.getInstance(context) }
            val downloaded by downloads.downloadedTrackIds.collectAsState()
            val favorite = SpotifyLink.isLiked(track)
            fun enqueue(next: Boolean) {
                PlaybackQueueStore.queue.removeAll { it.uri == track.uri }
                if (next) PlaybackQueueStore.queue.add(0, track) else PlaybackQueueStore.queue.add(track)
                SpotifyAudioPlayer.getInstance(context).clearPreloadedNext()
            }
            @Composable
            fun entry(label: String, action: () -> Unit) =
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; action() })
            entry("Play Next") { enqueue(true) }
            entry("Add to Queue") { enqueue(false) }
            entry("Add to Playlist", onAddToPlaylist)
            entry(if (favorite) "Remove from Favourite" else "Add to Favourite") { SpotifyLink.onLike(track, !favorite) }
            entry("Download Spotify") { com.shashwat.stopify.data.SpotifyDownload.start(context, track) }
            entry("Download YT") { YtDownload.choose(context, track) }
            if (track.id in downloaded) entry("Remove Download") { downloads.toggleDownload(track) }
        }
    }
}

@Composable
private fun PanelRow(
    title: String, subtitle: String, cover: String?, playing: Boolean = false,
    number: Int? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (number != null) Text("$number", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text("♪", color = Color.White)
            if (!cover.isNullOrEmpty()) AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, color = if (playing) Color(0xFF1ED760) else Color.White, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) Text(
                subtitle, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}
