package com.shashwat.stopify.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.shashwat.stopify.R
import com.shashwat.stopify.data.SpotifyTrack
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.net.URL

/** queueIndex < 0 = riwayat atau lagu sekarang. */
internal class ShelfItem(val track: SpotifyTrack, val queueIndex: Int)

/** Penghubung ke rak CD di assets/shelf/index.html: kiri riwayat, tengah lagu sekarang, kanan antrean. */
internal class ShelfState {
    var visible by mutableStateOf(false)   // gestur sedang memakai rak
    var drawn by mutableStateOf(false)     // HTML sudah siap, piringan asli disembunyikan
    @Volatile var items: List<ShelfItem> = emptyList()
    var build: () -> Pair<List<ShelfItem>, Int> = { emptyList<ShelfItem>() to 0 }
    var onPlay: (ShelfItem) -> Unit = {}
    var playing = false
    var web: WebView? = null
    var holding = false        // jari sedang menggeser rak
        private set
    var touchedAt = 0L         // sentuhan terakhir, untuk kembali otomatis ke tampilan normal
        private set
    private var loaded = false
    private var sent = ""
    private val pending = mutableListOf<String>()

    private fun js(code: String) {
        if (loaded) web?.evaluateJavascript(code, null) else pending.add(code)
    }

    fun pageLoaded() {
        loaded = true
        pending.forEach { web?.evaluateJavascript(it, null) }
        pending.clear()
    }

    /** Dipanggil saat pemutar diam: 3 cover disiapkan duluan. */
    fun prepare() {
        if (visible) return
        val (list, now) = build()
        if (list.isEmpty()) return
        items = list
        val data = JSONArray()
        list.forEach {
            data.put(JSONArray().put(it.track.uri).put(it.track.name).put(it.track.artist)
                .put("/cover?u=" + Uri.encode(it.track.coverUrl.orEmpty())))
        }
        val code = "siapkan($data,$now)"
        if (code != sent) { sent = code; js(code) }
    }

    private var shape = "null"
    /** null = tegak. Ganti bentuk = kotak lama dibuang dan dibuat lagi untuk bentuk baru. */
    fun layout(json: String?) {
        val next = json ?: "null"
        if (next == shape) return
        shape = next
        sent = ""
        holding = false
        visible = false
        drawn = false
        js("mode($next)")
    }

    fun begin() {
        holding = true
        touchedAt = android.os.SystemClock.uptimeMillis()
        if (!visible) {
            prepare()
            if (items.isEmpty()) return
            visible = true
            web?.onResume()
            js("buka($playing)")
        } else js("tekan()")
    }

    private var style = ""
    fun style(json: String) { if (json != style) { style = json; js("gaya($json)") } }
    fun sync(progress: Float) {
        val level = com.shashwat.stopify.player.AudioLevels.current()
        val idle = if (playing) 0.25f else 0f
        js("sinkron(${DiscClock.spin},${DiscClock.time},$progress,${level?.get(0) ?: idle},${level?.get(1) ?: idle},${level?.get(2) ?: idle})")
    }

    fun dragTo(px: Float) = js("geser($px)")
    fun tap(x: Float, y: Float) {
        touchedAt = android.os.SystemClock.uptimeMillis()
        js("ketuk($x,$y)")
    }
    fun close() {
        if (!drawn) { visible = false; pending.removeAll { it.startsWith("buka(") || it == "tekan()" } } // HTML belum tampil: kembali ke piringan asli
        js("tutup()")
    }

    /** Pemutar ditutup: WebView tetap disimpan di memori. */
    fun park() {
        holding = false
        visible = false
        drawn = false
        js("hidup=false")
    }

    fun release(speed: Float) {
        holding = false
        touchedAt = android.os.SystemClock.uptimeMillis()
        js("lepas($speed)")
    }

    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface fun ready() { main.post { drawn = visible } }
    @JavascriptInterface fun play(i: Int) { main.post { items.getOrNull(i)?.let(onPlay) } }
    @JavascriptInterface fun closed() { main.post { visible = false; drawn = false; web?.onPause() } }
}

private fun response(type: String, bytes: ByteArray) = WebResourceResponse(type, null, ByteArrayInputStream(bytes))

private fun serve(context: Context, state: ShelfState, url: Uri): WebResourceResponse? = runCatching {
    when (url.path) {
        "/index.html" -> response("text/html", context.assets.open("shelf/index.html").use { it.readBytes() })
        "/three.min.js" -> response("application/javascript", context.assets.open("shelf/three.min.js").use { it.readBytes() })
        "/outfit.ttf" -> response("font/ttf", context.resources.openRawResource(R.font.outfit).use { it.readBytes() })
        "/cover" -> {
            response("image/jpeg", cachedCover(context, url.getQueryParameter("u")!!))
        }
        else -> null
    }
}.getOrElse { response("text/plain", ByteArray(0)) }

/** Cover kecil disimpan di cache aplikasi (maks 300), jadi tidak diunduh lagi. */
private fun cachedCover(context: Context, cover: String): ByteArray {
    val dir = File(context.cacheDir, "shelf").apply { mkdirs() }
    val name = MessageDigest.getInstance("MD5").digest(cover.toByteArray()).joinToString("") { "%02x".format(it) }
    val file = File(dir, name)
    if (file.length() > 0) return file.readBytes()
    val stream = if (cover.startsWith("http")) URL(cover).openConnection().apply { connectTimeout = 4000; readTimeout = 4000 }.getInputStream()
    else context.contentResolver.openInputStream(Uri.parse(cover))!!
    val small = shrink(stream.use { it.readBytes() })
    runCatching {
        val part = File.createTempFile(name, ".part", dir)
        part.writeBytes(small)
        part.renameTo(file)
        val all = dir.listFiles().orEmpty()
        if (all.size > 300) all.sortedBy { it.lastModified() }.take(all.size - 300).forEach { it.delete() }
    }
    return small
}

/** Cover diperkecil dulu supaya cepat digambar. */
private fun shrink(bytes: ByteArray): ByteArray {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= 400) sample *= 2
    if (sample == 1) return bytes
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return bytes
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}

/** Sudut dan waktu piringan asli, supaya piringan 3D mulai dari posisi yang sama. */
internal object DiscClock {
    @Volatile var spin = 0f
    @Volatile var time = 0f
}

/** Satu rak untuk seluruh aplikasi, tetap hidup walau pemutar ditutup. */
internal val coverShelf = ShelfState()

private fun createShelfWeb(context: Context, state: ShelfState): WebView =
    object : WebView(context) {
                override fun dispatchTouchEvent(event: MotionEvent?) = false
            }.apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.setSupportZoom(false)
                addJavascriptInterface(state, "Android")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                        if (request.url.host == "shelf.local") serve(context, state, request.url) else null
                    override fun onPageFinished(view: WebView, url: String) = state.pageLoaded()
                }
                state.web = this
                loadUrl("https://shelf.local/index.html")
            }

/** Dipanggil saat aplikasi dibuka: halaman dan mesin 3D siap sebelum pemutar dibuka. */
internal fun warmCoverShelf(context: Context) {
    if (coverShelf.web == null) createShelfWeb(context.applicationContext, coverShelf)
}

/** Lapisan gambar saja; sentuhan ditangani Compose supaya bisa digeser dari mana saja. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun CoverShelfView(state: ShelfState) {
    // aplikasi ditinggal = rak ditutup, jadi saat dibuka lagi langsung tampilan normal
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(state, owner) {
        val watcher = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) { state.park(); state.web?.onPause() }
        }
        owner.lifecycle.addObserver(watcher)
        onDispose { owner.lifecycle.removeObserver(watcher); state.park() }
    }
    // tidak disentuh 4 detik = kembali ke tampilan normal
    LaunchedEffect(state.visible) {
        while (state.visible) {
            kotlinx.coroutines.delay(500)
            if (!state.holding && android.os.SystemClock.uptimeMillis() - state.touchedAt > 4000) state.close()
        }
    }
    if (state.visible) BackHandler { state.close() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { activity ->
            val context = activity.applicationContext
            state.web?.also { (it.parent as? ViewGroup)?.removeView(it) } ?: createShelfWeb(context, state)
        },
        update = { it.alpha = if (state.drawn) 1f else 0f }
    )
}

/** Area ketuk di atas rak; koordinat diubah ke ukuran desain HTML (lebar 360). */
@Composable
internal fun CoverShelfTaps(state: ShelfState) {
    if (!state.visible) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val height = with(LocalDensity.current) { (constraints.maxWidth * 340f / 360f).toDp() }
        Box(Modifier.fillMaxWidth().height(height).pointerInput(Unit) {
            detectTapGestures { state.tap(it.x * 360f / size.width, it.y * 360f / size.width) }
        })
    }
}
