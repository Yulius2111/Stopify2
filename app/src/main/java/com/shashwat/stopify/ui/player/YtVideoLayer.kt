package com.shashwat.stopify.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import android.annotation.SuppressLint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import com.shashwat.stopify.ui.look.rememberArtworkColors
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.Icons
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.VideoPick
import com.shashwat.stopify.data.YtDownload
import com.shashwat.stopify.player.SpotifyAudioPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ORIGIN = "https://com.shashwat.stopify"
// Dua pemutar: p yang tampil, q di belakangnya menyimpan awal video lagu berikutnya.
private const val PAGE = """<body style="margin:0;background:#000"><style>body{overflow:hidden}iframe{position:fixed;left:50%;top:50%;border:0}</style><div id="a"></div><div id="b"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p,q,ready=false,spare=false,want=null,later='',next='',held=false,fader=0,wait='',cross=false,mixer=0,filler=0;
function stopFade(){clearInterval(fader);fader=0}
function fade(){if(fader)return;var n=12;fader=setInterval(function(){n--;p.setVolume(Math.round(n*100/12));if(n<=0){stopFade();p.pauseVideo()}},100)}
function unfade(){if(ready&&!cross&&!mixer){stopFade();p.setVolume(100)}}
function gain(k){[p,q].forEach(function(y){var f=y&&y.getIframe&&y.getIframe();if(f&&f.contentWindow)f.contentWindow.postMessage({stopifyGain:k},'*')})}
// Suara baru dibuka setelah video yang diminta benar-benar berjalan, supaya sisa video lama tidak terdengar.
function open(){if(wait&&p.getPlayerState()===1&&p.getVideoData().video_id===wait){wait='';if(cross){cross=false;blend()}else{p.setVolume(100);p.unMute()}}}
// Video baru muncul perlahan di atas frame terakhir video lama, suaranya ikut naik.
function blend(){var now=p,old=q,f=now.getIframe(),n=0;f.style.transition='opacity .8s ease';f.style.opacity=1;now.setVolume(0);now.unMute();
mixer=setInterval(function(){n++;now.setVolume(Math.round(n*10));old.setVolume(Math.max(0,100-n*10));if(n>=10){endMix();old.mute();old.stopVideo();stack()}},80)}
function endMix(){if(mixer&&q){q.mute();q.pauseVideo()}clearInterval(mixer);mixer=0;cross=false}
// Kalau video berikutnya sudah siap, frame terakhir ditahan untuk disilang; kalau belum, dibuang.
function cut(){stopFade();endMix();wait='';p.mute();if(next&&held)p.pauseVideo();else p.stopVideo()}
function load(id,t,a){want=[id,t,a];if(!ready)return;stopFade();endMix();wait=a?id:'';
if(spare&&a&&held&&id===next&&t===0){stopFill();var o=p;p=q;q=o;next='';cross=true;if(p.getCurrentTime()>0.3)p.seekTo(0,true);stack();var f=p.getIframe();f.style.opacity=0;f.style.zIndex=3;p.mute();p.playVideo()}
else{stack();p.mute();p.stopVideo();p.loadVideoById(id,t);p.setVolume(100)}
var now=p;setTimeout(function(){now.unloadModule('captions')},800)}
function stopFill(){clearInterval(filler);filler=0}
// Video cadangan jalan tanpa suara sampai 30 detik pertama tersimpan (paling lama 15 detik), lalu ditahan di awal.
function fill(){var id=next,n=0;stopFill();filler=setInterval(function(){if(next!==id){stopFill();return}
var len=q.getDuration()||0,have=(q.getVideoLoadedFraction()||0)*len;
if((len>0&&have>=Math.min(30,len-1))||++n>=60){stopFill();q.pauseVideo();q.seekTo(0,true)}},250)}
function prepare(id){later=id;if(!spare||id===next)return;stopFill();next=id;held=false;q.mute();q.loadVideoById(id,0)}
function stack(){if(!p||!q||!p.getIframe||!q.getIframe)return;[p,q].forEach(function(y){var s=y.getIframe().style;s.transition='none';s.opacity=1});p.getIframe().style.zIndex=2;q.getIframe().style.zIndex=1}
function make(el,done){return new YT.Player(el,{width:'100%',height:'100%',
playerVars:{cc_load_policy:0,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,origin:'$ORIGIN'},
events:{onReady:done,onError:function(e){if(e.target===p)app.error();else next=''},
onStateChange:function(e){if(e.target===p&&e.data===1)open();if(e.target===q&&next&&!held&&e.data===1){held=true;app.prepared(next);fill()}}}})}
function onYouTubeIframeAPIReady(){
p=make('a',function(){ready=true;fit();if(want)load(want[0],want[1],want[2])});
q=make('b',function(){spare=true;fit();if(later)prepare(later)});
setInterval(function(){if(ready&&p.getVideoData)open();if(ready&&p.getVideoData)app.tick(p.getVideoData().video_id||'',p.getPlayerState(),p.getCurrentTime(),p.getDuration())},250)}
var filled=true;
function zoom(v){if(v===filled)return;filled=v;Array.prototype.forEach.call(document.querySelectorAll('iframe'),function(f){f.style.transition='transform .2s ease,clip-path .2s ease'});fit()}
function fit(){var d=window.devicePixelRatio||1,w=1280/d,h=720/d,s=(filled?Math.max:Math.min)(innerWidth/w,innerHeight/h);
Array.prototype.forEach.call(document.querySelectorAll('iframe'),function(f){f.style.width=w+'px';f.style.height=(h+240)+'px';f.style.transform='translate(-50%,-50%) scale('+s+')';f.style.clipPath=filled?'none':'inset(120px 0px)'});
if(ready&&spare&&!mixer&&!cross)stack()}
onresize=fit;document.body.style.height='100vh'</script></body>"""

// Disuntikkan ke dalam iframe YouTube: kartu / grid rekomendasi tidak pernah digambar.
private const val NO_SUGGESTIONS = """(function(){var s=document.createElement('style');
s.textContent='[class*=ytp-ce-],[class*=videowall],[class*=endscreen],[class*=fullscreen-grid],[class*=suggest],.ytp-ce-element,.ytp-endscreen-content,.html5-endscreen,.ytp-fullscreen-grid,.ytp-videowall-still,.ytp-pause-overlay,.ytp-pause-overlay-container,.ytp-cards-button,.ytp-cards-teaser,.iv-branding{display:none!important;visibility:hidden!important;pointer-events:none!important}';
(function add(){var r=document.head||document.documentElement;if(r)r.appendChild(s);else setTimeout(add,30)})()})();"""

// Disuntikkan juga: YouTube mengecilkan lagu yang keras, volume videonya disamakan lagi dengan volume pemutar.
private const val TRUE_VOLUME = """(function(){function fix(e){var v=e.target,m=document.getElementById('movie_player');
if(v.tagName!=='VIDEO'||!m||!m.getVolume)return;var w=m.getVolume()/100;if(Math.abs(v.volume-w)>0.01)v.volume=w}
addEventListener('volumechange',fix,true);addEventListener('playing',fix,true)})();"""

// Boost suara video, diatur di layar video per 0,5 dB (disimpan sebagai jumlah langkah; 0 = 100%, tanpa boost).
// Nama baru supaya semua mulai dari default +2 dB, termasuk yang pernah tersimpan 0.
private const val VIDEO_BOOST_KEY = "video_boost_v2"
private const val VIDEO_BOOST_DEFAULT = 4 // +2 dB
private const val VIDEO_BOOST_MAX = 12 // +6 dB

private fun videoGain(steps: Int): Double = Math.pow(10.0, steps * 0.5 / 20.0)

// Volume pemutar mentok di 100, jadi boost ditambah lewat Web Audio.
// Hanya disambungkan kalau boost dipakai dan Web Audio sudah jalan; kalau tidak, suara tetap 100% (tidak bisu).
private const val VIDEO_BOOST = """(function(){var C=window.AudioContext||window.webkitAudioContext;if(!C)return;var k=__GAIN__,x,g,cur,done=new WeakSet();
function link(){if(!cur||done.has(cur)||x.state!=='running'||String(cur.currentSrc).indexOf('blob:')!==0)return;
try{var s=x.createMediaElementSource(cur);s.connect(g);done.add(cur)}catch(e){}}
function apply(){if(g)g.gain.value=k;if(!cur||(!x&&k===1))return;
try{if(!x){x=new C();g=x.createGain();g.gain.value=k;g.connect(x.destination)}
if(x.state==='running')link();else x.resume().then(link,function(){})}catch(e){}}
addEventListener('playing',function(e){if(e.target.tagName!=='VIDEO')return;cur=e.target;apply()},true);
addEventListener('message',function(e){if(e.source===parent&&e.data&&typeof e.data.stopifyGain==='number'){k=e.data.stopifyGain;apply()}})})();"""

private data class Tick(val id: String = "", val state: Int = -1, val time: Float = 0f, val length: Float = 0f)

private class VideoBridge(val web: WebView, val onTick: (Tick) -> Unit, val onError: () -> Unit, val onPrepared: (String) -> Unit) {
    @JavascriptInterface fun prepared(id: String) { web.post { onPrepared(id) } }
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
    info: DiscText,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    preferred: String?, // link lagu ini; null = masih dicari, "" = pakai pencarian otomatis
    nextLink: String?, // link lagu berikutnya kalau sudah ketemu
    onNearEnd: () -> Unit, // sudah 60%: cari video lagu berikutnya
    nextNamed: SpotifyTrack?, // lagu berikutnya dengan judul dan artis bersih
    karaokeOn: Boolean,
    onKaraoke: (Boolean) -> Unit,
    onNoKaraoke: (String) -> Unit, // karaoke tidak ada: video klip lagu itu yang dicari
    isFavorite: Boolean, // love yang sama dengan pemutar utama
    onToggleFavorite: () -> Unit,
    onClose: () -> Unit
) {
    val nextReady = !nextLink.isNullOrEmpty()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val player = remember { SpotifyAudioPlayer.getInstance(context) }
    val audio by player.playbackState.collectAsState()
    // "lead": berapa detik video dimajukan supaya pas dengan audio; disetel sendiri tiap transisi.
    val prefs = remember { context.getSharedPreferences("video_sync", 0) }
    var tick by remember { mutableStateOf(Tick()) }
    var preparedId by remember { mutableStateOf("") } // video berikutnya yang sudah siap di pemutar cadangan
    var revealed by remember { mutableStateOf(false) }
    // Karaoke otomatis: hasil dan pilihan per lagu, hanya selama toggle aktif, tidak disimpan.
    val karaokeFound = remember { mutableStateMapOf<String, List<KaraokeClip>>() }
    val karaokeChosen = remember { mutableStateMapOf<String, KaraokeClip>() }
    // Lagu ini dimulai saat karaoke sudah aktif: langsung diputar tanpa bertanya.
    var carried by remember(track.id) { mutableStateOf(karaokeOn) }
    val ready = remember(track.id) {
        if (karaokeOn && revealed) karaokeChosen[track.id] ?: karaokeFound[track.id]?.firstOrNull() else null
    }
    var karaokeId by remember(track.id) { mutableStateOf(ready?.id) }
    var askNow by remember(track.id) { mutableStateOf(false) } // pop-up untuk lagu ini
    var redo by remember(track.id) { mutableStateOf(false) } // tombol cari ulang karaoke
    var dismissedNext by remember(track.id, nextTrack?.id) { mutableStateOf(false) }
    var ids by remember(track.id) {
        mutableStateOf(ready?.let { listOf(it.id) })
    }
    // Judul dan artis yang sudah dibersihkan database, khusus untuk mencari video.
    val named = remember(track.id, info) { track.copy(name = info.title, artist = info.artist) }
    var candidate by remember(track.id) { mutableIntStateOf(0) }
    var searched by remember(track.id) { mutableStateOf(false) } // pencarian cadangan sudah dijalankan
    var handed by remember(track.id) { mutableStateOf(false) } // suara sudah pindah ke video
    var paused by remember(track.id) { mutableStateOf(false) }
    var ended by remember(track.id) { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(false) }
    // true = penuh, false = utuh. Bawaan video klip penuh, karaoke utuh.
    var clipFill by remember { mutableStateOf(true) }
    var karaokeFill by remember { mutableStateOf(false) }
    // Lagu pindah selagi video tampil dan linknya sudah siap: video langsung main dengan suaranya.
    var fresh by remember(track.id) { mutableStateOf(ready != null || (revealed && (!karaokeOn || karaokeFound[track.id]?.isEmpty() == true) && !preferred.isNullOrEmpty())) }
    // Sudah siap di pemutar cadangan: langsung video ke video, tanpa cover berputar.
    val seamless = remember(track.id) { fresh && (karaokeId ?: preferred) == preparedId }
    val videoId = ids?.getOrNull(candidate)
    var searching by remember(track.id) { mutableStateOf(false) }
    var clips by remember(track.id) { mutableStateOf<List<VideoPick.Clip>?>(null) }
    var askAi by remember(track.id) { mutableStateOf(false) } // tombol putar: minta link ke AI Mode
    var askAiPeek by remember(track.id) { mutableStateOf(false) }
    var againKaraoke by remember(track.id) { mutableStateOf(false) } // "Cari ulang" karaoke
    var notice by remember(track.id) { mutableStateOf<String?>(null) }

    // WebView hidup lintas lagu, jadi penanganan error harus selalu memakai state lagu sekarang.
    val failed by rememberUpdatedState<() -> Unit> {
        if (handed) { player.holdStart = false; player.fadeIn(); player.play() }
        handed = false
        candidate++
    }
    val boostPrefs = remember { context.getSharedPreferences("stopify_prefs", 0) }
    var boost by remember { androidx.compose.runtime.mutableIntStateOf(boostPrefs.getInt(VIDEO_BOOST_KEY, VIDEO_BOOST_DEFAULT).coerceIn(0, VIDEO_BOOST_MAX)) }
    val web = remember {
        WebView(context).apply {
                com.shashwat.stopify.data.WifiGate.guard(this)
            // Tanpa ukuran eksplisit, tinggi halaman bisa terbaca 0 dan videonya tidak tampak.
            layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
            webChromeClient = android.webkit.WebChromeClient()
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
        }.also { w ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(
                    w, NO_SUGGESTIONS + TRUE_VOLUME + VIDEO_BOOST.replace("__GAIN__", videoGain(boost).toString()), setOf("https://www.youtube.com", "https://www.youtube-nocookie.com")
                )
            }
            w.addJavascriptInterface(VideoBridge(w, { tick = it }, { failed() }, { preparedId = it }), "app")
            // Base URL https mencegah YouTube error 153.
            w.loadDataWithBaseURL(ORIGIN, PAGE.replace("\$ORIGIN", ORIGIN), "text/html", "utf-8", null)
        }
    }
    // Kecerahan hanya untuk layar video; dikembalikan saat video ditutup.
    var brightness by remember {
        val own = activity?.window?.attributes?.screenBrightness ?: -1f
        val system = android.provider.Settings.System.getInt(
            context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128
        ) / 255f
        val saved = context.getSharedPreferences("stopify_prefs", 0).getFloat("video_brightness", -1f)
        mutableFloatStateOf((if (saved >= 0f) saved else if (own >= 0f) own else system).coerceIn(0.01f, 1f))
    }
    var dimming by remember { mutableStateOf(false) }
    fun applyBrightness(value: Float) {
        activity?.window?.let { it.attributes = it.attributes.apply { screenBrightness = value } }
    }
    fun js(code: String) = web.evaluateJavascript("if(ready){$code}", null)

    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (closing) return
        if (!handed) {
            if (player.holdStart) { player.setVolume(1f); player.releaseHold() }
            onClose(); return
        }
        closing = true
        handed = false // supaya audio tidak dijeda lagi selama perpindahan
        player.holdStart = false
        player.setVolume(0f)
        // Waktu video lama tidak dipakai kalau video lagu ini belum sempat jalan.
        val end = (player.playbackState.value.durationMs - 3_000L).takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo(if (tick.id == videoId) (tick.time * 1000).toLong().coerceIn(0L, end) else 0L)
        if (paused) { player.setVolume(1f); onClose(); return }
        player.setFocusHandling(false)
        player.play()
        scope.launch {
            // Tunggu audio berbunyi, lalu silang pendek: video mengecil, audio membesar.
            var waited = 0
            while (!player.playbackState.value.isPlaying && waited++ < 100) delay(50)
            delay(150)
            // Samakan posisi: audio baru berbunyi agak belakangan, videonya sudah jalan terus.
            val answer = kotlinx.coroutines.CompletableDeferred<Float?>()
            web.evaluateJavascript("p.getCurrentTime()") { answer.complete(it.toFloatOrNull()) }
            val now = answer.await()
            if (now != null) {
                player.updateProgress()
                val drift = now - player.playbackState.value.currentPositionMs / 1000f
                if (kotlin.math.abs(drift) > 0.12f) {
                    player.seekTo(((now + drift) * 1000).toLong().coerceIn(0L, end))
                    delay(150)
                    waited = 0
                    while (!player.playbackState.value.isPlaying && waited++ < 20) delay(50)
                }
            }
            for (step in 1..10) {
                js("p.setVolume(${100 - step * 10})")
                player.setVolume(step / 10f)
                delay(40)
            }
            js("p.pauseVideo()")
            player.setFocusHandling(true)
            onClose()
        }
    }
    /** Pindah lagu dari video: suara video dikecilkan dulu, audio lagu berikutnya masuk halus. */
    fun leave(action: () -> Unit) {
        if (!handed) { action(); return }
        scope.launch {
            for (step in 1..6) {
                js("p.setVolume(${100 - step * 100 / 6})")
                delay(40)
            }
            player.setVolume(0f)
            action()
        }
    }
    BackHandler { close() }
    BackHandler(enabled = clips != null) { clips = null }
    var playlists by remember { mutableStateOf(false) }
    BackHandler(enabled = playlists) { playlists = false }
    val closeNow by rememberUpdatedState<() -> Unit> { close() }
    fun previous() {
        if (handed && tick.time > 3f) js("p.seekTo(0,true)") else leave { if (handed) player.seekTo(0L); onPrevious() }
    }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && revealed) closeNow() }
        activity?.lifecycle?.addObserver(observer)
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, web) }
        // Isi juga area kamera (poni / lubang kamera).
        val window = activity?.window
        val oldCutout = if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes?.layoutInDisplayCutoutMode else null
        if (android.os.Build.VERSION.SDK_INT >= 28) window?.let {
            it.attributes = it.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val oldBrightness = window?.attributes?.screenBrightness ?: -1f
        // Kecerahan terakhir di mode video dipakai lagi.
        if (boostPrefs.contains("video_brightness")) applyBrightness(brightness)
        // Video selalu landscape. "wide": sudah landscape sebelum video dibuka.
        val wide = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        landscapeHold?.disable()
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
            applyBrightness(oldBrightness)
            if (android.os.Build.VERSION.SDK_INT >= 28 && oldCutout != null) window?.let {
                it.attributes = it.attributes.apply { layoutInDisplayCutoutMode = oldCutout }
            }
            // Dibuka dari landscape: tetap landscape. Dari potrait: kembali ke potrait.
            if (wide) {
                activity?.let { holdLandscape(it) }
            } else {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                bars?.show(WindowInsetsCompat.Type.systemBars())
            }
            web.destroy()
            player.holdStart = false
            player.setFocusHandling(true)
            player.setVolume(1f)
        }
    }

    LaunchedEffect(revealed) {
        if (revealed) activity?.window?.let {
            WindowCompat.getInsetsController(it, web).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Selama video yang bersuara, lagu berikutnya tidak boleh autoplay dari audio.
    LaunchedEffect(handed) { if (handed) player.holdStart = true }
    LaunchedEffect(track.id) {
        player.setFocusHandling(true)
        if (!fresh) {
            js("p.stopVideo()")
            // Belum siap: lagu berbunyi dari audio dulu.
            if (revealed) { player.fadeIn(); player.releaseHold() }
        }
    }
    val noKaraoke = karaokeOn && karaokeFound[track.id]?.isEmpty() == true
    LaunchedEffect(track.id, preferred, karaokeOn, noKaraoke) {
        // Karaoke aktif: video biasa hanya dipakai kalau karaokenya tidak ada.
        if ((karaokeOn && !noKaraoke) || ids != null) return@LaunchedEffect
        // Link yang sudah ada dipakai langsung; pencarian baru jalan kalau link itu gagal.
        val mine = VideoPick.saved(context, track) ?: preferred?.ifEmpty { null }
        if (mine == null && preferred == null) return@LaunchedEffect // masih dicari
        if (mine == null) searched = true
        val list = if (mine != null) listOf(mine) else autoIds(named)
        if (karaokeId == null) ids = list // karaoke yang sudah dipilih tidak ditimpa
    }
    LaunchedEffect(ids, videoId) {
        if (ids != null && videoId == null) {
            // Link gagal: baru sekarang cari cadangan, cukup sekali per lagu.
            if (!searched && !karaokeOn) {
                val tried = ids.orEmpty()
                val more = autoIds(named).filter { it !in tried }
                searched = true
                if (more.isNotEmpty()) {
                    ids = tried + more
                    return@LaunchedEffect
                }
            }
            // Sudah di layar video: tetap di sini, lagunya berbunyi dari audio. Tidak balik ke pemutar.
            if (!revealed) onClose()
            else {
                js("p.stopVideo()")
                handed = false
                fresh = false
                player.holdStart = false
                player.fadeIn()
                player.play()
            }
        }
    }

    LaunchedEffect(notice) { if (notice != null) { delay(3000); notice = null } }

    /** Ganti ke video lain tanpa memutus lagu. [seconds] = panjang klipnya, 0 kalau belum diketahui. */
    fun switchTo(id: String, seconds: Int, rest: List<String>) {
        if (id == videoId) { ids = (listOf(id) + rest).distinct(); candidate = 0; return }
        // Lanjut dari waktu yang sama: suara lagu dulu, lalu dipindah ke video baru.
        player.updateProgress()
        var at = if (handed) (tick.time * 1000).toLong() else player.playbackState.value.currentPositionMs
        // Klip lebih pendek dari posisi sekarang: baru mulai dari awal.
        if (seconds > 0 && at > (seconds - 5) * 1000L) at = 0L
        handed = false
        fresh = false
        paused = false
        ended = false
        js("p.stopVideo()")
        player.holdStart = false
        player.seekTo(at)
        player.fadeIn()
        player.play()
        candidate = 0
        ids = (listOf(id) + rest).distinct()
    }

    /** Link AI langsung tampil. Tombol dan garis waktu disembunyikan supaya tidak tertumpuk. */
    fun showAi(saved: List<String>) {
        showControls = false
        clips = saved.map { VideoPick.Clip(it, "", "", 0, 0) }
    }

    if (askAi) AiVideoSeek(
        named, peek = askAiPeek, onPeek = { askAiPeek = it },
        onDismissPeek = { askAiPeek = false; askAi = false; searching = false },
        onDone = { first ->
            askAi = false
            searching = false
            // Gagal: daftar dan link lama tetap ada. Berhasil: yang baru menggantikan.
            if (first == null) notice = "AI Mode tidak memberi link"
            else {
                // Link yang sudah diingat diganti dengan yang baru.
                if (VideoPick.proven(context, track) != null) VideoPick.prove(context, track, first)
                showAi(VideoPick.ai(context, named))
            }
        }
    )
    if (againKaraoke) AiKaraokeSeek(named) { found ->
        againKaraoke = false
        if (found.isEmpty()) notice = "Karaoke tidak ketemu, daftar lama tetap dipakai"
        else {
            VideoPick.setKaraoke(context, named, found.map { it.id })
            karaokeFound[track.id] = found
            askNow = true
        }
    }

    fun choose(clip: VideoPick.Clip) {
        VideoPick.save(context, track, clip.id)
        clips = null
        showControls = false
        switchTo(clip.id, clip.seconds, ids.orEmpty().filter { it != clip.id })
    }

    var valid by remember(track.id, videoId) { mutableStateOf(false) }

    /** Karaoke dipilih: lagu asli dihentikan, videonya langsung main dari awal. */
    fun playKaraoke(clip: KaraokeClip) {
        askNow = false
        showControls = false
        karaokeId = clip.id
        paused = false
        ended = false
        revealed = true
        player.setVolume(0f)
        player.pause()
        handed = true
        if (clip.id == videoId) js("p.seekTo(0,true);p.playVideo()")
        else {
            fresh = true
            candidate = 0
            ids = (listOf(clip.id) + ids.orEmpty().filter { it != clip.id })
        }
    }
    // Sisa waktu dan kemajuan lagu, dari video atau dari audio kalau videonya tidak ada.
    val onVideo = handed && tick.id == videoId && tick.length > 0f
    val total = if (onVideo) tick.length else if (!handed) audio.durationMs / 1000f else 0f
    val at = if (onVideo) tick.time else audio.currentPositionMs / 1000f
    val late = total > 0f && at >= total * 0.6f
    val lastPart = total > 0f && total - at <= 30f
    // Lagu ini dulu; lagu berikutnya disiapkan setelah 60%.
    val wanted = when {
        !karaokeOn -> null
        track.id !in karaokeFound -> named
        late && nextNamed != null && nextNamed.id !in karaokeFound -> nextNamed
        else -> null
    }
    wanted?.let { song -> key(song.id) {
        val saved = remember { VideoPick.karaoke(context, song) }
        // Sudah pernah dicari: langsung dipakai, AI tidak ditanya lagi.
        if (saved.isNotEmpty()) LaunchedEffect(Unit) { karaokeFound[song.id] = saved.map { KaraokeClip(it) } }
        else AiKaraokeSeek(song) {
            if (it.isNotEmpty()) VideoPick.setKaraoke(context, song, it.map { c -> c.id })
            karaokeFound[song.id] = it
            if (it.isEmpty()) onNoKaraoke(song.id)
        }
    } }
    LaunchedEffect(track.id, karaokeOn, karaokeFound[track.id]) {
        val found = karaokeFound[track.id] ?: return@LaunchedEffect
        if (!karaokeOn) return@LaunchedEffect
        if (redo) {
            // Cari ulang: selalu tampil pilihan, video sekarang tetap jalan sampai dipilih.
            redo = false
            if (found.isEmpty()) android.widget.Toast.makeText(context, "Karaoke tidak ketemu", android.widget.Toast.LENGTH_SHORT).show() else askNow = true
            return@LaunchedEffect
        }
        if (karaokeId != null) return@LaunchedEffect
        if (found.isEmpty()) return@LaunchedEffect // ditawarkan lewat pop-up
        if (carried) {
            // Telat siap: audio sudah berbunyi, karaoke menyusul di posisi yang sama, tidak mengulang dari awal.
            karaokeId = found.first().id
            switchTo(found.first().id, 0, ids.orEmpty())
        }
        else askNow = true
    }
    val nextClips = nextTrack?.let { karaokeFound[it.id] }.orEmpty()
    // Pilihan lagu berikutnya tampil 15 detik terakhir; penyiapan videonya tetap mulai di 30 detik.
    val offerNext = karaokeOn && lastPart && total - at <= 15f && !dismissedNext && nextClips.isNotEmpty() && karaokeChosen[nextTrack?.id.orEmpty()] == null
    // Karaoke tidak ada: tawarkan sekali per lagu. Lagu berikutnya ditanya di 30 detik terakhir.
    val skipAsked = remember { mutableStateListOf<String>() }
    fun missing(song: SpotifyTrack) = karaokeOn && karaokeFound[song.id]?.isEmpty() == true && song.id !in skipAsked
    val missingSong = when {
        karaokeId == null && missing(track) -> track
        lastPart -> nextTrack?.takeIf { missing(it) }
        else -> null
    }
    LaunchedEffect(missingSong?.id) {
        val id = missingSong?.id ?: return@LaunchedEffect
        delay(10_000) // dibiarkan: video klip
        skipAsked.add(id)
    }
    fun toggleKaraoke() {
        skipAsked.clear()
        val on = !karaokeOn
        karaokeFound.clear()
        karaokeChosen.clear()
        askNow = false
        redo = false
        againKaraoke = false
        notice = null
        if (on) { searching = false; askAi = false; clips = null }
        else {
            carried = false // dinyalakan lagi: mulai seperti pertama, pilih dari pop-up
            dismissedNext = false
            if (karaokeId != null) {
                // Video karaoke dilepas: lanjut dari audio, lalu video biasa dicari dan disamakan lagi.
                player.updateProgress()
                val state = player.playbackState.value
                var from = if (handed) (tick.time * 1000).toLong() else state.currentPositionMs
                if (state.durationMs > 5_000L) from = from.coerceAtMost(state.durationMs - 5_000L)
                js("p.stopVideo()")
                karaokeId = null
                ids = null
                candidate = 0
                handed = false
                fresh = false
                paused = false
                ended = false
                player.holdStart = false
                player.seekTo(from)
                player.fadeIn()
                player.play()
            }
        }
        onKaraoke(on)
    }

    /** Tombol "Kembalikan awal": pilihan dihapus, video otomatis dipakai lagi. */
    fun reset() {
        VideoPick.clear(context, track)
        com.shashwat.stopify.data.SongDb.markVideo(context.applicationContext, named, null)
        valid = true // yang sudah dihapus tidak langsung dicatat lagi
        clips = null
        showControls = false
        scope.launch {
            val auto = autoIds(named)
            if (auto.isEmpty()) notice = "Video awal tidak ditemukan, cek internet"
            else switchTo(auto.first(), 0, auto.drop(1))
        }
    }

    // Audio tetap jalan sambil video dimuat diam-diam, lalu suara dipindah.
    LaunchedEffect(videoId) {
        val id = videoId ?: return@LaunchedEffect
        while (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == false) delay(300)
        if (fresh) {
            fresh = false
            player.setVolume(0f)
            player.pause()
            handed = true
            web.evaluateJavascript("load('$id',0,true)", null)
            if (id != karaokeId) VideoPick.setLast(context, track, id)
            return@LaunchedEffect
        }
        delay(300) // tunggu posisi lagu yang baru terbaca
        player.updateProgress()
        val lead = prefs.getFloat("lead", 0.8f)
        val started = SystemClock.elapsedRealtime()
        web.evaluateJavascript("load('$id',${player.playbackState.value.currentPositionMs / 1000f + lead})", null)
        while (!(tick.id == id && tick.state == 1)) delay(100)
        // Suara baru dipindah kalau video TIDAK tertinggal dari audio. Kalau tertinggal, potongan lagu
        // yang barusan terdengar akan terulang. Diukur ulang setiap habis digeser.
        var drift = 0f // audio dikurangi video, pengukuran pertama (untuk memperbaiki lead)
        var ahead = 0.4f
        for (attempt in 0..3) {
            val answer = kotlinx.coroutines.CompletableDeferred<Float?>()
            web.evaluateJavascript("p.getCurrentTime()") { answer.complete(it.toFloatOrNull()) }
            val video = answer.await() ?: break
            player.updateProgress()
            val gap = player.playbackState.value.currentPositionMs / 1000f - video
            if (attempt == 0) drift = gap
            if (gap <= 0.08f && gap >= -0.35f) break
            if (attempt == 3) break
            if (gap > 0f && attempt > 0) ahead += gap // geseran sebelumnya kurang jauh
            js("p.seekTo(${video + gap + ahead},true)")
            delay(400)
            var waited = 0
            while (tick.state != 1 && waited++ < 50) delay(100)
        }
        revealed = true
        player.setFocusHandling(false)
        js("p.setVolume(0);p.unMute()")
        for (step in 1..15) {
            js("p.setVolume(${step * 100 / 15})")
            player.setVolume(1f - step / 15f)
            delay(80)
        }
        player.pause()
        player.setFocusHandling(true)
        player.setVolume(1f)
        handed = true
        if (id != karaokeId) VideoPick.setLast(context, track, id) // video yang benar-benar diputar
        prefs.edit().putFloat("lead", (lead + drift * 0.6f).coerceIn(0f, 6f)).apply()
        val ms = SystemClock.elapsedRealtime() - started
        val count = prefs.getInt("count", 0) + 1
        val average = (prefs.getLong("average", ms) * (count - 1) + ms) / count
        prefs.edit().putInt("count", count).putLong("average", average).apply()
    }

    // Ditonton lebih dari 50%: link dicatat valid. Yang dihitung waktu benar-benar diputar, loncatan tidak.
    var watched by remember(track.id, videoId) { mutableFloatStateOf(0f) }
    var lastAt by remember(track.id, videoId) { mutableFloatStateOf(-1f) }
    LaunchedEffect(tick) {
        val id = videoId ?: return@LaunchedEffect
        if (!handed || tick.id != id || tick.state != 1) { lastAt = -1f; return@LaunchedEffect }
        val step = tick.time - lastAt
        if (lastAt >= 0f && step > 0f && step < 2f) watched += step
        lastAt = tick.time
        if (id != karaokeId && !valid && tick.length > 0f && watched > tick.length * 0.5f) {
            valid = true
            VideoPick.prove(context, track, id)
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                com.shashwat.stopify.data.SongDb.markVideo(context.applicationContext, named, id)
                if (named.name != track.name) com.shashwat.stopify.data.SongDb.markVideo(context.applicationContext, track, id)
            }
        }
    }

    // Lewat 60% dan link berikutnya ada: awal videonya disimpan di pemutar cadangan.
    val nearEnd = tick.id == videoId && tick.length > 0f && tick.time >= tick.length * 0.6f
    // Karaoke: yang dipilih (atau pilihan pertama di 30 detik terakhir) yang disiapkan.
    val upcoming = if (!karaokeOn || karaokeFound[nextTrack?.id.orEmpty()]?.isEmpty() == true) nextLink else nextTrack?.let { next ->
        karaokeChosen[next.id]?.id ?: if (lastPart) karaokeFound[next.id]?.firstOrNull()?.id else null
    }
    LaunchedEffect(nearEnd, upcoming) {
        if (nearEnd && handed && !upcoming.isNullOrEmpty() && upcoming != videoId) {
            if (preparedId != upcoming) preparedId = ""
            js("prepare('$upcoming')")
        }
    }

    // Sleep timer habis: video yang sedang bersuara ikut dijeda.
    val sleepFired = com.shashwat.stopify.player.SleepTimer.fired
    val sleepSeen = remember { sleepFired }
    LaunchedEffect(sleepFired) {
        if (sleepFired != sleepSeen && handed) { paused = true; js("p.pauseVideo()") }
    }

    // Cegah suara dobel kalau audio dinyalakan dari notifikasi.
    LaunchedEffect(audio.isPlaying, handed) { if (handed && audio.isPlaying) player.pause() }

    LaunchedEffect(tick) {
        if (!handed || tick.id != videoId || tick.length <= 0f) return@LaunchedEffect
        val left = tick.length - tick.time
        if (!karaokeOn && tick.length > 0f && tick.time >= tick.length * 0.6f) onNearEnd()
    }
    // Pindah sedikit sebelum habis supaya layar rekomendasi YouTube tidak muncul.
    // Menjelang habis: suara video memudar lalu berhenti sebelum ujungnya.
    val fading = handed && clips == null && tick.id == videoId && tick.length > 0f && tick.length - tick.time < 2.3f
    LaunchedEffect(fading) { if (fading) js("fade()") else if (!ended) js("unfade()") }
    LaunchedEffect(tick.state, tick.time, clips) {
        if (handed && !ended && clips == null && tick.id == videoId && (tick.state == 0 || (tick.length > 0 && tick.length - tick.time < 1.15f))) {
            ended = true
            js("cut()") // dibuang, bukan sekadar dijeda: sisa 1 detiknya tidak boleh terulang
            // Audio lama dibisukan dan dihentikan supaya tidak sempat terdengar lagi.
            player.setVolume(0f)
            player.pause()
            if (com.shashwat.stopify.player.SleepTimer.consumeEndOfSong()) paused = true else onNext()
        }
    }
    // Lagunya ternyata tidak pindah (mis. ulang satu lagu): suara audio dikembalikan.
    LaunchedEffect(track.id, ended) {
        if (ended) {
            // Video berikutnya sudah ada: audio jangan menyela. Belum ada: audio segera dilepas, tidak hening.
            delay(if (upcoming.isNullOrEmpty() || nextTrack?.id == track.id) 1_500L else 15_000L)
            player.holdStart = false
            player.fadeIn()
        }
    }

    fun setBoost(value: Int) {
        boost = value.coerceIn(0, VIDEO_BOOST_MAX)
        boostPrefs.edit().putInt(VIDEO_BOOST_KEY, boost).apply()
    }
    // Dikirim ulang tiap ganti video, supaya kedua pemutar memakai nilai yang sama.
    LaunchedEffect(boost, tick.id) { js("gain(${videoGain(boost)})") }
    val karaokeShown = karaokeOn && karaokeId != null
    LaunchedEffect(karaokeShown, clipFill, karaokeFill, tick.id) { js("zoom(${if (karaokeShown) karaokeFill else clipFill})") }
    LaunchedEffect(karaokeOn) { if (!karaokeOn) karaokeFill = false }

    var scrub by remember(track.id) { mutableStateOf<Float?>(null) }
    LaunchedEffect(showControls, scrub == null, boost, isFavorite) {
        if (showControls && scrub == null) { delay(3500); showControls = false }
    }

    Box(Modifier.zIndex(10f).fillMaxSize().background(Color.Black)) {
        AndroidView({ web }, Modifier.fillMaxSize())
        var started by remember(track.id, videoId) { mutableStateOf(false) }
        LaunchedEffect(tick, videoId) { if (videoId != null && tick.id == videoId && tick.state == 1) started = true }
        // Cover berputar selama video lagu ini belum benar-benar jalan (saat dibuka maupun Next).
        if (!revealed || (!started && !seamless)) SpinningCover(track.coverUrl)
        // Lapisan sentuh: WebView tidak pernah menerima ketukan.
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            // Geser atas/bawah di 20% sisi kiri = kecerahan.
            var active = false
            detectVerticalDragGestures(
                onDragStart = { at -> active = at.x < size.width * 0.2f; dimming = active },
                onDragEnd = {
                    if (dimming) boostPrefs.edit().putFloat("video_brightness", brightness).apply()
                    dimming = false
                },
                onDragCancel = {
                    if (dimming) boostPrefs.edit().putFloat("video_brightness", brightness).apply()
                    dimming = false
                }
            ) { change, dy ->
                if (active) {
                    change.consume()
                    brightness = (brightness - dy / (size.height * 0.8f)).coerceIn(0.01f, 1f)
                    applyBrightness(brightness)
                }
            }
        }.pointerInput(track.id) {
            detectTapGestures(
                onTap = { showControls = !showControls },
                onDoubleTap = { at ->
                    val jump = if (at.x > size.width / 2) 10 else -10
                    if (handed) js("p.seekTo(p.getCurrentTime()+($jump),true)")
                    else player.seekTo((player.playbackState.value.currentPositionMs + jump * 1000).coerceAtLeast(0L))
                }
            )
        }.pointerInput(karaokeShown) {
            // Dua jari: renggangkan = penuh, cubit = utuh. Terpasang terakhir supaya didahulukan.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var scale = 1f
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } > 1) {
                        scale *= event.calculateZoom()
                        if (scale > 1.08f || scale < 0.92f) {
                            if (karaokeShown) karaokeFill = scale > 1f else clipFill = scale > 1f
                        }
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        })
        AnimatedVisibility(dimming, Modifier.align(Alignment.CenterStart).padding(start = 32.dp), fadeIn(), fadeOut()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("☀", color = Color.White)
                Box(
                    Modifier.width(6.dp).height(140.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)),
                    contentAlignment = Alignment.BottomCenter
                ) { Box(Modifier.fillMaxWidth().fillMaxHeight(brightness).background(Color.White)) }
                Text("${(brightness * 100).toInt()}%", color = Color.White)
            }
        }
        AnimatedVisibility(showControls, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Control(PlayerIcons.Rewind, "Previous", ::previous)
                val playAlpha = if (!handed && audio.waiting) blinkAlpha(true) else 1f
                Control(if (paused || (!handed && !audio.isPlaying)) PlayerIcons.Play else PlayerIcons.Pause, "Play or pause", Modifier.graphicsLayer { alpha = playAlpha }) {
                    if (handed) { paused = !paused; js(if (paused) "p.pauseVideo()" else "p.playVideo()") }
                    else player.togglePlayPause()
                }
                Control(PlayerIcons.Forward, "Next") { leave(onNext) }
            }
        }
        AnimatedVisibility(showControls, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
            val length = if (handed) tick.length else audio.durationMs / 1000f
            val at = scrub ?: if (handed) tick.time else audio.currentPositionMs / 1000f
            fun clock(t: Float) = "%d:%02d".format(t.toInt() / 60, t.toInt() % 60)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(clock(at), color = Color.White)
                Slider(
                    value = at.coerceIn(0f, length.coerceAtLeast(1f)),
                    onValueChange = { scrub = it },
                    onValueChangeFinished = {
                        scrub?.let { if (handed) js("p.seekTo($it,true)") else player.seekTo((it * 1000).toLong()) }
                        scrub = null
                    },
                    valueRange = 0f..length.coerceAtLeast(1f),
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.3f))
                )
                Text(clock(length), color = Color.White)
            }
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.animation.AnimatedVisibility(showControls && clips == null, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if (isFavorite) "Remove from favourites" else "Add to favourites",
                        Modifier.size(28.dp),
                        tint = if (isFavorite) Color(0xFFFF3B4E) else Color.White
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(showControls || searching || redo || againKaraoke, enter = fadeIn(), exit = fadeOut()) {
                FindMoreButton(searching || redo || againKaraoke, {
                    val saved = if (karaokeOn) VideoPick.karaoke(context, named) else VideoPick.ai(context, named)
                    if (!karaokeOn && saved.isEmpty()) {
                        searching = true
                        askAi = true
                    }
                    else if (saved.isNotEmpty()) showAi(saved)
                    else if (!redo && track.id in karaokeFound) {
                        askNow = false
                        notice = null
                        redo = true
                        karaokeFound.remove(track.id)
                    }
                })
            }
            androidx.compose.animation.AnimatedVisibility(showControls && clips == null, enter = fadeIn(), exit = fadeOut()) {
                KaraokeToggle(karaokeOn, karaokeOn && !redo && track.id !in karaokeFound) { toggleKaraoke() }
            }
        }
        // Judul, artis, dan status; muncul bersama tombol saat layar diketuk.
        AnimatedVisibility(showControls && clips == null, Modifier.align(Alignment.TopStart), fadeIn(), fadeOut()) {
            Column(
                Modifier.fillMaxWidth(0.38f)
                    .clickable { playlists = true; showControls = false }
                    .padding(horizontal = 48.dp, vertical = 24.dp)
            ) {
                Text(
                    info.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info.artist, Modifier.weight(1f, fill = false), color = Color.White.copy(alpha = 0.75f),
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (info.from.isEmpty()) "" else " • ${info.from}",
                        color = sourceColor(info.from),
                        fontSize = 15.sp, maxLines = 1
                    )
                }
            }
        }
        // Boost suara video, tengah atas.
        AnimatedVisibility(showControls && clips == null, Modifier.align(Alignment.TopCenter).padding(top = 20.dp), fadeIn(), fadeOut()) {
            // Tinggi sama dengan tombol bulat di kanan, supaya sejajar.
            Row(
                Modifier.height(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.TextButton(onClick = { setBoost(boost - 1) }, enabled = boost > 0) {
                    Text("−", color = Color.White.copy(alpha = if (boost > 0) 1f else 0.35f), fontSize = 22.sp)
                }
                Text("Boost " + (if (boost == 0) "0" else "+" + (boost * 0.5f).toString().removeSuffix(".0")) + " dB", color = Color.White, fontSize = 15.sp)
                androidx.compose.material3.TextButton(onClick = { setBoost(boost + 1) }, enabled = boost < VIDEO_BOOST_MAX) {
                    Text("+", color = Color.White.copy(alpha = if (boost < VIDEO_BOOST_MAX) 1f else 0.35f), fontSize = 22.sp)
                }
            }
        }
        notice?.let { Text(it, Modifier.align(Alignment.TopCenter).padding(top = 120.dp), color = Color.White) }
        // Ketuk di luar panel menutupnya.
        if (playlists) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { playlists = false } })
        AnimatedVisibility(
            playlists, Modifier.align(Alignment.TopStart),
            slideInVertically(tween(360, easing = FastOutSlowInEasing)) { -it } + fadeIn(tween(240)),
            slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(280))
        ) {
            val palette = rememberArtworkColors(track.coverUrl)
            val look = remember(palette) { playerLookOf(palette) }
            val queue = com.shashwat.stopify.PlaybackQueueStore.queue
            val running = if (handed) !paused else audio.isPlaying
            fun changed() = player.clearPreloadedNext()
            QueueSheet(
                current = track,
                queue = queue,
                look = look,
                isPlaying = running,
                isShuffle = false,
                isRepeat = com.shashwat.stopify.QueueMix.repeat(),
                onClose = { playlists = false },
                onTogglePlayPause = {
                    if (handed) { paused = !paused; js(if (paused) "p.pauseVideo()" else "p.playVideo()") }
                    else player.togglePlayPause()
                },
                onPlay = { index ->
                    // Video lama dihentikan dulu; audio lagu baru masuk, videonya menyusul.
                    if (handed) { js("p.pauseVideo()"); handed = false; player.setVolume(0f) }
                    com.shashwat.stopify.QueueMix.play(index)
                },
                onMove = { from, to ->
                    if (from in queue.indices && to in queue.indices) { queue.add(to, queue.removeAt(from)); changed() }
                },
                onRemove = { index -> if (index in queue.indices) { queue.removeAt(index); changed() } },
                onClear = { queue.clear(); com.shashwat.stopify.PlaybackQueueStore.later.clear(); changed() },
                onToggleShuffle = {},
                onToggleRepeat = { com.shashwat.stopify.QueueMix.toggleRepeat() },
                modifier = Modifier.padding(start = 32.dp).fillMaxWidth(0.36f).fillMaxHeight(0.9f),
                mini = true
            )
        }
        clips?.let { found ->
            // Tombol kembali hanya ada kalau lagu ini memang punya pilihan sendiri.
            val picked = VideoPick.saved(context, track) != null
            val pick: (VideoPick.Clip) -> Unit = { clip ->
                if (karaokeOn) {
                    clips = null
                    // Pilihan terakhir ditaruh paling depan: dipakai otomatis lain kali.
                    val order = (listOf(clip.id) + VideoPick.karaoke(context, named)).distinct()
                    VideoPick.setKaraoke(context, named, order)
                    karaokeFound[track.id] = order.map { KaraokeClip(it) }
                    playKaraoke(KaraokeClip(clip.id))
                } else choose(clip)
            }
            // Tanya AI lagi; video yang sedang jalan tetap diputar.
            val again: () -> Unit = {
                clips = null
                notice = null
                if (karaokeOn) againKaraoke = true
                else {
                    searching = true
                    askAi = true
                }
            }
            ClipStrip(found, videoId, pick, { clips = null }, if (picked && !karaokeOn) ::reset else null, again)
        }
        missingSong?.let { song ->
            val now = song.id == track.id
            KaraokeMissing(
                "Karaoke tidak ketemu: " + (if (now) info.title else "lagu berikutnya, " + (nextNamed?.name ?: song.name)),
                onSkip = {
                    skipAsked.add(song.id)
                    if (now) leave(onNext)
                    else {
                        // Dikeluarkan dari antrean, jadi lagu sesudahnya yang disiapkan.
                        val queue = com.shashwat.stopify.PlaybackQueueStore.queue
                        if (queue.firstOrNull()?.id == song.id) { queue.removeAt(0); player.clearPreloadedNext() }
                    }
                },
                onClip = { skipAsked.add(song.id) }
            )
        }
        KaraokePopup(
            if (clips != null) null else if (askNow) karaokeFound[track.id] else if (offerNext) nextClips else null,
            if (!askNow && offerNext) "Lagu berikutnya: ${nextNamed?.name.orEmpty()}" else null,
            { clip ->
                if (askNow) playKaraoke(clip) else nextTrack?.let { karaokeChosen[it.id] = clip }
            }
        ) { if (askNow) askNow = false else dismissedNext = true }
    }
}

/** Layar transisi: cover bulat berputar di latar hitam. */
@Composable
private fun SpinningCover(url: String?) {
    val angle by rememberInfiniteTransition(label = "cover").animateFloat(
        0f, 360f, infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "angle"
    )
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        coil.compose.AsyncImage(
            model = url, contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxHeight(0.72f).aspectRatio(1f, matchHeightConstraintsFirst = true).graphicsLayer { rotationZ = angle }.clip(CircleShape)
        )
    }
}

/** Tahan landscape sampai HP benar-benar diputar ke landscape lalu ke tegak, baru ikut sensor lagi. */
internal fun holdLandscape(activity: ComponentActivity) {
    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    var wasSideways = false
    object : OrientationEventListener(activity.applicationContext) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN) return
            if (degrees in 60..120 || degrees in 240..300) wasSideways = true
            else if (wasSideways && (degrees <= 25 || degrees >= 335)) {
                disable()
                // Video dibuka lagi: orientasinya diurus oleh layar video.
                if (!activity.isDestroyed) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }.also { landscapeHold?.disable(); landscapeHold = it }.enable()
}

private var landscapeHold: OrientationEventListener? = null

/** Calon video otomatis: yang official di depan, sisanya cadangan. */
internal suspend fun autoIds(track: SpotifyTrack): List<String> {
    val official = try {
        kotlinx.coroutines.withTimeoutOrNull(8_000L) { VideoPick.official(track) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    return (listOfNotNull(official) + YtDownload.videoIds(track)).distinct()
}

@Composable
private fun Control(icon: ImageVector, description: String, onClick: () -> Unit) {
    Control(icon, description, Modifier, onClick)
}

@Composable
private fun Control(icon: ImageVector, description: String, modifier: Modifier, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(76.dp)) { Icon(icon, description, Modifier.size(56.dp), tint = Color.White) }
}
