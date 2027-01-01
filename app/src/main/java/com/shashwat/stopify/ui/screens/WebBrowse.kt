package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Kotak "Browse all" diambil dari halaman cari web Spotify (akun yang sama), lalu disimpan. */
object WebBrowse {
    data class Tile(val name: String, val path: String, val color: Int, val image: String)

    var tiles by mutableStateOf<List<Tile>>(emptyList())
        private set

    /** Diisi Library: membuka halaman web kotak yang diketuk. */
    var open: (String) -> Unit = {}

    private var loaded = false
    private var busy = false

    private fun parse(text: String): List<Tile> = runCatching {
        val array = JSONArray(text)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val rgb = Regex("\\d+").findAll(o.optString("color")).map { it.value.toInt() }.take(3).toList()
            val color = if (rgb.size == 3) android.graphics.Color.rgb(rgb[0], rgb[1], rgb[2]) else 0xFF333333.toInt()
            Tile(o.getString("name"), o.getString("path"), color, o.optString("image"))
        }
    }.getOrDefault(emptyList())

    private const val READ = """(function() {
        var out = [], seen = {};
        document.querySelectorAll('a[href*="/genre/"]').forEach(function(a) {
            var path = a.getAttribute('href').replace(/^https?:\/\/[^\/]+/, '').replace(/^\//, '').split('?')[0];
            var name = (a.innerText || a.getAttribute('aria-label') || '').trim().replace(/\s+/g, ' ');
            if (!path || !name || seen[path]) return;
            var color = '', nodes = [a].concat(Array.prototype.slice.call(a.querySelectorAll('*')), [a.parentElement]);
            for (var i = 0; i < nodes.length && !color; i++) {
                var c = getComputedStyle(nodes[i]).backgroundColor;
                if (c && c !== 'transparent' && !/, 0\)$/.test(c)) color = c;
            }
            var img = a.querySelector('img');
            seen[path] = 1;
            out.push({ name: name, path: path, color: color, image: img ? img.src : '' });
        });
        return JSON.stringify(out);
    })()"""

    /** Sekali per sesi aplikasi; selama menunggu, daftar tersimpan dipakai. */
    @SuppressLint("SetJavaScriptEnabled")
    fun load(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("web_browse", Context.MODE_PRIVATE)
        if (tiles.isEmpty()) tiles = parse(prefs.getString("tiles", "[]").orEmpty())
        if (loaded || busy) return
        busy = true
        val web = runCatching { WebView(app) }.getOrNull() ?: run { busy = false; return }
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.userAgentString = web.settings.userAgentString
            .replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
            .let { if (it.contains("Mobile")) it else it.replace(" Safari/", " Mobile Safari/") }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = WebViewClient()
        // Tidak dipasang di layar, jadi ukurannya ditentukan sendiri.
        web.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
        )
        web.layout(0, 0, 1080, 2200)
        web.loadUrl("https://open.spotify.com/search")
        val main = Handler(Looper.getMainLooper())
        var tries = 0
        var last = 0
        fun finish() {
            busy = false
            web.destroy()
        }
        fun poll() {
            web.evaluateJavascript(READ) { raw ->
                val text = runCatching { JSONObject("{\"v\":$raw}").getString("v") }.getOrDefault("[]")
                val found = parse(text)
                // Ditunggu sampai jumlahnya tidak bertambah lagi.
                if (found.isNotEmpty() && found.size == last) {
                    tiles = found
                    loaded = true
                    prefs.edit().putString("tiles", text).apply()
                    finish()
                } else if (++tries > 20) finish()
                else {
                    last = found.size
                    main.postDelayed({ poll() }, 1000L)
                }
            }
        }
        main.postDelayed({ poll() }, 1500L)
    }
}
