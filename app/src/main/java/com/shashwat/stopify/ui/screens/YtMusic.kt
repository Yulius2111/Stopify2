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

    /** Hanya membuat web kalau belum ada, jadi tab yang sedang tampil tidak ikut dilepas. */
    fun warm(context: Context) {
        if (kept == null && com.shashwat.stopify.data.WifiGate.allowed) host(context)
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
            /** Tinggi status bar + tab melayang (px CSS). */
            @JavascriptInterface fun top(): Int {
                val res = context.resources
                val id = res.getIdentifier("status_bar_height", "dimen", "android")
                val bar = if (id > 0) res.getDimensionPixelSize(id) else 0
                return (bar / res.displayMetrics.density).toInt() + LibraryTabsHeight.value.toInt()
            }
            /** Tinggi mini player + bilah navigasi HP (px CSS). */
            @JavascriptInterface fun bottom(): Int {
                val res = context.resources
                val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
                val bar = if (id > 0) res.getDimensionPixelSize(id) else 0
                return (bar / res.displayMetrics.density).toInt() + 84
            }
            @JavascriptInterface fun play(json: String, start: Int) { main.post { handle(context, json, start) } }
            @JavascriptInterface fun say(text: String) { main.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() } }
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
            override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest?) =
                DiscoveryHost.tracker(request)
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
                        id: v.videoId, name: text(v.title),
                        artist: text(v.longBylineText || v.shortBylineText).split(' • ')[0],
                        cover: thumbs.length ? thumbs[thumbs.length - 1].url : '', duration: time * 1000
                    });
                    return;
                }
                // "counterpart" = versi video dari lagu yang sama, tidak dihitung dua kali.
                for (var k in node) if (k !== 'counterpart') gather(node[k], out, depth + 1);
            }

            // Antrean diminta sendiri, tidak menunggu pemutar web.
            var last = '', lastAt = 0;
            function load(w, title) {
                var key = (w.videoId || '') + '|' + (w.playlistId || '');
                var id = w.videoId || w.playlistId;
                if (id === last && Date.now() - lastAt < 1500) return;
                last = id; lastAt = Date.now();
                StopifyYt.say('Memuat lagu…');
                function single(why) {
                    if (!w.videoId) return StopifyYt.say('YT Music gagal: ' + why);
                    StopifyYt.play(JSON.stringify([{ id: w.videoId, name: title || document.title }]), 0);
                }
                var body = { context: window.ytcfg && window.ytcfg.get('INNERTUBE_CONTEXT'), isAudioOnly: true };
                if (w.videoId) body.videoId = w.videoId;
                body.playlistId = w.playlistId || ('RDAMVM' + w.videoId);
                if (w.params) body.params = w.params;
                signed().then(function(headers) {
                    return window.fetch('/youtubei/v1/next?prettyPrint=false', {
                        method: 'POST', credentials: 'same-origin', headers: headers, body: JSON.stringify(body)
                    });
                }).then(function(r) {
                    if (!r.ok) throw new Error('HTTP ' + r.status);
                    return r.json();
                }).then(function(json) {
                    var out = [];
                    gather(json, out, 0);
                    if (!out.length) return single('daftar kosong ' + key);
                    var start = 0;
                    for (var i = 0; i < out.length; i++) if (out[i].id === w.videoId) { start = i; break; }
                    StopifyYt.play(JSON.stringify(out), start);
                }).catch(function(e) { single(String(e)); });
            }

            function watch(node, depth) {
                if (!node || typeof node !== 'object' || depth > 8) return null;
                if (node.watchEndpoint && node.watchEndpoint.videoId) return node.watchEndpoint;
                if (node.watchPlaylistEndpoint) return node.watchPlaylistEndpoint;
                for (var k in node) {
                    if (k === 'menu') continue;
                    var found = watch(node[k], depth + 1);
                    if (found) return found;
                }
                return null;
            }
            // Cadangan tanpa data elemen: judul -> alamat lagu, dari data yang diterima halaman.
            var index = {};
            function remember(node, depth) {
                if (!node || typeof node !== 'object' || depth > 30) return;
                var r = node.musicResponsiveListItemRenderer || node.musicTwoRowItemRenderer;
                if (r) {
                    var col = r.flexColumns && r.flexColumns[0].musicResponsiveListItemFlexColumnRenderer;
                    var name = text(col ? col.text : r.title);
                    var w = watch(r.flexColumns ? r : r.navigationEndpoint, 0);
                    var sub = r.flexColumns && r.flexColumns[1] ?
                        text(r.flexColumns[1].musicResponsiveListItemFlexColumnRenderer.text) : text(r.subtitle);
                    // Judul kembar disimpan semua, dibedakan lewat baris keterangannya.
                    if (name && w) (Object.prototype.hasOwnProperty.call(index, name) ? index[name] : (index[name] = []))
                        .push({ w: w, sub: sub });
                    return;
                }
                for (var k in node) remember(node[k], depth + 1);
            }
            var seeded = false;
            function seed() {
                if (seeded) return;
                var first = window.ytcfg && window.ytcfg.get('YTMUSIC_INITIAL_DATA');
                if (!first) return;
                seeded = true;
                first.forEach(function(x) { try { remember(JSON.parse(x.data), 0); } catch (e) {} });
            }
            // Dibiarkan menggantung (tidak dikirim, tidak dijawab) supaya web tidak menampilkan error.
            function media(url) { return /\/youtubei\/v1\/player(\?|$)|\/videoplayback\?/.test(url); }
            var open = XMLHttpRequest.prototype.open, send = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
                this.__media = media(String(url));
                return open.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function() {
                if (!this.__media) return send.apply(this, arguments);
            };
            var plain = window.fetch;
            window.fetch = function(input) {
                var url = String((input && input.url) || input);
                if (media(url)) return new Promise(function() {});
                var result = plain.apply(this, arguments);
                if (/youtubei\/v1\/(browse|search)\?/.test(url)) {
                    result.then(function(r) { return r.clone().json(); })
                        .then(function(j) { setTimeout(function() { remember(j, 0); }, 0); }).catch(function() {});
                }
                return result;
            };
            function byText(el) {
                seed();
                for (var i = 0; el && el !== document.body && i < 6; i++, el = el.parentElement) {
                    var found = (el.innerText || '').split('\n').map(function(x) { return x.trim(); })
                        .filter(function(x) { return Object.prototype.hasOwnProperty.call(index, x); });
                    if (found.length) {
                        if (found.length > 1) return null;
                        var all = index[found[0]];
                        var same = all.filter(function(x) { return x.sub && el.innerText.indexOf(x.sub) >= 0; });
                        return { name: found[0], w: (same[0] || all[0]).w };
                    }
                }
                return null;
            }

            // Permintaan atas nama akun yang login perlu tanda tangan dari cookie.
            function signed() {
                var m = document.cookie.match(/(?:^|; )(?:SAPISID|__Secure-3PAPISID)=([^;]+)/);
                var headers = { 'content-type': 'application/json' };
                if (!m || !window.crypto || !window.crypto.subtle) return Promise.resolve(headers);
                var time = Math.floor(Date.now() / 1000);
                var raw = new TextEncoder().encode(time + ' ' + m[1] + ' ' + location.origin);
                return window.crypto.subtle.digest('SHA-1', raw).then(function(hash) {
                    var hex = Array.prototype.map.call(new Uint8Array(hash), function(b) {
                        return (b < 16 ? '0' : '') + b.toString(16); }).join('');
                    headers.authorization = 'SAPISIDHASH ' + time + '_' + hex;
                    headers['x-goog-authuser'] = String(window.ytcfg.get('SESSION_INDEX') || 0);
                    return headers;
                });
            }

            // Ketukan lagu atau tombol play: dibaca dari data elemennya.
            window.addEventListener('click', function(event) {
                var el = event.target;
                if (!el || !el.closest || el.closest('ytmusic-menu-renderer,ytmusic-menu-popup-renderer')) return;
                var play = !!el.closest('ytmusic-play-button-renderer,ytmusic-item-thumbnail-overlay-renderer');
                // Tautan artis atau album tetap dibuka web.
                var link = el.closest('a[href]');
                if (!play && link && !/watch/.test(link.getAttribute('href'))) return;
                for (var e = el, i = 0; e && e !== document.body && i < 10; i++, e = e.parentElement) {
                    var d = e.data;
                    if (!d) continue;
                    var row = e.tagName === 'YTMUSIC-RESPONSIVE-LIST-ITEM-RENDERER';
                    var card = e.tagName === 'YTMUSIC-TWO-ROW-ITEM-RENDERER';
                    var w = watch(row ? d : (card && !play ? d.navigationEndpoint :
                        [d.playNavigationEndpoint, d.navigationEndpoint, d.command, d.content, card ? d.thumbnailOverlay : null]), 0);
                    if (w) {
                        event.preventDefault();
                        event.stopImmediatePropagation();
                        var title = d.flexColumns && d.flexColumns[0].musicResponsiveListItemFlexColumnRenderer;
                        load(w, text(title ? title.text : d.title));
                        return;
                    }
                    if (row || card) break;
                }
                var hit = byText(el);
                if (hit) {
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    load(hit.w, hit.name);
                }
            }, true);
            // Cadangan: kalau web tetap membuka halaman pemutarnya, ambil ID dari alamatnya.
            setInterval(function() {
                if (location.pathname !== '/watch') return;
                var q = new URLSearchParams(location.search);
                if (q.get('v') || q.get('list')) load({ videoId: q.get('v'), playlistId: q.get('list') }, '');
                if (history.length > 1) history.back(); else location.replace('/');
            }, 400);
            var style = document.createElement('style');
            style.textContent = 'ytmusic-player-bar,ytmusic-player-page,#movie_player,video,[slot="player-bar"],' +
                '#player-bar-background,#player-page,tp-yt-paper-tooltip,yt-bubble-hint-renderer,' +
                'ytmusic-mealbar-promo-renderer{display:none !important}' +
                'a,button,ytmusic-two-row-item-renderer,ytmusic-responsive-list-item-renderer{touch-action:manipulation}' +
                'ytmusic-two-row-item-renderer:active,ytmusic-responsive-list-item-renderer:active{opacity:.6}';
            // Pemutar bawaan web disembunyikan begitu muncul: halaman hanya untuk menjelajah.
            // Ringan: hanya memeriksa anak langsung layout dan wadah pop-up, bukan seluruh halaman.
            function clean() {
                var layout = document.querySelector('ytmusic-app-layout');
                if (layout) {
                    ['player-page-open', 'player-visible', 'show-fullscreen-controls'].forEach(function(a) {
                        if (layout.hasAttribute(a)) layout.removeAttribute(a);
                    });
                    Array.prototype.forEach.call(layout.children, function(e) {
                        if (/player|miniplayer/i.test(e.tagName) && e.style.display !== 'none')
                            e.style.setProperty('display', 'none', 'important');
                    });
                }
                var popup = document.querySelector('ytmusic-popup-container');
                if (popup) Array.prototype.forEach.call(popup.children, function(e) {
                    if (/^(start playback|mulai pemutaran)$/i.test(e.textContent.trim()))
                        e.style.setProperty('display', 'none', 'important');
                });
            }
            setInterval(clean, 700);

            // Halaman sampai ke atas layar, lewat di belakang tab aplikasi. Baris logo dan cari
            // ikut naik bersama isi lalu hilang; muncul lagi saat digulir mentok ke atas.
            var gap = StopifyYt.top();
            style.textContent += 'ytmusic-app-layout{display:block !important;margin-top:' + gap + 'px !important}' +
                'ytmusic-nav-bar{top:' + gap + 'px !important;background:transparent !important;' +
                'border:0 !important;box-shadow:none !important}' +
                '#nav-bar-background,#nav-bar-divider{display:none !important}';
            // Isi terakhir dan menu bawah tidak tertutup mini player.
            var low = StopifyYt.bottom();
            style.textContent += 'ytmusic-app-layout{padding-bottom:' + low + 'px !important}' +
                'ytmusic-menu-popup-renderer{padding-bottom:' + low + 'px !important}';
            var scroller = null, page = '';
            function follow() {
                var bar = document.querySelector('ytmusic-nav-bar');
                if (!bar) return;
                if (page !== location.href) { page = location.href; scroller = null; }
                var y = scroller && scroller.isConnected ? scroller.scrollTop : window.scrollY;
                var away = Math.max(0, Math.min(y, gap + bar.offsetHeight));
                var move = 'translateY(' + -away + 'px)';
                if (bar.style.transform !== move) bar.style.transform = move;
            }
            document.addEventListener('scroll', function(e) {
                var t = e.target;
                if (t === document) scroller = null;
                // Hanya gulungan halaman; daftar kecil atau geser samping diabaikan.
                else if (t.scrollHeight > t.clientHeight + 8 && t.clientHeight > window.innerHeight * 0.6) scroller = t;
                else return;
                follow();
            }, { capture: true, passive: true });
            setInterval(follow, 500);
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
    // Web sampai ke dasar layar, lewat di belakang mini player; ruang bawahnya diberi di dalam halaman.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { YtMusicLink.host(it) },
            update = { it.onSwipe = onSwipe; it.onSwipeEnd = onSwipeEnd }
        )
        if (YtMusicLink.playlistId != null) Button(
            onClick = { YtMusicLink.savePlaylist(context) },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 84.dp).padding(12.dp)
        ) { Text("Simpan ke Home") }
    }
}
