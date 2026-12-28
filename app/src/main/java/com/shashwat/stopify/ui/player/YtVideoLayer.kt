package com.shashwat.stopify.ui.player

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.YtDownload
import com.shashwat.stopify.player.SpotifyAudioPlayer
import kotlinx.coroutines.delay

private const val ORIGIN = "https://com.shashwat.stopify"
private const val PAGE = """<body style="margin:0;background:#000"><style>iframe{position:fixed;top:0;left:0;width:100vw;height:100vh;border:0}</style><div id="v"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p,ready=false,want=null;
function load(id,t){want=[id,t];if(ready){p.mute();p.loadVideoById(id,t)}}
function onYouTubeIframeAPIReady(){p=new YT.Player('v',{width:'100%',height:'100%',
playerVars:{controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,origin:'$ORIGIN'},
events:{onReady:function(){ready=true;if(want)load(want[0],want[1])},onError:function(){app.error()}}});
setInterval(function(){if(ready&&p.getVideoData)app.tick(p.getVideoData().video_id||'',p.getPlayerState(),p.getCurrentTime(),p.getDuration())},250)}
document.body.style.height='100vh'</script></body>"""

private data class Tick(val id: String = "", val state: Int = -1, val time: Float = 0f, val length: Float = 0f)

private class VideoBridge(val web: WebView, val onTick: (Tick) -> Unit, val onError: () -> Unit) {
    @JavascriptInterface fun tick(id: String, state: Int, time: Float, length: Float) {
        web.post { onTick(Tick(id, state, time, length)) }
    }
    @JavascriptInterface fun error() { web.post { onError() } }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun YtVideoLayer(
    track: SpotifyTrack,
    nextTrack: SpotifyTrack?,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val player = remember { SpotifyAudioPlayer.getInstance(context) }
    val audio by player.playbackState.collectAsState()
    // "lead": berapa detik video dimajukan supaya pas dengan audio; disetel sendiri tiap transisi.
    val prefs = remember { context.getSharedPreferences("video_sync", 0) }
    var tick by remember { mutableStateOf(Tick()) }
    var ids by remember(track.id) { mutableStateOf<List<String>?>(null) }
    var candidate by remember(track.id) { mutableIntStateOf(0) }
    var handed by remember(track.id) { mutableStateOf(false) } // suara sudah pindah ke video
    var paused by remember(track.id) { mutableStateOf(false) }
    var ended by remember(track.id) { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(false) }
    val videoId = ids?.getOrNull(candidate)

    val web = remember {
        WebView(context).apply {
            // Tanpa ukuran eksplisit, tinggi halaman bisa terbaca 0 dan videonya tidak tampak.
            layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
            webChromeClient = android.webkit.WebChromeClient()
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
        }.also { w ->
            w.addJavascriptInterface(VideoBridge(w, { tick = it }, { candidate++; handed = false }), "app")
            // Base URL https mencegah YouTube error 153.
            w.loadDataWithBaseURL(ORIGIN, PAGE.replace("\$ORIGIN", ORIGIN), "text/html", "utf-8", null)
        }
    }
    fun js(code: String) = web.evaluateJavascript("if(ready){$code}", null)

    fun close() {
        if (handed) {
            player.seekTo((tick.time * 1000).toLong())
            if (!paused) player.play()
        }
        onClose()
    }
    BackHandler { close() }
    val closeNow by rememberUpdatedState<() -> Unit> { close() }
    fun previous() {
        if (handed && tick.time > 3f) js("p.seekTo(0,true)") else { if (handed) player.seekTo(0L); onPrevious() }
    }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) closeNow() }
        activity?.lifecycle?.addObserver(observer)
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, web) }
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        // Langsung layar penuh horizontal.
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars?.show(WindowInsetsCompat.Type.systemBars())
            web.destroy()
        }
    }

    LaunchedEffect(track.id) {
        js("p.stopVideo()")
        ids = YtDownload.videoIds(track)
    }

    // Audio tetap jalan sambil video dimuat diam-diam, lalu suara dipindah.
    LaunchedEffect(videoId) {
        val id = videoId ?: return@LaunchedEffect
        delay(300) // tunggu posisi lagu yang baru terbaca
        player.updateProgress()
        val lead = prefs.getFloat("lead", 0.8f)
        val started = SystemClock.elapsedRealtime()
        web.evaluateJavascript("load('$id',${player.playbackState.value.currentPositionMs / 1000f + lead})", null)
        while (!(tick.id == id && tick.state == 1)) delay(100)
        player.updateProgress()
        val drift = player.playbackState.value.currentPositionMs / 1000f - tick.time
        if (kotlin.math.abs(drift) > 0.3f) js("p.seekTo(${tick.time + drift + 0.2f},true)")
        js("p.unMute();p.setVolume(100)")
        player.pause()
        handed = true
        prefs.edit().putFloat("lead", (lead + drift * 0.3f).coerceIn(0f, 4f)).apply()
        val ms = SystemClock.elapsedRealtime() - started
        val count = prefs.getInt("count", 0) + 1
        val average = (prefs.getLong("average", ms) * (count - 1) + ms) / count
        prefs.edit().putInt("count", count).putLong("average", average).apply()
        Toast.makeText(context, "Transisi $ms ms (rata-rata $average ms), selisih ${"%.1f".format(drift)} dtk", Toast.LENGTH_SHORT).show()
    }

    // Cegah suara dobel kalau audio dinyalakan dari notifikasi.
    LaunchedEffect(audio.isPlaying) { if (handed && audio.isPlaying) player.pause() }

    LaunchedEffect(tick) {
        if (!handed || tick.id != videoId || tick.length <= 0f) return@LaunchedEffect
        val left = tick.length - tick.time
        if (left < 20f) nextTrack?.let { YtDownload.videoIds(it) } // siapkan link berikutnya
    }
    // Pindah sedikit sebelum habis supaya layar rekomendasi YouTube tidak muncul.
    LaunchedEffect(tick.state, tick.time) {
        if (handed && !ended && tick.id == videoId && (tick.state == 0 || (tick.length > 0 && tick.length - tick.time < 0.6f))) {
            ended = true
            js("p.pauseVideo()")
            onNext()
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) { delay(3500); showControls = false }
    }

    val blink by rememberInfiniteTransition(label = "cover").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "blink"
    )
    Box(Modifier.zIndex(10f).fillMaxSize().background(Color.Black)) {
        AndroidView({ web }, Modifier.fillMaxSize())
        AnimatedVisibility(!handed, enter = fadeIn(tween(250)), exit = fadeOut(tween(600))) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                AsyncImage(track.coverUrl, null, Modifier.size(260.dp).alpha(blink))
                if (ids != null && videoId == null) Text("Video tidak tersedia", Modifier.align(Alignment.BottomCenter).padding(48.dp), color = Color.White)
            }
        }
        // Lapisan sentuh: WebView tidak pernah menerima ketukan.
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { showControls = !showControls })
        AnimatedVisibility(showControls, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Control(PlayerIcons.Rewind, "Previous", ::previous)
                Control(if (paused || (!handed && !audio.isPlaying)) PlayerIcons.Play else PlayerIcons.Pause, "Play or pause") {
                    if (handed) { paused = !paused; js(if (paused) "p.pauseVideo()" else "p.playVideo()") }
                    else player.togglePlayPause()
                }
                Control(PlayerIcons.Forward, "Next", onNext)
            }
        }
        AnimatedVisibility(showControls, Modifier.align(Alignment.TopStart), fadeIn(), fadeOut()) {
            Text("✕", Modifier.clickable { close() }.padding(24.dp), color = Color.White)
        }
    }
}

@Composable
private fun Control(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(76.dp)) { Icon(icon, description, Modifier.size(56.dp), tint = Color.White) }
}
