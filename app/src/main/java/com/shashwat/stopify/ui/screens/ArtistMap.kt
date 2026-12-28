package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shashwat.stopify.data.SongDb
import com.shashwat.stopify.player.SpotifyAudioPlayer
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream

/** WebView peta artis disimpan di sini supaya lagu tetap jalan saat pindah tab. */
private object Peta {
    var web: WebView? = null
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun show(context: Context, message: String? = null) {
        scope.launch {
            val (list, waiting) = withContext(Dispatchers.IO) {
                val list = JSONArray()
                SongDb.songs(context).forEach { (sha, e) -> list.put(JSONObject(e.toString()).put("sha", sha)) }
                list to SongDb.pending(context).size
            }
            val text = message ?: if (list.length() == 0) "Belum ada data. Tekan tombol refresh di atas."
            else "${list.length()} lagu, $waiting belum dirapikan."
            web?.evaluateJavascript("setLibrary($list,${JSONObject.quote(text)})", null)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun view(context: Context): WebView = web ?: WebView(context).also { view ->
        web = view
        // Tanpa ini WebView memakai tinggi "wrap content" dan kanvas peta jadi setinggi nol.
        view.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.mediaPlaybackRequiresUserGesture = false
        view.addJavascriptInterface(object {
            @JavascriptInterface fun ready() { show(context) }
            @JavascriptInterface fun playing() { view.post { SpotifyAudioPlayer.getInstance(context).pause() } }
        }, "Android")
        // Geser di area peta menggerakkan peta; geser di judul atau teks bawah pindah tab.
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val inMap = event.y < v.height - 50 * v.resources.displayMetrics.density
                v.parent?.requestDisallowInterceptTouchEvent(inMap)
            }
            false
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.host == "peta.local") serve(context, request) else null
        }
        view.loadUrl("https://peta.local/index.html")
        // Pemutar utama mulai bunyi: hentikan suara peta.
        scope.launch {
            var was = false
            SpotifyAudioPlayer.getInstance(context).playbackState.collect {
                if (it.isPlaying && !was) view.evaluateJavascript("stopAll()", null)
                was = it.isPlaying
            }
        }
    }

    private fun serve(context: Context, request: WebResourceRequest): WebResourceResponse? {
        return runCatching {
        val parts = request.url.pathSegments
        if (parts.first() == "index.html") return WebResourceResponse("text/html", "utf-8", context.assets.open("peta-artis.html"))
        if (parts[0] == "art") {
            val saved = SongDb.cover(context, parts[1])
            if (saved.exists()) return WebResourceResponse("image/jpeg", null, saved.inputStream())
        }
        val entry = SongDb.read(context).getJSONObject(parts[1])
        val uri = Uri.parse(entry.getString("uri"))
        if (parts[0] == "art") {
            val tags = android.media.MediaMetadataRetriever()
            val art = try { tags.setDataSource(context, uri); tags.embeddedPicture } finally { tags.release() }
            return WebResourceResponse("image/jpeg", null, art!!.inputStream())
        }
        // Audio dengan dukungan Range (m4a perlu lompat ke akhir file).
        val size = entry.getLong("size")
        val range = request.requestHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
            ?.removePrefix("bytes=")?.split("-")
        val from = range?.getOrNull(0)?.toLongOrNull() ?: 0L
        val to = range?.getOrNull(1)?.toLongOrNull() ?: (size - 1)
        val input = context.contentResolver.openInputStream(uri)!!
        var skipped = 0L
        while (skipped < from) {
            val n = input.skip(from - skipped)
            if (n <= 0) break
            skipped += n
        }
        val limited = object : FilterInputStream(input) {
            var left = to - from + 1
            override fun read(): Int = if (left <= 0) -1 else super.read().also { left-- }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                return super.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it > 0) left -= it }
            }
        }
        val type = context.contentResolver.getType(uri) ?: "audio/mpeg"
        val headers = mutableMapOf("Accept-Ranges" to "bytes", "Content-Length" to "${to - from + 1}")
        if (range != null) headers["Content-Range"] = "bytes $from-$to/$size"
        WebResourceResponse(type, null, if (range != null) 206 else 200, if (range != null) "Partial Content" else "OK", headers, limited)
        }.getOrNull()
    }
}

/** Scan penuh yang dipicu tombol refresh Library. Tetap jalan walau pindah tab. */
internal object LibraryScan {
    var running by mutableStateOf(false)
        private set

    /** Permintaan AI yang sedang dibuka: teks dan lampirannya. */
    var ai by mutableStateOf<Pair<String, Uri>?>(null)

    /** Membuka putaran berikutnya selama masih ada lagu yang belum dirapikan. */
    fun nextAi(context: Context) {
        val app = context.applicationContext
        Peta.scope.launch {
            ai = withContext(Dispatchers.IO) {
                runCatching {
                    if (SongDb.pending(app).isEmpty()) null
                    else SongDb.prompt(app).let { it to saveList(app, it) }
                }.getOrNull()
            }
        }
    }

    fun start(context: Context) {
        val app = context.applicationContext
        if (running) return
        running = true
        Peta.web?.evaluateJavascript("say('Memindai lagu...')", null)
        Peta.scope.launch {
            val added = withContext(Dispatchers.IO) { runCatching { SongDb.scan(app) }.getOrNull() }
            Peta.show(app, if (added == null) "Gagal memindai lagu." else null)
            running = false
            if (added != null) nextAi(app)
        }
    }
}

/** Simpan daftar ke Download (dan dipakai sebagai lampiran di Google AI). */
private fun saveList(context: Context, text: String): Uri {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "lagu-baru.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
            context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
            return uri
        }
    }
    return Uri.fromFile(File(context.cacheDir, "lagu-baru.txt").apply { writeText(text) })
}

@Composable
fun ArtistMap(modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    AndroidView(
        factory = { Peta.view(app).also { (it.parent as? ViewGroup)?.removeView(it) } },
        modifier = modifier
    )
}

/** Tampil setelah scan bila ada lagu yang perlu dirapikan. */
@Composable
internal fun LibraryAiDialog() {
    LibraryScan.ai?.let { (prompt, attachment) ->
        key(prompt) { AiDialog(prompt, attachment) { LibraryScan.ai = null } }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AiDialog(prompt: String, attachment: Uri, onClose: () -> Unit) {
    val context = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }

    fun take() {
        web?.evaluateJavascript("document.body.innerText") { raw ->
            val page = runCatching { JSONArray("[$raw]").getString(0) }.getOrDefault("")
            var count = SongDb.apply(context, page)
            if (count == 0) {
                val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                count = SongDb.apply(context, clip?.getItemAt(0)?.text?.toString().orEmpty())
            }
            if (count > 0) {
                Peta.show(context.applicationContext)
                Toast.makeText(context, "$count lagu masuk database", Toast.LENGTH_SHORT).show()
                onClose()
                LibraryScan.nextAi(context)
            } else Toast.makeText(context, "Hasil belum terbaca. Salin jawaban AI lalu tekan lagi.", Toast.LENGTH_LONG).show()
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onClose) { Text("Tutup") }
                    Button(onClick = { take() }) { Text("Masukkan ke database") }
                }
                AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        webChromeClient = object : WebChromeClient() {
                            // Tombol lampirkan di halaman langsung memakai daftar txt kita.
                            override fun onShowFileChooser(
                                v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
                            ): Boolean {
                                callback.onReceiveValue(arrayOf(attachment))
                                return true
                            }
                        }
                        loadUrl("https://www.google.com/search?udm=50&q=" + Uri.encode(prompt))
                        web = this
                    }
                })
            }
        }
    }
}
