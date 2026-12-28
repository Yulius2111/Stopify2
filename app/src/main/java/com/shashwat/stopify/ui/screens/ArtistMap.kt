package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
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
import androidx.core.content.FileProvider
import com.shashwat.stopify.PlaybackQueueStore
import com.shashwat.stopify.data.LocalMusic
import com.shashwat.stopify.data.MostPlayed
import com.shashwat.stopify.data.SongDb
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.player.AudioLevels
import com.shashwat.stopify.player.SpotifyAudioPlayer
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Kunci pengaturan jumlah maksimal lagu acak dari peta. */
internal const val SHUFFLE_MAX = "pref_shuffle_max"

/** Jangkauan acak sesi ini: 1 dekat, 2 jauh, 3 semua lagu. */
internal fun shuffleMode(context: Context) =
    context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getInt("shuffle_mode", 1)

/** Tombol shuffle di tab Artists: simpan pilihan, lalu langsung putar acakan baru. */
internal fun shuffleMap(context: Context, mode: Int) {
    val app = context.applicationContext
    Peta.mode = mode
    app.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).edit().putInt("shuffle_mode", mode).apply()
    val current = SpotifyAudioPlayer.getInstance(app).playbackState.value.currentTrack
    // Ada lagu: hanya jalurnya yang diganti. Belum ada: mulai acakan baru.
    if (current != null) Peta.shuffleQueue(app, current) else Peta.playShuffle(app)
}

/** Tab Artists diketuk lagi: tengahkan lagu yang diputar, atau yang terakhir diputar. */
internal fun focusMap(context: Context) = Peta.focus(context.applicationContext)

private const val LAST_URI = "pref_map_last_uri"

internal fun shuffleFromMap(context: Context, current: SpotifyTrack) =
    Peta.shuffleQueue(context.applicationContext, current)

/** WebView peta artis disimpan di sini supaya lagu tetap jalan saat pindah tab. */
/** Library memberi tahu peta saat ia tertutup, supaya berhenti menggambar. */
internal fun setMapCovered(covered: Boolean) {
    Peta.covered = covered
}

private object Peta {
    var web: WebView? = null
    @Volatile var covered = false
    var onPlay: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> }
    /** uri lagu -> sha, untuk menandai lagu yang sedang diputar di peta. */
    private var shaByUri: Map<String, String> = emptyMap()

    /** Memutar daftar lagu artis di player utama. */
    fun play(context: Context, shas: String, index: Int) {
        scope.launch {
            val wanted = JSONArray(shas)
            val db = withContext(Dispatchers.IO) { SongDb.read(context) }
            val uris = (0 until wanted.length()).map { db.optJSONObject(wanted.getString(it))?.optString("uri") }
            val local = LocalMusic.recent(context, uris.filterNotNull()).associateBy { it.uri }
            val picked = uris.map { uri -> uri?.let { local[it] } }
            val tracks = picked.filterNotNull()
            val start = tracks.indexOf(picked.getOrNull(index))
            if (start >= 0) {
                newSession()
                onPlay(tracks, start)
            }
            else Toast.makeText(context, "File tidak ditemukan. Tekan refresh.", Toast.LENGTH_SHORT).show()
        }
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var mode = 1
    /** Lagu-lagu hasil shuffle sesi ini. Memutar lagu di luar daftar ini memulai sesi baru. */
    private val session = mutableSetOf<String>()

    /** Sesi baru: ingatan lagu dikosongkan dan jangkauan tetap. */
    private fun newSession() {
        session.clear()
        web?.evaluateJavascript("heard.clear()", null)
    }

    /** Selesai begitu peta sudah memuat daftar lagunya. */
    private val loaded = CompletableDeferred<Unit>()

    /** Lagu-lagu di sekitar [sha] pada peta, sebanyak batas di Pengaturan. */
    suspend fun around(context: Context, sha: String): List<SpotifyTrack> {
        val web = view(context)
        if (withTimeoutOrNull(8_000) { loaded.await() } == null) return emptyList()
        val max = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getInt(SHUFFLE_MAX, 20)
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript("around(${JSONObject.quote(sha)},$max,$mode)") { answer.complete(it) }
        val shas = runCatching { JSONArray(answer.await()) }.getOrElse { return emptyList() }
        val db = withContext(Dispatchers.IO) { SongDb.read(context) }
        val uris = (0 until shas.length()).mapNotNull { db.optJSONObject(shas.getString(it))?.optString("uri") }
        val local = LocalMusic.recent(context, uris).associateBy { it.uri }
        return uris.mapNotNull { local[it] }.also { found -> session.addAll(found.map { it.uri }) }
    }

    fun playAround(context: Context, sha: String) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) { SongDb.read(context).optJSONObject(sha)?.optString("uri") }
            val first = LocalMusic.recent(context, listOfNotNull(uri)).firstOrNull { it.uri == uri }
            if (first != null) {
                newSession()
                session.add(first.uri)
                onPlay(listOf(first) + around(context, sha), 0)
            }
            else Toast.makeText(context, "File tidak ditemukan.", Toast.LENGTH_SHORT).show()
        }
    }

    fun focus(context: Context) {
        scope.launch {
            val web = view(context)
            if (withTimeoutOrNull(8_000) { loaded.await() } == null) return@launch
            val uri = SpotifyAudioPlayer.getInstance(context).playbackState.value.currentTrack?.uri
                ?: context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getString(LAST_URI, null)
            val sha = uri?.let { shaByUri[it] }
            if (sha != null) web.evaluateJavascript("focusSong(${JSONObject.quote(sha)})", null)
            else Toast.makeText(context, "Belum ada lagu terakhir di peta.", Toast.LENGTH_SHORT).show()
        }
    }

    fun playShuffle(context: Context) {
        scope.launch {
            view(context)
            if (withTimeoutOrNull(8_000) { loaded.await() } == null) return@launch
            val current = SpotifyAudioPlayer.getInstance(context).playbackState.value.currentTrack
            current?.let { session.add(it.uri) }
            val tracks = around(context, current?.uri?.let { shaByUri[it] }.orEmpty())
            if (tracks.isEmpty()) Toast.makeText(context, "Belum ada lagu lain untuk diacak.", Toast.LENGTH_SHORT).show()
            else {
                onPlay(tracks, 0)
            }
        }
    }

    /** Tombol acak di Queue: antrean diganti lagu di sekitar lagu yang sedang diputar. */
    fun shuffleQueue(context: Context, current: SpotifyTrack) {
        scope.launch {
            view(context)
            withTimeoutOrNull(8_000) { loaded.await() }
            val sha = shaByUri[current.uri]
            session.add(current.uri)
            val tracks = sha?.let { around(context, it) }.orEmpty()
            if (tracks.isEmpty()) {
                Toast.makeText(context, "Lagu ini belum ada di peta artis.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            PlaybackQueueStore.queue.clear()
            PlaybackQueueStore.queue.addAll(tracks)
            SpotifyAudioPlayer.getInstance(context).clearPreloadedNext()
        }
    }

    fun show(context: Context) {
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val list = JSONArray()
                val scores = MostPlayed.mapScores(context)
                SongDb.songs(context).forEach { (sha, e) ->
                    list.put(JSONObject(e.toString()).put("sha", sha).put("score", scores.optInt(e.optString("uri"))))
                }
                list
            }
            shaByUri = (0 until list.length()).associate { list.getJSONObject(it).let { e -> e.optString("uri") to e.getString("sha") } }
            web?.evaluateJavascript("setLibrary($list)") { loaded.complete(Unit) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun view(context: Context): WebView = web ?: WebView(context).also { view ->
        web = view
        com.shashwat.stopify.data.WifiGate.guard(view)
        mode = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getInt("shuffle_mode", 1)
        // Tanpa ini WebView memakai tinggi "wrap content" dan kanvas peta jadi setinggi nol.
        view.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.addJavascriptInterface(object {
            @JavascriptInterface fun toast(text: String) { view.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() } }
            @JavascriptInterface fun play(shas: String, index: Int) { view.post { Peta.play(context, shas, index) } }
            @JavascriptInterface fun playAround(sha: String) { view.post { Peta.playAround(context, sha) } }
            @JavascriptInterface fun toggle() { view.post { SpotifyAudioPlayer.getInstance(context).togglePlayPause() } }
            @JavascriptInterface fun ready() { show(context) }
        }, "Android")
        // Semua geseran di area peta milik peta; pindah tab lewat judul dan tombol tab.
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.host == "peta.local") serve(context, request) else null
        }
        view.loadUrl("https://peta.local/index.html")
        // Peta mengikuti player utama: lagu aktif, progres, dan irama.
        scope.launch {
            val player = SpotifyAudioPlayer.getInstance(context)
            var lastUri: String? = null
            var idleSent: Boolean? = null
            while (true) {
                val state = player.playbackState.value
                val uri = state.currentTrack?.uri
                if (uri != null && uri != lastUri) {
                    lastUri = uri
                    context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).edit().putString(LAST_URI, uri).apply()
                    if (uri !in session) newSession()
                    else shaByUri[uri]?.let { sha ->
                        // Next atau pindah otomatis: antrean tetap.
                        view.evaluateJavascript("markHeard(${JSONObject.quote(sha)})", null)
                    }
                }
                val visible = !covered && view.isShown && view.windowVisibility == android.view.View.VISIBLE
                if (loaded.isCompleted && idleSent != !visible) {
                    idleSent = !visible
                    view.evaluateJavascript("setIdle(${!visible})", null)
                }
                if (visible) {
                    val sha = state.currentTrack?.uri?.let { shaByUri[it] }
                    val progress = if (state.durationMs > 0) state.currentPositionMs.toDouble() / state.durationMs else 0.0
                    val levels = AudioLevels.current()?.joinToString(",", "[", "]") ?: "null"
                    // Benang: lagu sekarang + maksimal 5 lagu ke depan.
                    val next = PlaybackQueueStore.queue.take(5).mapNotNull { shaByUri[it.uri] }
                    val thread = JSONArray(listOfNotNull(sha) + if (sha != null) next else emptyList())
                    view.evaluateJavascript(
                        "setNow(${sha?.let { JSONObject.quote(it) } ?: "null"},${state.isPlaying},${progress.coerceIn(0.0, 1.0)},$levels,$thread)", null
                    )
                }
                delay(if (state.isPlaying && visible) 60L else 300L)
            }
        }
    }

    private fun serve(context: Context, request: WebResourceRequest): WebResourceResponse? {
        return runCatching<WebResourceResponse?> {
        val parts = request.url.pathSegments
        if (parts.first() == "index.html") return WebResourceResponse("text/html", "utf-8", context.assets.open("peta-artis.html"))
        if (parts[0] == "art") {
            val saved = SongDb.cover(context, parts[1])
            if (saved.exists()) return WebResourceResponse("image/jpeg", null, saved.inputStream())
        }
        val entry = SongDb.snapshot(context).getJSONObject(parts[1])
        val uri = Uri.parse(entry.getString("uri"))
        if (parts[0] == "art") {
            val tags = android.media.MediaMetadataRetriever()
            val art = try { tags.setDataSource(context, uri); tags.embeddedPicture } finally { tags.release() }
            return WebResourceResponse("image/jpeg", null, art!!.inputStream())
        }
        null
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
                    if (SongDb.pending(app).isEmpty()) {
                        listFile(app).delete()
                        null
                    }
                    else SongDb.prompt(app).let { it to saveList(app, it) }
                }.getOrNull()
            }
        }
    }

    fun start(context: Context) {
        val app = context.applicationContext
        if (running) return
        running = true
        Peta.scope.launch {
            val added = withContext(Dispatchers.IO) {
                removeOldLists(app)
                MostPlayed.freezeForMap(app)
                runCatching { SongDb.scan(app) }.getOrNull()
            }
            Peta.show(app)
            val summary = if (added == null) "Gagal memindai lagu." else withContext(Dispatchers.IO) {
                "${SongDb.songs(app).size} lagu, ${SongDb.pending(app).size} belum dirapikan."
            }
            Toast.makeText(app, summary, Toast.LENGTH_SHORT).show()
            try {
                if (added != null) fillCovers(app)
            } finally {
                running = false
            }
            if (added != null) nextAi(app)
        }
    }

    /** Hanya kalau semua lagu sudah dinamai: cari cover untuk yang belum punya. */
    private suspend fun fillCovers(app: Context) {
        val targets = withContext(Dispatchers.IO) {
            if (SongDb.pending(app).isEmpty()) SongDb.withoutCover(app) else emptyList()
        }
        if (targets.isEmpty()) return
        Toast.makeText(app, "Mulai mencari cover ${targets.size} lagu…", Toast.LENGTH_SHORT).show()
        val count = withContext(Dispatchers.IO) {
            runCatching {
                SongDb.fillCovers(app, targets) { artists ->
                    withContext(Dispatchers.Main) {
                        Peta.show(app)
                        Toast.makeText(app, "Cover artis: $artists masuk. Lanjut per lagu…", Toast.LENGTH_SHORT).show()
                    }
                }
            }.getOrNull()
        }
        Peta.show(app)
        val text = if (count == null) "Pencarian cover gagal."
        else "Cover selesai: $count masuk, ${targets.size - count} tidak didapat."
        Toast.makeText(app, text, Toast.LENGTH_LONG).show()
    }
}

/** Daftar lagu untuk lampiran AI: hanya sementara di cache, database tetap jadi sumbernya. */
private fun listFile(context: Context) = File(context.cacheDir, "lagu-baru.txt")

private fun saveList(context: Context, text: String): Uri {
    val file = listFile(context).apply { writeText(text) }
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

/** Versi lama menyimpan lagu-baru.txt di Download; bersihkan sisa buatan app ini. */
private fun removeOldLists(context: Context) {
    if (Build.VERSION.SDK_INT < 29) return
    runCatching {
        context.contentResolver.delete(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?", arrayOf("lagu-baru%.txt")
        )
    }
}

@Composable
fun ArtistMap(modifier: Modifier = Modifier, onPlay: (List<SpotifyTrack>, Int) -> Unit) {
    val app = LocalContext.current.applicationContext
    SideEffect { Peta.onPlay = onPlay }
    AndroidView(
        factory = { Peta.view(app).also { (it.parent as? ViewGroup)?.removeView(it) } },
        modifier = modifier
    )
}

/** Tampil setelah scan bila ada lagu yang perlu dirapikan. */
@Composable
internal fun LibraryAiDialog() {
    LibraryScan.ai?.let { (prompt, attachment) ->
        val app = LocalContext.current.applicationContext
        key(prompt) {
            AiDialog(prompt, attachment) {
                LibraryScan.ai = null
                listFile(app).delete()
            }
        }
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
                com.shashwat.stopify.data.WifiGate.guard(this)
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
