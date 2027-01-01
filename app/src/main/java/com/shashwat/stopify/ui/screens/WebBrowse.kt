package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
            val hex = o.optString("hex")
            val color = if (hex.isNotEmpty()) runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(0xFF333333.toInt())
                else if (rgb.size == 3) android.graphics.Color.rgb(rgb[0], rgb[1], rgb[2]) else 0xFF333333.toInt()
            Tile(o.getString("name"), o.getString("path"), color, o.optString("image"))
        }
    }.getOrDefault(emptyList())

    /** Dipasang sebelum halaman jalan: kotak diambil dari data "browse" yang diterima web sendiri. */
    private const val HOOK = """(function() {
        var found = [], seen = {};
        function card(node, depth) {
            if (!node || typeof node !== 'object' || depth > 6) return null;
            if (node.cardRepresentation) return node.cardRepresentation;
            for (var k in node) { var c = card(node[k], depth + 1); if (c) return c; }
            return null;
        }
        function gather(node, depth) {
            if (!node || typeof node !== 'object' || depth > 16) return;
            var m = typeof node.uri === 'string' && node.uri.match(/^spotify:(page|section):([A-Za-z0-9]+)/);
            var c = m && card(node, 0);
            if (c) {
                var name = c.title && (c.title.transformedLabel || c.title.text);
                var path = (m[1] === 'page' ? 'genre/' : 'section/') + m[2];
                var sources = (c.artwork && c.artwork.sources) || [];
                if (name && !seen[path]) {
                    seen[path] = 1;
                    found.push({ name: name, path: path, image: sources.length ? sources[0].url : '',
                        hex: (c.backgroundColor && c.backgroundColor.hex) || '' });
                    window.__tiles = JSON.stringify(found);
                }
                return;
            }
            for (var k in node) gather(node[k], depth + 1);
        }
        var plain = window.fetch;
        window.fetch = function() {
            var result = plain.apply(this, arguments);
            result.then(function(r) { return r.clone().text(); }).then(function(t) {
                if (t.indexOf('cardRepresentation') >= 0) gather(JSON.parse(t), 0);
            }).catch(function() {});
            return result;
        };
    })()"""

    private const val READ = """(function() {
        if (window.__tiles) return window.__tiles;
        var out = [], seen = {};
        document.querySelectorAll('a[href*="/genre/"], a[href*="/section/"]').forEach(function(a) {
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
        if (loaded || busy || !com.shashwat.stopify.data.WifiGate.allowed) return
        busy = true
        val web = runCatching { WebView(app) }.getOrNull() ?: run { busy = false; return }
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.userAgentString = web.settings.userAgentString
            .replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
            .let { if (it.contains("Mobile")) it else it.replace(" Safari/", " Mobile Safari/") }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = WebViewClient()
        // Dipasang di belakang tampilan aplikasi: web yang tidak terpasang bisa tidak menggambar isinya.
        var host: Context = context
        while (host is android.content.ContextWrapper && host !is android.app.Activity) host = host.baseContext
        val root = (host as? android.app.Activity)?.findViewById<ViewGroup>(android.R.id.content)
        web.alpha = 0f
        web.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        web.isFocusable = false
        if (root != null) root.addView(web, 0, ViewGroup.LayoutParams(1080, 2200))
        else {
            web.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
            )
            web.layout(0, 0, 1080, 2200)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, HOOK, setOf("https://open.spotify.com"))
        }
        web.loadUrl("https://open.spotify.com/search")
        val main = Handler(Looper.getMainLooper())
        var tries = 0
        var last = 0
        fun finish() {
            busy = false
            com.shashwat.stopify.player.PlayLog.add("Browse all: ${if (loaded) "${tiles.size} kotak dari web" else "gagal dibaca dari web"}")
            (web.parent as? ViewGroup)?.removeView(web)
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
                } else if (++tries > 30) finish()
                else {
                    last = found.size
                    main.postDelayed({ poll() }, 1000L)
                }
            }
        }
        main.postDelayed({ poll() }, 1500L)
    }
}
