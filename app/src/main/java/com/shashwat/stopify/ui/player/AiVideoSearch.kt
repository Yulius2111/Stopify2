package com.shashwat.stopify.ui.player

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.data.YtMatcher
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Semua kemungkinan letak link: alamat tautan, teks jawaban, lalu isi HTML (termasuk kartu dan thumbnail).
// Judul tautan ikut dibawa, untuk dicari di YouTube kalau alamatnya sama sekali tidak ada.
private const val READ_PAGE = """(function(){
var anchors=Array.prototype.slice.call(document.querySelectorAll('a,[role=link]'));
var text=document.body?document.body.innerText:'';
function plain(s){s=s.replace(/\\u003d/gi,'=').replace(/\\u0026/gi,'&').replace(/\\\//g,'/').replace(/&amp;/g,'&');
for(var i=0;i<2;i++)s=s.replace(/%25/g,'%').replace(/%3A/gi,':').replace(/%2F/gi,'/').replace(/%3F/gi,'?').replace(/%3D/gi,'=').replace(/%26/g,'&');
return s}
var ids=[],re=/(?:youtube(?:-nocookie)?\.com\/(?:watch\?(?:[^\s"'<>]*?&)?v=|shorts\/|embed\/|live\/)|youtu\.be\/|ytimg\.com\/vi(?:_webp)?\/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])/g;
[anchors.map(function(a){return a.href||''}).join('\n'),text,document.body?document.body.innerHTML:''].forEach(function(part){
var s=plain(part),m;re.lastIndex=0;while(m=re.exec(s))if(ids.indexOf(m[1])<0)ids.push(m[1])});
var titles=anchors.map(function(a){return (a.innerText||a.getAttribute('aria-label')||'').replace(/\s+/g,' ').trim()})
.filter(function(t){return t.length>7&&t.length<150});
var check=location.pathname.indexOf('/sorry')==0||location.hostname.indexOf('consent.')==0||
/just a moment/i.test(document.title)||!!document.querySelector('#captcha-form,iframe[src*="challenges.cloudflare.com"]');
return JSON.stringify({check:check,text:text,ids:ids,titles:titles})})()"""

private fun JSONObject?.strings(key: String): List<String> =
    this?.optJSONArray(key)?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty()

private suspend fun WebView.read(): JSONObject? = suspendCancellableCoroutine { next ->
    evaluateJavascript(READ_PAGE) { raw ->
        next.resume(runCatching { JSONObject(JSONArray("[$raw]").getString(0)) }.getOrNull())
    }
}

/** Cover lagu dikecilkan jadi JPEG base64 untuk dilampirkan; null kalau tidak terbaca. */
private suspend fun coverBase64(context: Context, url: String?): String? = withContext(Dispatchers.IO) {
    if (url.isNullOrBlank()) return@withContext null
    runCatching {
        val bytes = when {
            url.startsWith("http") -> {
                val conn = java.net.URL(url).openConnection()
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.getInputStream().use { it.readBytes() }
            }
            url.startsWith("/") -> java.io.File(url).readBytes()
            else -> context.contentResolver.openInputStream(Uri.parse(url))!!.use { it.readBytes() }
        }
        val image = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!
        val scale = minOf(1f, 640f / maxOf(image.width, image.height))
        val small = android.graphics.Bitmap.createScaledBitmap(
            image, (image.width * scale).toInt(), (image.height * scale).toInt(), true
        )
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }.getOrNull()
}

private suspend fun WebView.js(code: String): String = suspendCancellableCoroutine { next ->
    evaluateJavascript(code) { next.resume(it.orEmpty().trim('"')) }
}

private const val BOX = "var box=Array.prototype.filter.call(document.querySelectorAll('textarea')," +
    "function(t){return t.getClientRects().length>0}).pop();"

/** Melampirkan cover: lewat input file halaman, atau kalau belum ada, lewat "tempel" di kotak tanya. */
private fun attachScript(base64: String) = """(function(){$BOX if(!box)return 'wait';
var raw=atob('$base64'),data=new Uint8Array(raw.length);for(var i=0;i<raw.length;i++)data[i]=raw.charCodeAt(i);
var files=new DataTransfer();files.items.add(new File([data],'cover.jpg',{type:'image/jpeg'}));
var input=Array.prototype.filter.call(document.querySelectorAll('input[type=file]'),
function(f){return !f.accept||f.accept.indexOf('image')>=0})[0];
if(input){input.files=files.files;input.dispatchEvent(new Event('change',{bubbles:true}))}
else{box.focus();box.dispatchEvent(new ClipboardEvent('paste',{clipboardData:files,bubbles:true,cancelable:true}))}
return 'ok'})()"""

private const val COUNT_IMAGES =
    "document.querySelectorAll('img[src^=\"blob:\"],img[src^=\"data:\"]').length"

private fun typeScript(prompt: String) = """(function(){$BOX if(!box)return 'wait';
box.focus();
Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(box,${JSONObject.quote(prompt)});
box.dispatchEvent(new Event('input',{bubbles:true}));return 'ok'})()"""

private const val SEND = """(function(){$BOX if(!box||!box.value)return 'sent';
var send=Array.prototype.filter.call(document.querySelectorAll('button,[role=button]'),function(b){
var label=(b.getAttribute('aria-label')||'').trim();
return /^(send|kirim|submit)/i.test(label)&&!/feedback|masukan/i.test(label)&&b.getClientRects().length>0&&!b.disabled}).pop();
if(send)send.click();
else box.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}));
return 'tried'})()"""

/** Menunggu kotak tanya, mengisinya, lalu menekan kirim. */
private suspend fun typeAndSend(web: WebView, prompt: String): Boolean {
    var tries = 0
    while (web.js(typeScript(prompt)) != "ok") {
        if (++tries > 10) return false
        delay(1000)
    }
    repeat(4) {
        delay(1200)
        if (web.js(SEND) == "sent") return true
    }
    return false
}

/** Lebih dari separuh kata judul lagu ada di [title]. */
private fun titleHas(title: String, song: String): Boolean {
    val words = YtMatcher.normalize(song.substringBefore(" (").substringBefore(" - "))
        .split(" ").filter { it.isNotBlank() }
    val all = " " + YtMatcher.normalize(title) + " "
    return words.isNotEmpty() && words.count { all.contains(" $it ") } * 2 > words.size
}

private const val AI_URL = "https://www.google.com/search?udm=50"

/** Halaman cadangan dianggap basi setelah ini, lalu diganti yang baru. */
private const val SPARE_MAX_AGE = 5 * 60_000L

/** Setiap pencarian memakai "tab" AI Mode baru, yang ditutup begitu selesai. */
@SuppressLint("SetJavaScriptEnabled")
private object AiWeb {
    fun hide(context: Context, view: WebView) {
        if (view.tag == "closed") return
        (view.parent as? ViewGroup)?.removeView(view)
        view.alpha = 0.01f
        // Paling bawah: tertutup tampilan aplikasi, tapi halamannya tetap berjalan.
        (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
            ?.addView(view, 0, ViewGroup.LayoutParams(-1, -1))
    }

    fun open(context: Context): WebView = WebView(context).apply {
        com.shashwat.stopify.data.WifiGate.guard(this)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = WebViewClient()
        webChromeClient = WebChromeClient()
    }

    // Mode video / karaoke: satu halaman AI Mode kosong sudah dimuat sebelum dibutuhkan.
    private var standbyContext: Context? = null
    private var spare: WebView? = null
    private var spareAt = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val refill = Runnable { prepare() }

    fun start(context: Context) {
        standbyContext = context
        main.post(refill)
    }

    fun stop() {
        standbyContext = null
        main.removeCallbacks(refill)
        spare?.let { close(it) }
        spare = null
    }

    private fun prepare() {
        val context = standbyContext ?: return
        if (spare != null || !com.shashwat.stopify.data.WifiGate.allowed) return
        val view = open(context)
        spare = view
        spareAt = android.os.SystemClock.elapsedRealtime()
        hide(context, view)
        view.loadUrl(AI_URL)
    }

    /** Halaman untuk satu pencarian: cadangan yang sudah siap, atau yang baru. Cadangan lalu diisi lagi. */
    fun take(context: Context): WebView {
        val ready = spare?.takeIf { android.os.SystemClock.elapsedRealtime() - spareAt < SPARE_MAX_AGE }
        if (ready == null) spare?.let { close(it) }
        spare = null
        if (standbyContext != null) {
            main.removeCallbacks(refill)
            main.postDelayed(refill, 2000L) // tidak berebut dengan pencarian yang sedang jalan
        }
        return ready ?: open(context).apply { loadUrl(AI_URL) }
    }

    fun close(view: WebView) {
        view.tag = "closed"
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}

/** Dipanggil saat mode video (termasuk karaoke) dibuka dan ditutup. */
internal fun startAiStandby(context: Context) = AiWeb.start(context)
internal fun stopAiStandby() = AiWeb.stop()

/** Menunggu kotak tanya muncul. Kalau tidak muncul juga (mis. gagal dimuat), halamannya dimuat ulang. */
private suspend fun WebView.awaitBox() {
    repeat(25) {
        if (js("(function(){$BOX return box?'ok':'wait'})()") == "ok") return
        if (read()?.optBoolean("check") == true) return // captcha: ditangani pencariannya
        delay(200)
    }
    loadUrl(AI_URL)
    delay(2500)
}

/** Menampilkan WebView AI Mode yang biasanya tersembunyi. */
@Composable
private fun AiPeek(context: Context, web: WebView, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = {
                (web.parent as? ViewGroup)?.removeView(web)
                web.alpha = 1f
                web
            })
            DisposableEffect(web) { onDispose { AiWeb.hide(context, web) } }
        }
    }
}

/** Judul dan kanal video; null kalau jaringannya gagal, pasangan kosong kalau videonya tidak ada. */
private suspend fun videoInfo(videoId: String): Pair<String, String>? = withContext(Dispatchers.IO) {
    try {
        val url = "https://www.youtube.com/oembed?format=json&url=" +
            Uri.encode("https://www.youtube.com/watch?v=$videoId")
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", SpotifyWebClient.USER_AGENT)
        if (conn.responseCode !in 200..299) return@withContext "" to ""
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        json.optString("title") to json.optString("author_name")
    } catch (e: java.io.IOException) {
        null
    } catch (e: org.json.JSONException) {
        "" to ""
    }
}

/**
 * Lagu pemilik video ini. Jawaban AI tidak diminta berformat, jadi urutannya tidak dipercaya:
 * dicocokkan dari judul videonya. Yang artisnya juga cocok didahulukan.
 */
private fun ownerOf(title: String, channel: String, songs: List<SpotifyTrack>): SpotifyTrack? {
    val same = songs.filter { titleHas(title, it.name) }
    val who = " " + YtMatcher.normalize("$title $channel").replace(" ", "") + " "
    val byArtist = same.filter {
        val artist = YtMatcher.normalize(it.artist.substringBefore(",")).replace(" ", "")
        artist.isNotEmpty() && who.contains(artist)
    }
    // Judul satu kata terlalu umum: tanpa artis yang cocok tidak dipakai.
    return byArtist.maxByOrNull { it.name.length }
        ?: same.singleOrNull()?.takeIf { YtMatcher.normalize(it.name).contains(' ') }
}

/** Lampirkan cover lagunya, tulis pertanyaannya, kirim. */
private suspend fun askOne(context: Context, web: WebView, song: SpotifyTrack): Boolean {
    var tries = 0
    while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok") {
        if (++tries > 10) return false
        delay(1000)
    }
    val cover = coverBase64(context, song.coverUrl)
    var attached = false
    if (cover != null) {
        val before = web.js(COUNT_IMAGES).toIntOrNull() ?: 0
        web.js(attachScript(cover))
        for (i in 1..8) {
            delay(1000)
            if ((web.js(COUNT_IMAGES).toIntOrNull() ?: 0) > before) { attached = true; break }
        }
        if (attached) delay(2000) // tunggu unggahannya selesai
    }
    val note = if (attached) "Gambar terlampir adalah cover lagunya, cocokkan dengan itu. " else ""
    return typeAndSend(web, "Cari video klip resmi di YouTube untuk lagu ini. ${note}Balas link saja:\n${song.name} - ${song.artist}")
}

/**
 * Mencari link video SATU lagu lewat AI Mode. [onDone] dipanggil sekali: id videonya,
 * atau null kalau tidak ketemu (pemanggil memakai pencarian YouTube biasa).
 */
@Composable
internal fun AiVideoSeek(
    song: SpotifyTrack,
    peek: Boolean,
    onPeek: (Boolean) -> Unit,
    onDismissPeek: () -> Unit = {},
    onDone: (String?) -> Unit
) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val showPeek by rememberUpdatedState(onPeek)
    val peeking by rememberUpdatedState(peek)
    val web = remember(context, song.id) { AiWeb.take(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web, song.id) {
        var result: String? = null
        web.awaitBox()
        val checked = mutableSetOf<String>()
        val triedTitles = mutableSetOf<String>()
        var waited = 0L
        var last = android.os.SystemClock.elapsedRealtime()
        var checking = false
        var sent = false
        var sentText = ""
        var lastText = ""
        var still = 0L
        while (result == null && waited < if (sent) 25_000L else 20_000L) {
            delay(if (sent) 1000L else 300L)
            val now = android.os.SystemClock.elapsedRealtime()
            val step = now - last
            if (!peeking && !checking) waited += step
            last = now
            val page = web.read()
            val check = page?.optBoolean("check") == true
            if (check && !checking) showPeek(true)
            if (!check && checking) showPeek(false)
            checking = check
            if (check) continue
            if (!sent) {
                if (page == null) continue
                delay(500)
                checked += page.strings("ids")
                triedTitles += page.strings("titles")
                // Gagal mengetik / mengirim: langsung ke pencarian biasa.
                if (!askOne(context, web, song)) break
                sent = true
                sentText = web.read()?.optString("text").orEmpty()
                lastText = sentText
                waited = 0L
                last = android.os.SystemClock.elapsedRealtime()
                continue
            }
            val text = page?.optString("text").orEmpty()
            still = if (text == lastText) still + step else 0L
            lastText = text
            var unknown = false
            for (id in page.strings("ids").filter { it !in checked }.take(8)) {
                val info = videoInfo(id)
                if (info == null) { unknown = true; continue }
                checked += id
                if (ownerOf(info.first, info.second, listOf(song)) != null) { result = id; break }
            }
            val answered = text != sentText && still >= 6_000L
            if (result == null && answered) {
                // Ada kartu berjudul lagunya tapi tanpa alamat: cari judul itu di YouTube.
                for (title in page.strings("titles").filter { it !in triedTitles }) {
                    triedTitles += title
                    if (ownerOf(title, "", listOf(song)) == null) continue
                    result = runCatching { com.shashwat.stopify.data.VideoPick.byTitle(title) }.getOrNull()
                    if (result != null) break
                }
                if (result == null && !unknown && page.strings("ids").all { it in checked }) break
            }
        }
        showPeek(false)
        done(result)
    }

    if (peek) AiPeek(context, web) { onPeek(false); onDismissPeek() }
}

private val KARAOKE_WORDS = listOf("karaoke", "instrumental", "minus one", "tanpa vokal", "no vocal")

/** Urutan pilihan: karaoke dengan video klip, lalu karaoke teks berjalan, baru sisanya. */
private fun karaokeRank(clip: KaraokeClip): Int {
    val title = " " + YtMatcher.normalize(clip.title) + " "
    fun has(vararg words: String) = words.any { title.contains(" $it ") }
    return when {
        has("video clip", "video klip", "videoclip", "videoklip", "original clip", "clip asli", "klip asli", "music video", "official video", "mv") -> 0
        has("lirik", "lyric", "lyrics", "teks berjalan") -> 1
        has("live", "acoustic", "akustik", "cover", "instrumental") -> 2
        else -> 1 // video karaoke biasa: teksnya berjalan
    }
}

/**
 * Mencari video karaoke lewat halaman AI Mode baru. Captcha ditampilkan supaya diklik sendiri;
 * kalau ditutup, [onDone] dapat daftar kosong. Jumlah hasil diatur di Pengaturan, tidak disimpan.
 */
@Composable
internal fun AiKaraokeSeek(song: SpotifyTrack, onDone: (List<KaraokeClip>) -> Unit) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var peek by remember { mutableStateOf(false) }
    val web = remember { AiWeb.take(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web) {
        val max = KaraokeCount.get(context)
        val found = LinkedHashMap<String, KaraokeClip>()
        web.awaitBox()
        val checked = mutableSetOf<String>()
        val triedTitles = mutableSetOf<String>()
        var waited = 0
        var sent = false
        var sentText = ""
        var lastText = ""
        var still = 0

        suspend fun add(id: String): Boolean {
            val info = videoInfo(id) ?: return false
            val title = " " + YtMatcher.normalize(info.first) + " "
            if (titleHas(info.first, song.name) && KARAOKE_WORDS.any { title.contains(" $it ") }) {
                found[id] = KaraokeClip(id, info.first, info.second)
            }
            return true
        }

        while (waited < if (sent) 35 else 20) {
            delay(if (sent) 1000L else 300L)
            val page = web.read()
            // Captcha: ditampilkan, waktunya tidak dihitung.
            peek = page?.optBoolean("check") == true
            if (peek) continue
            waited++
            if (page == null) continue
            if (!sent) {
                delay(500)
                checked += page.strings("ids")
                triedTitles += page.strings("titles")
                var tries = 0
                while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok" && tries < 10) { tries++; delay(1000) }
                val prompt = "Cari video karaoke di YouTube untuk lagu ini, $max pilihan terbaik. " +
                    "Urutan prioritas: 1) karaoke yang memakai video klip asli, 2) karaoke dengan teks berjalan, 3) sisanya. " +
                    "Yang paling akurat (judul dan penyanyinya cocok) taruh pertama. " +
                    "Balas cuma link saja, jangan pakai code block atau format lain:\n${song.name} - ${song.artist}"
                if (!typeAndSend(web, prompt)) break
                sent = true
                sentText = web.read()?.optString("text").orEmpty()
                lastText = sentText
                waited = 0
                continue
            }
            val text = page.optString("text")
            still = if (text == lastText) still + 1 else 0
            lastText = text
            for (id in page.strings("ids").filter { it !in checked }.take(8)) {
                if (add(id)) checked += id
            }
            if (text != sentText && still >= 6) {
                // Kartu video tanpa alamat: judulnya dicari di YouTube.
                for (title in page.strings("titles").filter { it !in triedTitles }) {
                    if (found.size >= max) break
                    triedTitles += title
                    if (!titleHas(title, song.name)) continue
                    val id = runCatching { com.shashwat.stopify.data.VideoPick.byTitle(title) }.getOrNull() ?: continue
                    if (id !in checked && add(id)) checked += id
                }
                break
            }
        }
        peek = false
        val artist = YtMatcher.normalize(song.artist.substringBefore(",")).replace(" ", "")
        // Peringkat sama: yang menyebut nama artisnya didahulukan, lalu yang official.
        done(found.values.sortedWith(compareBy<KaraokeClip> { karaokeRank(it) }.thenByDescending {
            artist.isNotEmpty() && YtMatcher.normalize("${it.title} ${it.channel}").replace(" ", "").contains(artist)
        }.thenByDescending {
            val title = " " + YtMatcher.normalize(it.title) + " "
            title.contains(" official ") || title.contains(" resmi ")
        }).take(max))
    }

    if (peek) AiPeek(context, web) { peek = false; done(emptyList()) }
}

/**
 * Merapikan nama lagu lewat AI Mode tanpa tombol: kirim, tunggu jawaban, masukkan ke database,
 * lanjut putaran berikutnya. Halamannya hanya ditampilkan kalau ada captcha.
 */
@Composable
internal fun AiRename(onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val done by rememberUpdatedState(onDone)
    var round by remember { mutableStateOf(0) }
    var peek by remember { mutableStateOf(false) }
    val web = remember(round) { AiWeb.open(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web) {
        val songs = withContext(Dispatchers.IO) { com.shashwat.stopify.data.SongDb.unnamed(app).take(25) }
        if (songs.isEmpty()) { done(); return@LaunchedEffect }
        val lines = songs.map { (sha, e) ->
            val file = e.optString("file")
            val (words, id) = com.shashwat.stopify.data.SongDb.cleanFileName(file)
            // Nama file yang hanya berisi id: judulnya diambil dulu dari YouTube.
            val name = words.ifBlank {
                val info = id?.let { videoInfo(it) }
                if (info != null && info.first.isNotBlank()) "${info.first} (kanal: ${info.second})" else file
            }
            "${sha.take(10)} = ${name.replace('|', ' ').replace('\n', ' ')}"
        }
        val prompt = "Rapikan nama lagu berikut menjadi nama artis dan judul asli. Balas HANYA di dalam satu blok kode, " +
            "satu lagu per baris, format KODE|Artis|Judul. Kode jangan diubah. Semua kode harus dijawab; kalau artisnya tidak diketahui, tulis Tanpa artis.\n" +
            lines.joinToString("\n")

        web.loadUrl("https://www.google.com/search?udm=50")
        delay(2500)
        var waited = 0
        while (true) {
            delay(1000)
            // Captcha: ditampilkan, waktunya tidak dihitung.
            peek = web.read()?.optBoolean("check") == true
            if (peek) continue
            if (web.js("(function(){$BOX return box?'ok':'wait'})()") == "ok") break
            if (++waited > 20) { done(); return@LaunchedEffect }
        }
        if (!typeAndSend(web, prompt)) { done(); return@LaunchedEffect }
        val sentText = web.read()?.optString("text").orEmpty()
        var text = sentText
        var still = 0
        waited = 0
        while (waited < 90 && !(text != sentText && still >= 6)) {
            delay(1000)
            val page = web.read()
            peek = page?.optBoolean("check") == true
            if (peek) continue
            waited++
            val now = page?.optString("text") ?: continue
            still = if (now == text) still + 1 else 0
            text = now
        }
        val count = withContext(Dispatchers.IO) {
            com.shashwat.stopify.data.SongDb.apply(app, text).also { count ->
                if (count > 0) {
                    val shas = songs.map { it.first }
                    com.shashwat.stopify.data.SongDb.fallback(app, shas)
                    com.shashwat.stopify.data.SongDb.markAsked(app, shas)
                }
            }
        }
        // Tidak ada yang terbaca: berhenti, dicoba lagi lain waktu.
        if (count > 0) {
            com.shashwat.stopify.ui.screens.LibraryScan.named(context)
            round++
        } else done()
    }

    if (peek) AiPeek(context, web) { peek = false; done() }
}
