package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.shashwat.stopify.data.PlaylistStore
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.YtDefault
import org.json.JSONArray

/** Tab YouTube Music: ketuk lagu atau putar playlist di web, diputar oleh pemutar aplikasi. */
object YtMusicLink {
    const val OWNER = "YT Music"
    private const val HOME = "https://music.youtube.com/"
    var onPlay: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> }

    /** Alamat halaman sekarang, untuk tombol back dan tombol simpan playlist. */
    var url by mutableStateOf(HOME)
        private set
    private var kept: DiscoveryHost? = null
    private var web: WebView? = null
    private var pending: String? = null
    private val main = Handler(Looper.getMainLooper())

    /** Lagu dari YouTube Music memakai video itu sendiri sebagai suaranya. */
    fun videoOf(track: SpotifyTrack): YtDefault.Saved? =
        if (track.uri.startsWith("youtube:track:")) YtDefault.Saved(track.uri.substringAfterLast(':'), track.name, track.artist)
        else null

    val playlistId: String?
        get() = android.net.Uri.parse(url).takeIf { it.path == "/playlist" }?.getQueryParameter("list")

    fun open(playlist: String) {
        val address = "${HOME}playlist?list=$playlist"
        web?.loadUrl(address) ?: run { pending = address }
    }

    fun canBack() = url.substringAfter("music.youtube.com").trim('/').isNotEmpty() && web?.canGoBack() == true
    fun back() { web?.goBack() }

    fun savePlaylist(context: Context) {
        val id = playlistId ?: return
        web?.evaluateJavascript(
            "(function(){var i=Array.prototype.filter.call(document.images,function(i){return i.offsetWidth>=120})[0];" +
                "var h=document.querySelector('ytmusic-responsive-header-renderer h1,ytmusic-detail-header-renderer h2,h1');" +
                "return JSON.stringify([h?h.textContent.trim():document.title,i?i.src:''])})()"
        ) { answer ->
            // Hasilnya string JSON di dalam string JSON.
            val pair = runCatching { JSONArray(JSONArray("[$answer]").getString(0)) }.getOrNull()
            val prefs = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)
            PlaylistStore.save(prefs, SpotifyPlaylistSummary(
                id, "youtube:playlist:$id", pair?.optString(0).orEmpty().ifBlank { "Playlist YouTube" },
                OWNER, pair?.optString(1).orEmpty().ifBlank { null }, 0))
            Toast.makeText(context, "Masuk ke playlist di Home", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    fun host(context: Context): DiscoveryHost {
        kept?.let { old ->
            if (old.context === context) {
                (old.parent as? android.view.ViewGroup)?.removeView(old)
                pending?.let { web?.loadUrl(it) }
                pending = null
                return old
            }
            old.removeAllViews()
            web?.destroy()
        }
        val view = WebView(context)
        com.shashwat.stopify.data.WifiGate.guard(view)
        view.setBackgroundColor(android.graphics.Color.BLACK)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.userAgentString = view.settings.userAgentString
            .replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        val host = DiscoveryHost(context, view)
        view.addJavascriptInterface(object {
            @JavascriptInterface fun play(json: String, start: Int) { main.post { handle(context, json, start) } }
            @JavascriptInterface fun swipe(free: Boolean) { main.post { host.free = free } }
        }, "StopifyYt")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, SCRIPT, setOf("https://music.youtube.com"))
        } else Toast.makeText(context, "Perbarui Android System WebView", Toast.LENGTH_LONG).show()
        view.webChromeClient = WebChromeClient()
        view.webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView?, address: String?, reload: Boolean) {
                address?.let { url = it }
            }
            override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?) =
                request?.url?.scheme !in listOf("https", "http")
        }
        view.loadUrl(pending ?: HOME)
        pending = null
        web = view
        kept = host
        return host
    }

    private fun handle(context: Context, json: String, start: Int) {
        val list = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val id = o.getString("id")
                SpotifyTrack(
                    id = "yt_$id", uri = "youtube:track:$id", name = o.getString("name"),
                    artist = o.optString("artist"), album = "",
                    coverUrl = o.optString("cover").ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
                    durationMs = o.optLong("duration")
                )
            }
        }.getOrDefault(emptyList())
        if (list.isEmpty()) Toast.makeText(context, "Daftar lagu tidak terbaca", Toast.LENGTH_SHORT).show()
        else onPlay(list, start.coerceIn(0, list.size - 1))
    }

    private val SCRIPT = """
        (function() {
            if (window.__stopify) return;
            window.__stopify = 1;
            // Pemutar web dibisukan dan dihentikan: suaranya dari aplikasi.
            HTMLMediaElement.prototype.play = function() {
                return Promise.reject(new DOMException('blocked', 'NotAllowedError'));
            };
            document.addEventListener('play', function(e) { e.target.muted = true; e.target.pause(); }, true);

            var touched = 0;
            document.addEventListener('click', function() { touched = Date.now(); }, true);
            document.addEventListener('touchstart', function(event) {
                var free = true;
                for (var e = event.target; e && e.nodeType === 1; e = e.parentElement) {
                    if (e.tagName === 'INPUT' || (e.scrollWidth > e.clientWidth + 8 &&
                        /auto|scroll/.test(getComputedStyle(e).overflowX))) { free = false; break; }
                }
                StopifyYt.swipe(free);
            }, { capture: true, passive: true });

            function text(t) {
                return t ? (t.runs ? t.runs.map(function(r) { return r.text; }).join('') : (t.simpleText || '')) : '';
            }
            function gather(node, out, depth) {
                if (!node || typeof node !== 'object' || depth > 30) return;
                var v = node.playlistPanelVideoRenderer;
                if (v && v.videoId) {
                    var thumbs = (v.thumbnail && v.thumbnail.thumbnails) || [];
                    var time = text(v.lengthText).split(':').reduce(function(a, x) { return a * 60 + (+x || 0); }, 0);
                    out.push({
                        id: v.videoId, name: text(v.title), selected: !!v.selected,
                        artist: text(v.longBylineText || v.shortBylineText).split(' • ')[0],
                        cover: thumbs.length ? thumbs[thumbs.length - 1].url : '', duration: time * 1000
                    });
                    return;
                }
                // "counterpart" = versi video dari lagu yang sama, tidak dihitung dua kali.
                for (var k in node) if (k !== 'counterpart') gather(node[k], out, depth + 1);
            }
            var last = '';
            function read(json) {
                // Hanya daftar yang diminta lewat ketukan, bukan yang dimuat web sendiri.
                if (Date.now() - touched > 8000) return;
                var out = [];
                gather(json, out, 0);
                if (!out.length) return;
                var now = json.currentVideoEndpoint && json.currentVideoEndpoint.watchEndpoint;
                var start = 0;
                for (var i = 0; i < out.length; i++) {
                    if (out[i].selected || (now && out[i].id === now.videoId)) { start = i; break; }
                }
                var key = out[start].id + out.length;
                if (key === last && Date.now() - touched > 1500) return;
                last = key;
                touched = 0;
                StopifyYt.play(JSON.stringify(out), start);
                // Halaman pemutar web ditutup, kembali ke daftar.
                setTimeout(function() { if (location.pathname === '/watch') history.back(); }, 600);
            }
            var oldFetch = window.fetch;
            window.fetch = function(input) {
                var url = String((input && input.url) || input);
                var result = oldFetch.apply(this, arguments);
                if (url.indexOf('/youtubei/v1/next') >= 0) {
                    result.then(function(r) { return r.clone().json(); }).then(read).catch(function() {});
                }
                return result;
            };
            var open = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url) {
                if (String(url).indexOf('/youtubei/v1/next') >= 0) this.addEventListener('load', function() {
                    try { read(this.responseType === 'json' ? this.response : JSON.parse(this.responseText)); } catch (e) {}
                });
                return open.apply(this, arguments);
            };
            var style = document.createElement('style');
            style.textContent = 'ytmusic-player-bar,ytmusic-mealbar-promo-renderer{display:none !important}';
            function add() { var p = document.head || document.documentElement; if (p) p.appendChild(style); }
            add();
            document.addEventListener('DOMContentLoaded', add);
        })();
    """.trimIndent()
}

@Composable
internal fun YtMusicTab(backEnabled: Boolean, onSwipe: (Float) -> Unit, onSwipeEnd: (Float) -> Unit) {
    androidx.activity.compose.BackHandler(enabled = backEnabled && YtMusicLink.canBack()) { YtMusicLink.back() }
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .statusBarsPadding().padding(top = LibraryTabsHeight)
            .navigationBarsPadding().padding(bottom = 84.dp)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { YtMusicLink.host(it) },
            update = { it.onSwipe = onSwipe; it.onSwipeEnd = onSwipeEnd }
        )
        if (YtMusicLink.playlistId != null) Button(
            onClick = { YtMusicLink.savePlaylist(context) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
        ) { Text("Simpan ke Home") }
    }
}
