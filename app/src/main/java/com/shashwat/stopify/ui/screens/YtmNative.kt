package com.shashwat.stopify.ui.screens

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bloodytube.data.Account
import app.bloodytube.data.YouTube
import app.bloodytube.engine.Card
import app.bloodytube.engine.Track
import app.bloodytube.play.Item
import app.bloodytube.play.Now
import app.bloodytube.play.Play
import app.bloodytube.ui.*
import app.bloodytube.ui.music.MixPage
import app.bloodytube.ui.music.MusicExplore
import app.bloodytube.ui.music.MusicFound
import app.bloodytube.ui.music.MusicHome
import app.bloodytube.ui.music.MusicSearch
import app.bloodytube.ui.music.work
import app.bloodytube.ui.shell.LocalTop
import com.shashwat.stopify.data.PlaylistStore
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.SpotifyTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Tab Home/Explore; bilahnya dipasang di bawah mini player (lihat Navbar). */
internal object YtmNav {
    var visible by mutableStateOf(false)
    var tab by mutableStateOf("Home")
}

private fun Track.app() =
    SpotifyTrack("yt_$id", "youtube:track:$id", title, artist, album, cover.ifEmpty { null }, durationMs)

private fun play(songs: List<Track>, at: Int) = YtMusicLink.onPlay(songs.map { it.app() }, at)

private var starting: Job? = null

/** Satu lagu; dengan [radio] lagu-lagu serupa ikut jadi antrean. */
private fun start(track: Track, radio: Boolean) {
    starting?.cancel()
    starting = work.launch {
        val all = if (!radio) emptyList() else try {
            YouTube.radio(track.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val at = all.indexOfFirst { it.id == track.id }
        if (at < 0) play(listOf(track), 0) else play(all, at)
    }
}

private fun save(context: Context, card: Card) {
    val id = card.id.removePrefix("VL")
    PlaylistStore.save(
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE),
        SpotifyPlaylistSummary(id, "youtube:playlist:$id", card.title, YtMusicLink.OWNER, card.cover.ifEmpty { null }, 0)
    )
    android.widget.Toast.makeText(context, "Masuk ke playlist di Home", android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
internal fun YtmNativeTab(backEnabled: Boolean, onSwipe: (Float) -> Unit, onSwipeEnd: (Float) -> Unit) {
    val context = LocalContext.current
    var login by remember { mutableStateOf(false) }

    SideEffect {
        Nav.play = { songs, at -> play(songs, at) }
        Nav.pick = { start(it, false) }
        Nav.radio = { start(it, true) }
        Nav.playNext = { YtMusicLink.onPlayNext(it.app()) }
        Nav.addQueue = { YtMusicLink.onAddQueue(it.app()) }
        Nav.isLiked = { YtMusicLink.isLiked(it.app()) }
        Nav.toggleLike = { YtMusicLink.onLike(it.app()) }
        Nav.save = { at, card -> save(at, card) }
        Nav.playerOpen = !backEnabled
    }

    val player = remember { com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(context) }
    val state by player.playbackState.collectAsState()
    LaunchedEffect(state.currentTrack?.uri, state.isPlaying) {
        Play.now.value = Now(state.currentTrack?.let { Item(it.uri.substringAfterLast(':')) }, state.isPlaying)
    }

    // Playlist simpanan yang dibuka dari Home aplikasi.
    LaunchedEffect(YtMusicLink.wanted) {
        val id = YtMusicLink.wanted ?: return@LaunchedEffect
        Nav.go(Spot.Mix(Card(id, "Playlist")))
        YtMusicLink.wanted = null
    }

    BackHandler(backEnabled && Nav.stack.isNotEmpty()) { Nav.back() }

    val who by Account.who.collectAsState()
    val header: @Composable () -> Unit = {
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val me by produceState<app.bloodytube.engine.Profile?>(null, who) { value = if (Account.signedIn) ytmProfile() else null }
            val photo = me?.photo.orEmpty()
            if (photo.isEmpty()) Tap(Icons.Rounded.AccountCircle, "Login", size = 34.dp, tint = if (Account.signedIn) Ink.Blood else Ink.Dim) { login = true }
            else androidx.compose.material3.IconButton({ login = true }, Modifier.size(48.dp)) {
                app.bloodytube.ui.Face(photo, me?.name.orEmpty(), 34.dp)
            }
            Tap(Icons.Rounded.Search, "Cari", size = 28.dp) { Nav.go(Spot.Search) }
        }
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LibraryTabsHeight
    val pad = PaddingValues(top = top, bottom = 220.dp)
    val below = PaddingValues(bottom = 220.dp)
    val held = rememberSaveableStateHolder()

    BloodTheme {
        Box(
            Modifier.fillMaxSize().background(Color(0xFF030303))
                // Halaman ikut jari, sama seperti geser Home ke Local.
                .draggable(
                    rememberDraggableState { onSwipe(-it) }, Orientation.Horizontal,
                    onDragStopped = { onSwipeEnd(it) }
                )
        ) {
            val spot = Nav.stack.lastOrNull()
            val place = spot?.toString() ?: YtmNav.tab
            key(place, who) {
                held.SaveableStateProvider(place) {
                    when (spot) {
                        null -> if (YtmNav.tab == "Home") MusicHome(pad, header) else MusicExplore(pad, header)
                        Spot.Search -> CompositionLocalProvider(LocalTop provides top) { MusicSearch() }
                        is Spot.MusicFound -> CompositionLocalProvider(LocalTop provides top) { MusicFound(spot.query, below) }
                        is Spot.Mix -> CompositionLocalProvider(LocalTop provides top) { MixPage(spot.card, below) }
                    }
                }
            }
        }
    }

    if (login) YtmProfile { login = false }
}
