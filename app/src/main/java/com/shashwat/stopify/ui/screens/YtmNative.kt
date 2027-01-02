package com.shashwat.stopify.ui.screens

import android.webkit.CookieManager
import com.shashwat.stopify.data.PlaylistStore
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.YtDefault
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import app.bloodytube.engine.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private const val HOST = "https://music.youtube.com"
private val RED = Color(0xFFE0142F)
private val cache = HashMap<String, Feed>()

private class Feed(val shelves: List<Shelf>, val moods: List<Mood> = emptyList(), val next: String = "")

private fun cookie() = CookieManager.getInstance().getCookie(HOST).orEmpty()
private fun signedIn() = cookie().contains("SAPISID=")

private suspend fun ask(op: String, vararg with: Pair<String, Any>) =
    Engine.ask(op, mapOf("cookie" to if (signedIn()) cookie() else "") + with)

private fun Track.app(fallback: String = "") =
    SpotifyTrack("yt_$id", "youtube:track:$id", title, artist, album, cover.ifEmpty { fallback }.ifEmpty { null }, durationMs)

private suspend fun mix(id: String) = (ask("mix", "id" to id) as JSONObject).songs().tracks

private suspend fun cards(title: String, query: String, kind: String) = Shelf(title, "", Shape.Cards,
    (ask("cards", "text" to query, "params" to kind) as JSONArray).read { Pick.Of(it.card()) })

private suspend fun home(mood: String) = (ask("home", "text" to mood) as JSONObject).musicHome()
    .let { Feed(it.shelves, it.moods, it.next) }

@Composable
internal fun YtmNativeTab(backEnabled: Boolean, onSwipe: (Float) -> Unit, onSwipeEnd: (Float) -> Unit, top: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("Home") }
    var mood by remember { mutableStateOf("") }
    var login by remember { mutableStateOf(false) }
    var round by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf("") }
    var feed by remember { mutableStateOf<Feed?>(null) }
    var page by remember { mutableStateOf<Pair<Card, List<Track>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(backEnabled && (page != null || mood.isNotEmpty())) {
        if (page != null) page = null else mood = ""
    }
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()

    val key = "$tab|$mood"
    LaunchedEffect(key, round) {
        failed = ""
        feed = cache[key]
        if (feed != null) return@LaunchedEffect
        try {
            val got = if (tab == "Home" || mood.isNotEmpty()) home(mood) else Feed(
                listOf(cards("Top hits", "top hits", "playlists"), cards("Rilis baru", "new releases", "albums")), home("").moods)
            cache[key] = got
            feed = got
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // termasuk library yang gagal dimuat
            failed = e.message ?: "Engine tidak bisa dimuat"
        }
    }

    suspend fun load(card: Card) {
        runCatching { mix(card.id) }
            .onSuccess { if (it.isEmpty()) toast("Daftar lagu kosong") else page = card to it }
            .onFailure { toast(it.message ?: "Daftar lagu tidak bisa diambil") }
    }

    LaunchedEffect(YtMusicLink.wanted) {
        val id = YtMusicLink.wanted ?: return@LaunchedEffect
        load(Card(id, "Playlist"))
        YtMusicLink.wanted = null
    }

    fun play(songs: List<Track>, at: Int, cover: String = "") = YtMusicLink.onPlay(songs.map { it.app(cover) }, at)

    fun open(pick: Pick) {
        scope.launch {
            when (pick) {
                is Pick.Of -> load(pick.card)
                is Pick.Song -> {
                    val radio = runCatching { mix("RDAMVM${pick.track.id}") }.getOrDefault(emptyList())
                    val at = radio.indexOfFirst { it.id == pick.track.id }
                    if (at < 0) play(listOf(pick.track), 0) else play(radio, at)
                }
            }
        }
    }

    fun more(now: Feed) {
        busy = true
        scope.launch {
            runCatching { (ask("home_more", "next" to now.next) as JSONObject).musicHome() }
                .onSuccess { val all = Feed(now.shelves + it.shelves, now.moods, it.next); cache[key] = all; feed = all }
                .onFailure { toast(it.message ?: "Gagal memuat") }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3D0C14), Color(0xFF0A0708))))
        .draggable(rememberDraggableState { onSwipe(-it) }, Orientation.Horizontal, onDragStopped = { onSwipeEnd(-it) })) {
        top()
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            listOf("Home", "Explore").forEach { name ->
                Button({ tab = name; mood = ""; page = null }, colors = ButtonDefaults.buttonColors(if (tab == name) RED else Color(0xFF241A1C), Color.White)) { Text(name) }
            }
            Spacer(Modifier.weight(1f))
            TextButton({ login = true }) { Text(if (signedIn()) "Akun" else "Login", color = Color.White) }
        }
        val open = page
        val now = feed
        if (open != null) {
            val (card, songs) = open
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                TextButton({ page = null }) { Text("Kembali", color = Color.White) }
                Text(card.title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!card.isArtist && !card.id.startsWith("MPRE")) TextButton({
                    val id = card.id.removePrefix("VL")
                    PlaylistStore.save(context.getSharedPreferences("stopify_prefs", android.content.Context.MODE_PRIVATE),
                        SpotifyPlaylistSummary(id, "youtube:playlist:$id", card.title, YtMusicLink.OWNER, card.cover.ifEmpty { null }, 0))
                    toast("Masuk ke playlist di Home")
                }) { Text("Simpan ke Home", color = RED) }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 160.dp)) {
                itemsIndexed(songs) { i, song ->
                    Column(Modifier.fillMaxWidth().clickable { play(songs, i, card.cover) }.padding(16.dp, 8.dp)) {
                        Text(song.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, color = Color.Gray, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        } else if (failed.isNotEmpty()) TextButton({ round++ }, Modifier.padding(16.dp)) { Text("$failed. Coba lagi", color = Color.White) }
        else if (now == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = RED)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 160.dp)) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(now.moods) { m ->
                        FilterChip(mood == m.key, { mood = if (mood == m.key) "" else m.key }, { Text(m.name, color = Color.White) })
                    }
                }
            }
            items(now.shelves) { shelf ->
                Text(shelf.title, Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shelf.picks) { pick ->
                        val cover = when (pick) { is Pick.Song -> pick.track.coverAt(360); is Pick.Of -> pick.card.coverAt(360) }
                        val title = when (pick) { is Pick.Song -> pick.track.title; is Pick.Of -> pick.card.title }
                        val by = when (pick) { is Pick.Song -> pick.track.artist; is Pick.Of -> pick.card.by }
                        Column(Modifier.width(150.dp).clickable { open(pick) }) {
                            AsyncImage(cover, null, Modifier.size(150.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                            Text(title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(by, color = Color.Gray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (now.next.isNotEmpty()) item { TextButton({ if (!busy) more(now) }, Modifier.padding(8.dp)) { Text(if (busy) "Memuat…" else "Muat lagi", color = RED) } }
        }
    }

    if (login) Dialog({ login = false; cache.clear(); page = null; feed = null; round++ }, DialogProperties(usePlatformDefaultWidth = false)) {
        AndroidView(modifier = Modifier.fillMaxSize(), onRelease = { it.destroy() }, factory = {
            WebView(it).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                webViewClient = WebViewClient()
                loadUrl("https://accounts.google.com/ServiceLogin?continue=$HOST/")
            }
        })
    }
}
