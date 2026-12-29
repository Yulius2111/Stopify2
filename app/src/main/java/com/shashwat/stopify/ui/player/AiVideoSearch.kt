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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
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

/** Link video hasil AI Mode disimpan per lagu, supaya tidak dicari ulang. */
internal object AiVideoMemory {
    private fun prefs(context: Context) = context.getSharedPreferences("ai_video", 0)
    fun get(context: Context, trackId: String): String? = prefs(context).getString(trackId, null)
    fun put(context: Context, trackId: String, videoId: String) {
        prefs(context).edit().putString(trackId, videoId).apply()
    }
}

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

/** Satu WebView AI Mode untuk seterusnya: chatnya tidak ditutup, lagu berikutnya tinggal diteruskan. */
@SuppressLint("StaticFieldLeak", "SetJavaScriptEnabled")
private object AiWeb {
    private var web: WebView? = null
    var reload = true // muat ulang halaman: pertama kali, atau setelah pencarian gagal

    fun hide(context: Context, view: WebView) {
        (view.parent as? ViewGroup)?.removeView(view)
        view.alpha = 0.01f
        // Paling bawah: tertutup tampilan aplikasi, tapi halamannya tetap berjalan.
        (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
            ?.addView(view, 0, ViewGroup.LayoutParams(-1, -1))
    }

    fun get(context: Context): WebView {
        web?.let { old ->
            if (old.context === context) return old
            (old.parent as? ViewGroup)?.removeView(old)
            old.destroy()
        }
        reload = true
        return WebView(context).apply {
            com.shashwat.stopify.data.WifiGate.guard(this)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
        }.also { web = it }
    }
}

/** Sesi video baru: daftar berikutnya dimulai di chat baru. */
internal fun newAiChat() { AiWeb.reload = true }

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

/** Melampirkan beberapa cover sekaligus, urut sesuai daftar. */
private fun attachManyScript(covers: List<String>) = """(function(){$BOX if(!box)return 'wait';
var files=new DataTransfer();${JSONArray(covers)}.forEach(function(b,n){
var raw=atob(b),data=new Uint8Array(raw.length);for(var i=0;i<raw.length;i++)data[i]=raw.charCodeAt(i);
files.items.add(new File([data],'cover'+(n+1)+'.jpg',{type:'image/jpeg'}))});
var input=Array.prototype.filter.call(document.querySelectorAll('input[type=file]'),
function(f){return !f.accept||f.accept.indexOf('image')>=0})[0];
if(input){input.multiple=true;input.files=files.files;input.dispatchEvent(new Event('change',{bubbles:true}))}
else{box.focus();box.dispatchEvent(new ClipboardEvent('paste',{clipboardData:files,bubbles:true,cancelable:true}))}
return 'ok'})()"""

/** Satu unggahan: lampirkan cover (paling banyak [PER_UPLOAD]), tulis daftarnya, kirim. */
private suspend fun askMany(context: Context, web: WebView, songs: List<SpotifyTrack>): Boolean {
    var tries = 0
    while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok") {
        if (++tries > 10) return false
        delay(1000)
    }
    val covers = songs.map { coverBase64(context, it.coverUrl) }
    val files = covers.filterNotNull()
    var attached = false
    if (files.isNotEmpty()) {
        val before = web.js(COUNT_IMAGES).toIntOrNull() ?: 0
        web.js(attachManyScript(files))
        var shown = 0
        for (i in 1..15) {
            delay(1000)
            shown = (web.js(COUNT_IMAGES).toIntOrNull() ?: 0) - before
            if (shown >= files.size) break
        }
        attached = shown > 0
        if (attached) delay(4000) // tunggu semua unggahannya selesai
        else android.widget.Toast.makeText(context, "Cover tidak terlampir, lanjut tanpa cover", android.widget.Toast.LENGTH_SHORT).show()
    }
    var picture = 0
    val list = songs.mapIndexed { i, song ->
        val mark = if (attached && covers[i] != null) " (cover: gambar ${++picture})" else ""
        "${i + 1}. ${song.name} - ${song.artist}$mark"
    }.joinToString("\n")
    val note = if (attached) "Gambar terlampir adalah cover lagunya, cocokkan dengan itu. " else ""
    return typeAndSend(web, "Cari video klip resmi di YouTube untuk lagu-lagu ini. ${note}Balas link saja:\n$list")
}

private const val PER_UPLOAD = 10

/**
 * Daftar lagu dibagi per unggahan (paling banyak 10 cover), tiap bagian ditanyakan bergantian.
 * Tiap link yang cocok langsung dilaporkan lewat [onFound]; [onDone] dipanggil sekali di akhir.
 */
@Composable
internal fun AiVideoBatch(
    songs: List<SpotifyTrack>,
    peek: Boolean,
    onPeek: (Boolean) -> Unit,
    onFound: (SpotifyTrack, String) -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val found by rememberUpdatedState(onFound)
    val done by rememberUpdatedState(onDone)
    val showPeek by rememberUpdatedState(onPeek)
    val peeking by rememberUpdatedState(peek)
    val web = remember(context) { AiWeb.get(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { }
    }

    LaunchedEffect(web, songs) {
        var total = 0
        try {
            for (part in songs.chunked(PER_UPLOAD)) {
                val left = part.toMutableList()
                // Chat yang sama diteruskan; link jawaban lama dilewati lewat "checked".
                if (AiWeb.reload) {
                    web.loadUrl("https://www.google.com/search?udm=50")
                    AiWeb.reload = false
                    delay(2500)
                }
                val checked = mutableSetOf<String>()
                val triedTitles = mutableSetOf<String>()
                var waited = 0L
                var last = android.os.SystemClock.elapsedRealtime()
                var checking = false
                var sent = false
                var sentText = ""
                var lastText = ""
                var still = 0L
                var firstHit = 0L // saat link / judul pertama yang cocok muncul
                while (left.isNotEmpty() && waited < if (sent) 45_000L else 30_000L) {
                    delay(1000)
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
                        delay(1500)
                        checked += page.strings("ids")
                        triedTitles += page.strings("titles")
                        if (!askMany(context, web, part)) showPeek(true)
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
                        val song = ownerOf(info.first, info.second, left) ?: continue
                        left -= song
                        found(song, id)
                    }
                    val cards = page?.strings("titles").orEmpty().filter { it !in triedTitles }
                    if (firstHit == 0L && (left.size < part.size || cards.any { ownerOf(it, "", left) != null })) firstHit = now
                    // Sudah ada yang cocok: cukup tunggu teks diam sebentar, paling lama 15 detik.
                    val answered = text != sentText &&
                        if (firstHit > 0L) still >= 5_000L || now - firstHit >= 15_000L else still >= 12_000L
                    // Ada kartu berjudul lagunya tapi tanpa alamat: cari judul itu di YouTube.
                    if (answered) {
                        for (title in page.strings("titles").filter { it !in triedTitles }) {
                            triedTitles += title
                            val song = ownerOf(title, "", left) ?: continue
                            val id = runCatching { com.shashwat.stopify.data.VideoPick.byTitle(title) }.getOrNull() ?: continue
                            left -= song
                            found(song, id)
                        }
                        if (!unknown && page.strings("ids").all { it in checked }) break
                    }
                }
                total += part.size - left.size
                // Tidak ada hasil sama sekali: halamannya dianggap macet, berikutnya chat baru.
                if (left.size == part.size) AiWeb.reload = true
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            AiWeb.reload = true
            throw e
        }
        while ((context as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == false) delay(500)
        android.widget.Toast.makeText(
            context, "$total dari ${songs.size} link video siap", android.widget.Toast.LENGTH_SHORT
        ).show()
        done()
    }

    if (peek) AiPeek(context, web) { onPeek(false) }
}
