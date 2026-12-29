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

private val VIDEO_ID = Regex("""(?:youtube\.com/(?:watch\?(?:[^\s"']*&)?v=|shorts/)|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""")

// Teks jawaban dulu, baru alamat link di halaman.
private const val READ_PAGE = """(function(){
var links=Array.prototype.map.call(document.querySelectorAll('a[href]'),function(a){return a.href});
var check=location.pathname.indexOf('/sorry')==0||location.hostname.indexOf('consent.')==0||
/just a moment/i.test(document.title)||!!document.querySelector('#captcha-form,iframe[src*="challenges.cloudflare.com"]');
return JSON.stringify({check:check,text:(document.body?document.body.innerText:'')+'\n'+links.join('\n')})})()"""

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

/** Mengetik di kotak AI Mode seperti manual: lampirkan cover, isi pertanyaan, tekan kirim. */
private suspend fun ask(context: Context, web: WebView, track: SpotifyTrack): Boolean {
    var tries = 0
    while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok") {
        if (++tries > 10) return false
        delay(1000)
    }
    var attached = false
    coverBase64(context, track.coverUrl)?.let { cover ->
        val before = web.js(COUNT_IMAGES).toIntOrNull() ?: 0
        web.js(attachScript(cover))
        for (i in 1..8) {
            delay(1000)
            if ((web.js(COUNT_IMAGES).toIntOrNull() ?: 0) > before) { attached = true; break }
        }
        if (attached) delay(2500) // tunggu unggahannya selesai
        else android.widget.Toast.makeText(context, "Cover tidak terlampir, lanjut tanpa cover", android.widget.Toast.LENGTH_SHORT).show()
    }
    val prompt = "Cari video klip resmi di YouTube untuk lagu \"${track.name}\" dari ${track.artist}. " +
        (if (attached) "Gambar terlampir adalah cover lagunya, cocokkan dengan itu. " else "") +
        "Balas hanya dengan 1 link video, format youtube.com/watch?v=ID, tanpa penjelasan."
    web.js(typeScript(prompt))
    repeat(4) {
        delay(1200)
        if (web.js(SEND) == "sent") return true
    }
    return false
}

/** AI bisa mengarang link: videonya harus benar ada dan judulnya cocok dengan judul lagu. */
private suspend fun matches(videoId: String, song: String): Boolean? = withContext(Dispatchers.IO) {
    try {
        val url = "https://www.youtube.com/oembed?format=json&url=" +
            Uri.encode("https://www.youtube.com/watch?v=$videoId")
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", SpotifyWebClient.USER_AGENT)
        if (conn.responseCode !in 200..299) return@withContext false
        val title = " " + YtMatcher.normalize(
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optString("title")
        ) + " "
        val words = YtMatcher.normalize(song.substringBefore(" (").substringBefore(" - "))
            .split(" ").filter { it.isNotBlank() }
        words.isNotEmpty() && words.count { title.contains(" $it ") } * 2 > words.size
    } catch (e: java.io.IOException) {
        null // jaringan: dicoba lagi di putaran berikutnya
    }
}

/**
 * Bertanya ke AI Mode Google di WebView yang tersembunyi di belakang layar aplikasi.
 * [peek] menampilkan WebView aslinya; Back menyembunyikannya lagi, pencarian tetap jalan.
 * [onDone] berisi null kalau 60 detik tidak dapat link yang cocok.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AiVideoSearch(
    track: SpotifyTrack,
    peek: Boolean,
    onPeek: (Boolean) -> Unit,
    onDone: (String?) -> Unit
) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val showPeek by rememberUpdatedState(onPeek)
    val peeking by rememberUpdatedState(peek)
    val web = remember(track.id) {
        WebView(context).apply {
            com.shashwat.stopify.data.WifiGate.guard(this)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
        }
    }
    val alive = remember(web) { booleanArrayOf(true) }
    fun hide() {
        if (!alive[0]) return
        (web.parent as? ViewGroup)?.removeView(web)
        web.alpha = 0.01f
        // Paling bawah: tertutup tampilan aplikasi, tapi halamannya tetap berjalan.
        (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
            ?.addView(web, 0, ViewGroup.LayoutParams(-1, -1))
    }

    DisposableEffect(web) {
        hide()
        // Halaman AI Mode kosong; pertanyaannya diketik di kotaknya, bukan lewat alamat.
        web.loadUrl("https://www.google.com/search?udm=50")
        onDispose {
            alive[0] = false
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }

    LaunchedEffect(web) {
        val rejected = mutableSetOf<String>()
        var waited = 0
        var checking = false
        var found: String? = null
        var sent = false
        while (found == null && waited < 60_000) {
            delay(1500)
            val page = web.read()
            val check = page?.optBoolean("check") == true
            // Pemeriksaan "bukan robot": tampilkan sekali supaya bisa diklik, tutup sendiri setelah lewat.
            if (check && !checking) showPeek(true)
            if (!check && checking) showPeek(false)
            checking = check
            if (check) continue
            if (!sent) {
                if (page == null) continue
                delay(1500) // biarkan halamannya siap dulu
                // Gagal terkirim: tampilkan, teksnya sudah di kotak tinggal ditekan kirim.
                if (!ask(context, web, track)) showPeek(true)
                sent = true
                continue
            }
            val ids = VIDEO_ID.findAll(page?.optString("text").orEmpty()).map { it.groupValues[1] }.distinct()
            for (id in ids.filter { it !in rejected }.take(5).toList()) {
                val ok = matches(id, track.name)
                if (ok == true) { found = id; break }
                if (ok == false) rejected += id
            }
            // Waktu tidak dihitung selama halamannya sedang dilihat.
            if (!peeking) waited += 1500
        }
        // Hasil ditahan sampai aplikasi ada di depan lagi.
        while ((context as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == false) delay(500)
        done(found)
    }

    if (peek) {
        Dialog(onDismissRequest = { onPeek(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = {
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.alpha = 1f
                    web
                })
                DisposableEffect(web) { onDispose { hide() } }
            }
        }
    }
}
