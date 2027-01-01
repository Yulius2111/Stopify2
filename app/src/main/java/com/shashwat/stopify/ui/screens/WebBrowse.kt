package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONTokener

/**
 * "Browse all": kotaknya digambar aplikasi dari cache, jadi langsung tampil.
 * Web Spotify dimuat tersembunyi hanya untuk memeriksa apakah ada yang berubah.
 */
object WebBrowse {
    private const val SEARCH = "https://open.spotify.com/search"
    private const val CACHE = "browse_tiles_json"

    /** Diisi Library: membuka halaman web kotak yang diketuk (di Discovery). */
    var open: (String) -> Unit = {}

    private var kept: WebView? = null

    private data class Tile(val path: String, val title: String, val image: String, val color: Int)

    /** Membaca kotak dari halaman yang sudah dirender; kotak cari tidak ikut diambil. */
    private const val READ = """(function() {
        var out = [], seen = {};
        var links = document.querySelectorAll('a[href]');
        for (var i = 0; i < links.length; i++) {
            var a = links[i];
            var m = (a.getAttribute('href') || '').match(/^\/(?:intl-[a-z]+\/)?((?:genre|section|concerts)(?:\/[^?#]*)?)/);
            if (!m || seen[m[1]]) continue;
            var card = a.querySelector('[data-testid^="browse-card-"]');
            var img = a.querySelector('img') || (a.parentElement && a.parentElement.querySelector('img'));
            var title = ((card && card.textContent) || a.innerText || a.getAttribute('title') || '').trim().split('\n')[0];
            var nodes = [a].concat(Array.prototype.slice.call(a.querySelectorAll('*')), [a.parentElement]);
            var rgb = null;
            for (var n = 0; n < nodes.length && !rgb; n++) {
                var c = nodes[n] && getComputedStyle(nodes[n]).backgroundColor.match(/[\d.]+/g);
                if (c && (c.length < 4 || +c[3] > 0)) rgb = c;
            }
            if (!title || !img || !/^https:/.test(img.src) || !rgb) continue;
            seen[m[1]] = 1;
            out.push([m[1], title, img.src, +rgb[0], +rgb[1], +rgb[2]]);
        }
        return JSON.stringify(out);
    })()"""

    private fun parse(json: String): List<Tile> = runCatching {
        val all = JSONArray(json)
        (0 until all.length()).map {
            val t = all.getJSONArray(it)
            Tile(t.getString(0), t.getString(1), t.getString(2),
                android.graphics.Color.rgb(t.getInt(3), t.getInt(4), t.getInt(5)))
        }
    }.getOrDefault(emptyList())

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context): WebView {
        val web = WebView(context)
        com.shashwat.stopify.data.WifiGate.guard(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        val ua = web.settings.userAgentString
            .replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
        web.settings.userAgentString = if (ua.contains("Mobile")) ua else ua.replace(" Safari/", " Mobile Safari/")
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?) =
                DiscoveryHost.tracker(request)
        }
        // Pemutar web dimatikan, sama seperti Discovery.
        SpotifyLink.attach(web)
        web.loadUrl(SEARCH)
        return web
    }

    /** [fallback] dipakai hanya kalau cache dan rekaman awal tidak terbaca. */
    @Composable
    fun View(modifier: Modifier, fallback: @Composable () -> Unit) {
        val context = LocalContext.current
        val prefs = remember { context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE) }
        // Belum ada cache: pakai rekaman halaman yang ikut dibawa aplikasi.
        var saved by remember {
            mutableStateOf(prefs.getString(CACHE, null) ?: runCatching {
                context.assets.open("browse_initial.json").bufferedReader().use { it.readText() }
            }.getOrDefault(""))
        }
        val tiles = remember(saved) { parse(saved) }
        val web = remember(context) {
            val old = kept
            if (old != null && old.context === context) {
                old.onResume()
                old.reload()
                old
            } else {
                old?.destroy()
                create(context).also { kept = it }
            }
        }
        DisposableEffect(web) { onDispose { web.onPause() } }

        // Periksa tiap dibuka (paling lama 20 detik); cache diganti hanya kalau isinya beda.
        LaunchedEffect(web) {
            var last = ""
            var same = 0
            for (i in 0 until 40) {
                delay(500)
                web.evaluateJavascript(READ) { result ->
                    val found = runCatching { JSONTokener(result).nextValue() as String }.getOrDefault("")
                    same = if (found == last) same + 1 else 0
                    last = found
                }
                // Tunggu isinya tenang 1,5 detik supaya halaman setengah jadi tidak tersimpan.
                // Halaman yang baru terisi sebagian tidak boleh menimpa daftar lengkap.
                if (same >= 3 && parse(last).size >= maxOf(6, tiles.size / 2)) {
                    if (last != saved) {
                        saved = last
                        prefs.edit().putString(CACHE, last).apply()
                    }
                    break
                }
            }
        }

        // Saat Search dibuka, kotaknya memudar masuk.
        val appear = remember { Animatable(0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, tween(350)) }

        Box(modifier) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.alpha = 0f
                    web
                }
            )
            Crossfade(tiles.isEmpty(), animationSpec = tween(350), label = "browse") { empty ->
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = appear.value }.background(MaterialTheme.colorScheme.background)) {
                    if (empty) fallback() else Grid(tiles)
                }
            }
        }
    }

    @Composable
    private fun Grid(tiles: List<Tile>) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 180.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Browse all", style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground)
            }
            items(tiles, key = { it.path }) { tile ->
                // Hanya kotak yang isinya berubah yang memudar.
                Crossfade(tile, animationSpec = tween(350), label = "tile") { t ->
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1.7f).clip(RoundedCornerShape(8.dp))
                            .background(Color(t.color)).clickable { open(t.path) }
                    ) {
                        AsyncImage(
                            // Gambar memudar masuk begitu selesai dimuat.
                            model = ImageRequest.Builder(LocalContext.current).data(t.image).crossfade(350).build(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .offset(x = 14.dp, y = 6.dp).rotate(25f)
                                .size(68.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Text(t.title, style = MaterialTheme.typography.titleMedium, color = Color.White,
                            maxLines = 2, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }
    }
}
