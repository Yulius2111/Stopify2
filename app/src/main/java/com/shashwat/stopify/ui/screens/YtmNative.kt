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
import com.shashwat.stopify.R
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import com.shashwat.stopify.data.SpotifyTrack
import app.bloodytube.engine.*
import app.bloodytube.play.Item
import app.bloodytube.play.Now
import app.bloodytube.play.Play
import app.bloodytube.ui.*
import app.bloodytube.ui.music.ShelfView
import app.bloodytube.ui.music.SongRow
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private const val HOST = "https://music.youtube.com"
private val RED = Color(0xFFE0122F)
private val CHIP = Color(0xFF241C1E)
private val DIM = Color(0xFFB5AAAC)
private val GEIST = FontFamily(Font(R.font.geist_regular), Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_half, FontWeight.SemiBold), Font(R.font.geist_bold, FontWeight.Bold))
private val BLOODS = listOf(0xFF7A1424, 0xFF5B2333, 0xFF6B3322, 0xFF4B1D3F, 0xFF842B2B, 0xFF54301F, 0xFF3F1F35, 0xFF8A3A2E, 0xFF611C3A, 0xFF4A2A2A).map { Color(it) }
private val EXPLORE = ImageVector.Builder("Explore", 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(
    "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19zM12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1 1.1,-0.49 1.1,-1.1 -0.49,-1.1 -1.1,-1.1z"),
    fill = SolidColor(Color.White)).build()

/** Bilah Home/Explore, dipasang di bawah mini player. */
internal object YtmNav {
    var visible by mutableStateOf(false)
    var tab by mutableStateOf("Home")
    var again by mutableIntStateOf(0)
}

@Composable
internal fun YtmBar() {
    Row(Modifier.fillMaxWidth().background(Color(0xF2171213)).navigationBarsPadding().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("Home" to Icons.Rounded.Home, "Explore" to EXPLORE).forEach { (name, icon) ->
            val on = YtmNav.tab == name
            Box(Modifier.weight(1f).fillMaxHeight().clickable { YtmNav.tab = name; YtmNav.again++ }, Alignment.Center) {
                Column(Modifier.width(92.dp).clip(RoundedCornerShape(16.dp)).background(if (on) RED else Color.Transparent).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, Modifier.size(24.dp), if (on) Color.White else DIM)
                    Text(name, fontFamily = GEIST, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = if (on) Color.White else DIM)
                }
            }
        }
    }
}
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
internal fun YtmNativeTab(backEnabled: Boolean, onLeave: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val tab = YtmNav.tab
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Shelf>?>(null) }
    var asking by remember { mutableStateOf<Job?>(null) }
    var mood by remember { mutableStateOf("") }
    var login by remember { mutableStateOf(false) }
    var round by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf("") }
    var feed by remember { mutableStateOf<Feed?>(null) }
    var page by remember { mutableStateOf<Pair<Card, List<Track>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(backEnabled && (page != null || searching || mood.isNotEmpty())) {
        if (page != null) page = null else if (searching) searching = false else mood = ""
    }
    LaunchedEffect(YtmNav.again) { if (YtmNav.again > 0) { page = null; searching = false; mood = "" } }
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

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        asking?.cancel()
        found = null
        asking = scope.launch {
            runCatching {
                val songs = (ask("songs", "text" to q) as JSONArray).read { Pick.Song(it.track()) }
                listOf(Shelf("Lagu", "", Shape.Songs, songs), cards("Artis", q, "artists"), cards("Album", q, "albums"), cards("Playlist", q, "playlists"))
            }.onSuccess { all -> found = all.filter { it.picks.isNotEmpty() } }
                .onFailure { if (it !is CancellationException) { found = emptyList(); toast(it.message ?: "Pencarian gagal") } }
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

    val player = remember { com.shashwat.stopify.player.SpotifyAudioPlayer.getInstance(context) }
    val state by player.playbackState.collectAsState()
    LaunchedEffect(state.currentTrack?.uri, state.isPlaying) {
        Play.now.value = Now(state.currentTrack?.let { Item(it.uri.substringAfterLast(':')) }, state.isPlaying)
    }
    SideEffect {
        Nav.play = { songs, at -> play(songs, at) }
        Nav.pick = { open(Pick.Song(it)) }
    }
    LaunchedEffect(Nav.wanted) {
        val card = Nav.wanted ?: return@LaunchedEffect
        Nav.wanted = null
        load(card)
    }
    var dragged by remember { mutableFloatStateOf(0f) }
    BloodTheme {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3D0C14), Color(0xFF0A0708))))
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { dragged = 0f }, onDragEnd = { if (kotlin.math.abs(dragged) > 80.dp.toPx()) onLeave() }) { _, by -> dragged += by }
        }) {
    val pad = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + LibraryTabsHeight, bottom = 220.dp)
    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ login = true }) { Icon(Icons.Rounded.AccountCircle, "Login", Modifier.size(34.dp), if (signedIn()) RED else DIM) }
            Spacer(Modifier.weight(1f))
            IconButton({ searching = true; page = null }) { Icon(Icons.Rounded.Search, "Cari", Modifier.size(28.dp), Color.White) }
        }
    }
        val open = page
        val now = if (searching) found?.let { Feed(it) } else feed
        if (open != null) {
            val (card, songs) = open
            Row(Modifier.statusBarsPadding().padding(top = LibraryTabsHeight).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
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
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Art(card.coverAt(720).ifEmpty { songs.firstOrNull()?.coverAt(720).orEmpty() }, Modifier.size(260.dp))
                        Text(card.title, Modifier.padding(top = 16.dp), style = Type.Huge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text("${songs.size} lagu", style = Type.Small)
                        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(20.dp)) {
                            Button({ play(songs, 0, card.cover) }, colors = ButtonDefaults.buttonColors(RED, Color.White)) { Text("Putar") }
                            Button({ play(songs.shuffled(), 0, card.cover) }, colors = ButtonDefaults.buttonColors(CHIP, Color.White)) { Text("Acak") }
                        }
                    }
                }
                itemsIndexed(songs) { i, song ->
                    SongRow(song, { play(listOf(it), 0) }, current = song.id == state.currentTrack?.uri?.substringAfterLast(':')) { play(songs, i, card.cover) }
                }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
            item { header() }
            if (searching) item {
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
                    textStyle = TextStyle(Color.White, 16.sp, fontFamily = GEIST), cursorBrush = SolidColor(RED),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() })
                ) { field ->
                    Box(Modifier.heightIn(min = 48.dp).background(CHIP, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Search songs, albums, artists", color = DIM)
                        field()
                    }
                }
            }
            if (!searching && failed.isNotEmpty()) item { TextButton({ round++ }, Modifier.padding(16.dp)) { Text("$failed. Coba lagi", color = Color.White) } }
            if (now == null) {
                if (if (searching) asking?.isActive == true else failed.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = RED) }
                return@LazyColumn
            }
            if (!searching && tab == "Home") item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(now.moods) { m ->
                        Text(m.name, Modifier.clip(RoundedCornerShape(12.dp)).background(if (mood == m.key) RED else CHIP)
                            .clickable { mood = if (mood == m.key) "" else m.key }.padding(horizontal = 16.dp, vertical = 10.dp), Color.White)
                    }
                }
            }
            if (!searching && tab == "Explore" && mood.isEmpty()) items(now.moods.chunked(2)) { pair ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                    pair.forEach { m ->
                        val color = BLOODS[m.name.hashCode().mod(BLOODS.size)]
                        Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(color, color.copy(red = color.red * 0.55f, green = color.green * 0.55f, blue = color.blue * 0.55f))))
                            .clickable { mood = m.key }.padding(horizontal = 14.dp), Alignment.CenterStart) {
                            Text(m.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            items(now.shelves) { shelf -> ShelfView(shelf) { play(listOf(it), 0) } }
            if (now.next.isNotEmpty()) item { TextButton({ if (!busy) more(now) }, Modifier.padding(8.dp)) { Text(if (busy) "Memuat…" else "Muat lagi", color = RED) } }
        }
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
