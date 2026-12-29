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
 * atau null kalau jawabannya tanpa link (pemanggil memakai pencarian YouTube biasa).
 */
@Composable
internal fun AiVideoSeek(
    song: SpotifyTrack,
    peek: Boolean,
    onPeek: (Boolean) -> Unit,
    onDone: (String?) -> Unit
) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val showPeek by rememberUpdatedState(onPeek)
    val peeking by rememberUpdatedState(peek)
    val web = remember(context) { AiWeb.get(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { }
    }

    LaunchedEffect(web, song.id) {
        var result: String? = null
        var finished = false
        try {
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
            // Link di jawaban yang judulnya tidak cocok: tetap dipakai kalau tidak ada yang lebih pas.
            var spare: String? = null
            while (result == null && waited < if (sent) 15_000L else 20_000L) {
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
                    if (spare == null && info.first.isNotBlank()) spare = id
                }
                // Jawaban sudah diam, atau waktunya hampir habis: kartu link tetap sempat dibaca.
                val answered = text != sentText && (still >= 6_000L || sent && waited >= 14_000L)
                if (result == null && answered) {
                    // Ada kartu berjudul lagunya tapi tanpa alamat: cari judul itu di YouTube.
                    for (title in page.strings("titles").filter { it !in triedTitles }) {
                        triedTitles += title
                        if (!titleHas(title, song.name)) continue
                        result = runCatching { com.shashwat.stopify.data.VideoPick.byTitle(title) }.getOrNull()
                        if (result != null) break
                    }
                    // Jawaban AI dipercaya, walau nama artisnya beda dari data lagu.
                    if (result == null) result = spare
                }
            }
            if (result == null) result = spare // waktu habis
            finished = true
        } finally {
            // Dibatalkan atau tidak ada hasil: berikutnya mulai chat baru.
            if (!finished || result == null) AiWeb.reload = true
        }
        showPeek(false)
        done(result)
    }

    if (peek) AiPeek(context, web) { onPeek(false) }
}
