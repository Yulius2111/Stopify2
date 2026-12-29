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
        val prompt = "Cari video klip resmi di YouTube untuk lagu \"${track.name}\" dari ${track.artist}. " +
            "Balas hanya dengan 1 link video, format youtube.com/watch?v=ID, tanpa penjelasan."
        web.loadUrl("https://www.google.com/search?udm=50&q=" + Uri.encode(prompt))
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
        while (found == null && waited < 60_000) {
            delay(1500)
            val page = web.read()
            val check = page?.optBoolean("check") == true
            // Pemeriksaan "bukan robot": tampilkan sekali supaya bisa diklik, tutup sendiri setelah lewat.
            if (check && !checking) showPeek(true)
            if (!check && checking) showPeek(false)
            checking = check
            if (check) continue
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
