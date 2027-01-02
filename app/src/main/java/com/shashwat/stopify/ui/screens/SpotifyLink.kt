package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.shashwat.stopify.data.PlaylistStore
import com.shashwat.stopify.data.SpotifyPlaylistSummary
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Menyambungkan tombol play dan love di web player Spotify ke pemutar aplikasi. */
object SpotifyLink {
    var client: SpotifyWebClient? = null
    var onPlay: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> }
    var onLike: (SpotifyTrack, Boolean) -> Unit = { _, _ -> }
    var isLiked: (SpotifyTrack) -> Boolean = { false }
    var onPlayContext: (List<SpotifyTrack>, Int, Boolean) -> Unit = { _, _, _ -> }
    /** Menutup halaman web setelah lagu pindah ke pemutar aplikasi. */
    var close: () -> Unit = {}
    var openAlbum: (String) -> Unit = {}
    private var albumAt = 0L

    /** Cadangan bila kartu album bukan tautan biasa: buka layar aplikasi, web mundur lagi. */
    fun albumVisited(web: WebView, url: String?) {
        if (web.parent !is DiscoveryHost || !web.canGoBack()) return
        val path = android.net.Uri.parse(url ?: return).path.orEmpty()
        val id = Regex("/album/([A-Za-z0-9]+)/?$").find(path)?.groupValues?.get(1) ?: return
        val now = System.currentTimeMillis()
        if (now - albumAt < 1_500L) return
        albumAt = now
        openAlbum("spotify:album:$id")
        web.goBack()
    }

    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val known = mutableMapOf<String, SpotifyTrack>()
    private var lastPlay = ""
    private var lastPlayAt = 0L

    @SuppressLint("JavascriptInterface")
    fun attach(web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        web.addJavascriptInterface(object {
            /** Tinggi status bar + tab (px CSS); 0 di luar tab Discovery. */
            /** Keterangan singkat saat kotak diketuk, untuk memastikan versi dan yang terbaca. */
            @JavascriptInterface
            fun note(text: String) {
                // toast dimatikan
            }

            @JavascriptInterface
            fun top(): Int {
                if (web.parent !is DiscoveryHost) return 0
                val res = web.resources
                val id = res.getIdentifier("status_bar_height", "dimen", "android")
                val bar = if (id > 0) res.getDimensionPixelSize(id) else 0
                return (bar / res.displayMetrics.density).toInt() + LibraryTabsHeight.value.toInt()
            }

            /** Tinggi mini player + bilah navigasi HP (px CSS); 0 di luar tab Discovery. */
            @JavascriptInterface
            fun bottom(): Int {
                if (web.parent !is DiscoveryHost) return 0
                val res = web.resources
                val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
                val bar = if (id > 0) res.getDimensionPixelSize(id) else 0
                return (bar / res.displayMetrics.density).toInt() + 84 + DiscoveryHost.NAV
            }

            @JavascriptInterface
            fun play(context: String, track: String, index: Int, page: String) {
                main.post { handlePlay(web, context, track, index, page) }
            }

            @JavascriptInterface
            fun shuffle(context: String, page: String) {
                main.post { handleShuffle(web, context, page) }
            }

            @JavascriptInterface
            fun album(uri: String, name: String, cover: String) {
                main.post {
                    com.shashwat.stopify.data.AlbumCache.preview[uri] = name to cover
                    openAlbum(uri)
                }
            }

            @JavascriptInterface
            fun like(uri: String, liked: Boolean) {
                main.post { handleLike(uri, liked) }
            }

            /** Add playlist: link, judul, cover, dan daftar yang tampil. */
            @JavascriptInterface
            fun keep(uri: String, name: String, cover: String, on: Boolean, page: String) {
                main.post { keepPlaylist(web.context, uri, name, cover, on, page) }
            }

            @JavascriptInterface
            fun kept(uri: String): Boolean = com.shashwat.stopify.data.DiscoveryCache.find(
                web.context.getSharedPreferences("stopify_prefs", android.content.Context.MODE_PRIVATE), uri) != null

            @JavascriptInterface
            fun swipe(free: Boolean) {
                main.post { (web.parent as? DiscoveryHost)?.free = free }
            }

            @JavascriptInterface
            fun reload() {
                main.post { (web.parent as? DiscoveryHost)?.reload() ?: web.reload() }
            }

            @JavascriptInterface
            fun ready() {
                main.post { (web.parent as? DiscoveryHost)?.uncover() }
            }
        }, "StopifyLink")
        WebViewCompat.addDocumentStartJavaScript(web, SCRIPT, setOf("https://open.spotify.com"))
    }

    private fun keepPlaylist(context: android.content.Context, uri: String, name: String, cover: String, on: Boolean, page: String) {
        if (!uri.startsWith("spotify:playlist:") && !uri.startsWith("spotify:artist:")) return
        val prefs = context.getSharedPreferences("stopify_prefs", android.content.Context.MODE_PRIVATE)
        val id = uri.substringAfterLast(':')
        val mine = com.shashwat.stopify.data.DiscoveryCache.find(prefs, uri) != null
        if (on == mine) return
        if (on) {
            val playlist = SpotifyPlaylistSummary(id, uri, name.ifBlank { "Playlist" },
                PlaylistStore.DISCOVERY, cover.ifBlank { null }, 0)
            PlaylistStore.save(prefs, playlist)
            val client = client
            if (client != null) scope.launch {
                com.shashwat.stopify.data.DiscoveryCache.tracks(client, prefs, playlist, fromPage(page))
            }
        } else {
            PlaylistStore.hide(prefs, id)
            com.shashwat.stopify.data.DiscoveryCache.delete(id)
        }
        Toast.makeText(context, if (on) "Masuk ke playlist di Home" else "Dihapus dari playlist di Home",
            Toast.LENGTH_SHORT).show()
    }

    private fun handlePlay(web: WebView, context: String, track: String, index: Int, page: String) {
        val client = client ?: return
        val id = "$context|$track|$index"
        val now = System.currentTimeMillis()
        if (id == lastPlay && now - lastPlayAt < 3_000L) return
        lastPlay = id
        lastPlayAt = now
        scope.launch {
            // Urutan mengikuti daftar Spotify apa adanya, tidak diacak.
            var list = when {
                context.contains(":playlist:") || context.contains("collection") ->
                    client.fetchPlaylistTracks(context).getOrDefault(emptyList())
                context.contains(":album:") -> client.fetchAlbumTracks(context).getOrDefault(emptyList())
                context.contains(":artist:") -> client.fetchArtistTopTracks(context).getOrDefault(emptyList())
                else -> emptyList()
            }
            // Gagal atau lagunya tidak ada: pakai daftar yang sudah tampil di halaman web.
            if (list.isEmpty() || (track.isNotEmpty() && list.none { it.uri == track })) {
                val shown = fromPage(page)
                if (shown.isNotEmpty() && (track.isEmpty() || shown.any { it.uri == track })) list = shown
            }
            var start = list.indexOfFirst { it.uri == track }
            if (start < 0 && track.isEmpty()) start = index.coerceAtLeast(0)
            if (start < 0 || start >= list.size) {
                val uri = track.ifEmpty { context }
                val single = if (uri.contains(":track:")) find(uri) else null
                list = listOfNotNull(single)
                start = 0
            }
            if (list.isEmpty()) {
                Toast.makeText(web.context, "Daftar lagu tidak bisa diambil", Toast.LENGTH_SHORT).show()
                return@launch
            }
            list.forEach { known[it.uri] = it }
            onPlay(list, start)
            close()
        }
    }

    /** Tombol shuffle di samping play: hanya lagu dari halaman ini, diacak. */
    private fun handleShuffle(web: WebView, context: String, page: String) {
        val client = client ?: return
        val id = "shuffle|$context"
        val now = System.currentTimeMillis()
        if (id == lastPlay && now - lastPlayAt < 1_500L) return
        lastPlay = id
        lastPlayAt = now
        scope.launch {
            var list = when {
                context.contains(":playlist:") || context.contains("collection") ->
                    client.fetchPlaylistTracks(context).getOrDefault(emptyList())
                context.contains(":album:") -> client.fetchAlbumTracks(context).getOrDefault(emptyList())
                context.contains(":artist:") -> client.fetchArtistTopTracks(context).getOrDefault(emptyList())
                else -> emptyList()
            }
            if (list.isEmpty()) list = fromPage(page)
            if (list.none { it.isPlayable }) {
                Toast.makeText(web.context, "Daftar lagu tidak bisa diambil", Toast.LENGTH_SHORT).show()
                return@launch
            }
            list.forEach { known[it.uri] = it }
            onPlayContext(list, 0, true)
            close()
        }
    }

    private fun fromPage(page: String): List<SpotifyTrack> = runCatching {
        val array = org.json.JSONArray(page)
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val uri = item.getString("uri")
            SpotifyTrack(
                id = uri.substringAfterLast(':'), uri = uri, name = item.getString("name"),
                artist = item.optString("artist"), album = item.optString("album"),
                coverUrl = item.optString("cover").ifEmpty { null },
                durationMs = item.optLong("duration")
            )
        }
    }.getOrDefault(emptyList())

    private fun handleLike(uri: String, liked: Boolean) {
        scope.launch { find(uri)?.let { onLike(it, liked) } }
    }

    private suspend fun find(uri: String): SpotifyTrack? {
        known[uri]?.let { return it }
        val client = client ?: return null
        val token = client.getAccessToken().getOrNull() ?: return null
        val id = uri.substringAfterLast(':')
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL("https://api.spotify.com/v1/tracks/$id").openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                conn.disconnect()
                val artists = json.getJSONArray("artists")
                val album = json.optJSONObject("album")
                SpotifyTrack(
                    id = id, uri = uri, name = json.getString("name"),
                    artist = (0 until artists.length()).joinToString(", ") { artists.getJSONObject(it).getString("name") },
                    album = album?.optString("name").orEmpty(),
                    coverUrl = album?.optJSONArray("images")?.optJSONObject(0)?.optString("url"),
                    durationMs = json.optLong("duration_ms")
                )
            }.getOrNull()
        }?.also { known[uri] = it }
    }

    private val SCRIPT = """
        (function() {
            if (window.__stopify) return;
            window.__stopify = 1;
            // Halaman baru (mix, radio, playlist, album, artis) selalu mulai dari atas.
            // Back (popstate) tidak disentuh. Begitu layar disentuh, penahan dilepas.
            var scrolled = new Set(), pinEnd = 0;
            function up(e) { if (e && e.scrollTop > 0) e.scrollTop = 0; }
            function toTop() {
                if (window.scrollY > 0) window.scrollTo(0, 0);
                scrolled.forEach(function(e) { if (e.isConnected) up(e); else scrolled.delete(e); });
            }
            window.__stopifyTop = function() {
                pinEnd = Date.now() + 3000;
                toTop();
                [50, 250, 700, 1500, 2900].forEach(function(ms) {
                    setTimeout(function() { if (Date.now() < pinEnd) toTop(); }, ms);
                });
            };
            window.addEventListener('scroll', function(e) {
                var t = e.target === document ? document.scrollingElement : e.target;
                if (t.scrollTop > 0) scrolled.add(t);
                if (Date.now() < pinEnd) up(t);
            }, true);
            ['touchstart', 'wheel', 'keydown', 'popstate'].forEach(function(n) {
                window.addEventListener(n, function() { pinEnd = 0; }, { capture: true, passive: true });
            });
            var push = history.pushState;
            history.pushState = function() {
                var before = location.pathname;
                var result = push.apply(this, arguments);
                if (location.pathname !== before) window.__stopifyTop();
                return result;
            };
            // Pemutar web dimatikan: tidak boleh memutar apa pun, juga tidak di belakang layar.
            HTMLMediaElement.prototype.play = function() {
                return Promise.reject(new DOMException('blocked', 'NotAllowedError'));
            };
            document.addEventListener('play', function(e) {
                e.target.pause();
                e.target.removeAttribute('src');
                e.target.load();
            }, true);

            // Ketukan lagu atau tombol play: web tidak menerimanya, hanya ID yang dikirim ke aplikasi.
            var directAt = 0, cardAt = 0;
            function linked(href) {
                var m = (href || '').match(/\/(track|artist|album|playlist)\/([A-Za-z0-9]+)/);
                return m ? 'spotify:' + m[1] + ':' + m[2] : '';
            }
            function byArtist(lines, artist) {
                var first = (artist || '').split(',')[0].trim().toLowerCase();
                if (!first) return false;
                return lines.some(function(line) {
                    return line.split(/[•·,]/).some(function(x) { return x.trim().toLowerCase() === first; });
                });
            }
            function rowTrack(el, list) {
                for (var i = 0; el && el !== document.body && i < 6; i++, el = el.parentElement) {
                    var lines = (el.innerText || '').split('\n').map(function(x) { return x.trim(); });
                    var found = list.filter(function(t) { return lines.indexOf(t.name) >= 0; });
                    if (found.length === 1) return found[0].uri;
                    // Judul kembar: dibedakan lewat nama artis di baris yang sama ("Song • Via Vallen").
                    // Hanya selama kotaknya masih setinggi satu baris, supaya artis baris lain tidak ikut terbaca.
                    if (found.length > 1 && el.offsetHeight <= 120) {
                        var same = found.filter(function(t) { return byArtist(lines, t.artist); });
                        if (same.length) return same[0].uri;
                    }
                }
                return '';
            }
            // ID lagu yang menempel di baris yang diketuk; berhenti kalau kotaknya sudah memuat lagu lain
            // atau sudah lebih besar dari satu baris/kartu.
            function idIn(el) {
                for (var i = 0; el && el !== document.body && i < 10 && el.offsetHeight <= 320; i++, el = el.parentElement) {
                    var found = (el.outerHTML.match(/(spotify(:|%3A)track(:|%3A)|\/track\/)[A-Za-z0-9]{22}/gi) || [])
                        .map(function(x) { return 'spotify:track:' + x.slice(-22); });
                    if (found.length) {
                        return found.every(function(u) { return u === found[0]; }) ? found[0] : '';
                    }
                }
                return '';
            }
            // Data lagu untuk ID yang diketuk; kalau web belum menyimpannya, dibaca dari barisnya.
            function info(track, el) {
                var known = (lists.search || []).filter(function(t) { return t.uri === track; });
                if (known.length) return known;
                for (var i = 0; el && el !== document.body && i < 10; i++, el = el.parentElement) {
                    var lines = (el.innerText || '').split('\n').map(function(x) { return x.trim(); })
                        .filter(function(x) { return x && x !== 'E'; });
                    var img = el.querySelector('img');
                    if (lines.length >= 2 && img) {
                        return [{ uri: track, name: lines[0], artist: lines[1].replace(/^(song|lagu)\s*[•·]\s*/i, ''),
                            album: '', cover: img.src, duration: 0 }];
                    }
                }
                return [];
            }
            // Kartu = kotak bergambar besar (album, mix, radio). Baris lagu gambarnya kecil.
            function bigCard(el) {
                for (var i = 0; el && el !== document.body && i < 6; i++, el = el.parentElement) {
                    var img = el.querySelector('img');
                    if (img) return img.offsetWidth >= 100 && el.offsetWidth <= 260 && el.offsetHeight <= 360 ? el : null;
                }
                return null;
            }
            function openCard(event, el) {
                var box = el, found = null, seen = '';
                for (var i = 0; box && box !== document.body && i < 10 && box.offsetWidth <= 260; i++, box = box.parentElement) {
                    var html = box.outerHTML;
                    // Judul kartu lebih dipercaya daripada tautan lain di dalamnya (misalnya nama artis).
                    found = html.match(/card-title-spotify:(album|playlist|artist|track):([A-Za-z0-9]{22})/) ||
                        html.match(/(?:spotify:|\/)(album|playlist)[:\/]([A-Za-z0-9]{22})/) ||
                        html.match(/(?:spotify:|\/)(artist|track)[:\/]([A-Za-z0-9]{22})/);
                    if (found) break;
                    seen = html;
                }
                if (!found) {
                    // Tidak dikenali: biarkan web bekerja, tampilkan isinya untuk dilaporkan.
                    StopifyLink.note('kotak tanpa ID: ' + (seen.match(/(data-testid|aria-labelledby|href)="[^"]*"/g) || [])
                        .slice(0, 4).join(' '));
                    return;
                }
                event.preventDefault();
                event.stopImmediatePropagation();
                StopifyLink.note('buka ' + found[1]);
                if (found[1] === 'album') {
                    var art = box.querySelector('img');
                    StopifyLink.album('spotify:album:' + found[2], (box.innerText || '').split('\n')[0].trim(),
                        art ? art.src : '');
                    return;
                }
                history.pushState({}, '', '/' + found[1] + '/' + found[2]);
                dispatchEvent(new PopStateEvent('popstate'));
                window.__stopifyTop();
            }
            window.addEventListener('click', function(event) {
                var el = event.target;
                if (!el || !el.closest) return;
                var button = el.closest('button,[role="button"]');
                var isPlay = !!button && (/^(play|putar)(\s|$)/i.test(button.getAttribute('aria-label') || '') ||
                    /play-button/.test(button.getAttribute('data-testid') || ''));
                // Tombol kecil berlabel (love, tambah, dan lainnya) tetap milik web; baris lebar bukan.
                if (button && !isPlay && button.getAttribute('aria-label') && button.offsetWidth < 120) return;
                var link = el.closest('a[href]');
                var uri = link ? linked(link.getAttribute('href')) : '';
                var context = pageUri(), track = '';
                // Kotak bergambar besar: halamannya dibuka sendiri, web tidak sempat memutar apa pun.
                if (!(isPlay && button.offsetWidth < 100) && bigCard(el)) {
                    cardAt = Date.now();
                    openCard(event, el);
                    return;
                }
                if (!isPlay && link && uri.indexOf(':album:') >= 0) {
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    var art = link.querySelector('img') || (link.parentElement && link.parentElement.querySelector('img'));
                    StopifyLink.album(uri, (link.innerText || '').split('\n')[0].trim(), art ? art.src : '');
                    return;
                }
                if (uri.indexOf(':track:') >= 0) track = uri;
                else if (isPlay) {
                    if (!context) track = idIn(el);
                    // Tombol play di kartu: pakai tautan milik kartunya.
                    for (var box = button, i = 0; box && i < 3; i++, box = box.parentElement) {
                        var a = box.querySelectorAll('a[href]');
                        if (a.length === 1 && linked(a[0].getAttribute('href'))) {
                            uri = linked(a[0].getAttribute('href'));
                            if (uri.indexOf(':track:') >= 0) track = uri; else { context = uri; track = ''; }
                            break;
                        }
                    }
                } else if (!link) {
                    // Baris lagu tanpa tautan, termasuk hasil pencarian (tidak punya playlist/artis).
                    track = (context ? rowTrack(el, shown(context)) : '') || idIn(el) ||
                        (context ? '' : rowTrack(el, lists.search || []));
                    if (!track) return;
                } else return;
                if (!context && !track) return;
                event.preventDefault();
                event.stopImmediatePropagation();
                directAt = Date.now();
                var page = context ? shown(context) : [];
                if (track && !page.some(function(t) { return t.uri === track; })) page = info(track, el);
                StopifyLink.play(context, track, -1, JSON.stringify(page));
            }, true);
            // Tombol shuffle di sebelah kiri tombol play hijau.
            function mainPlay() {
                var all = document.querySelectorAll('.mainContent [data-testid="action-bar-row"] [data-testid="play-button"],' +
                    '.mainContent [data-testid="play-button"]');
                for (var i = 0; i < all.length; i++) if (all[i].offsetWidth >= 44) return all[i];
                return null;
            }
            function addShuffle() {
                var play = pageUri() ? mainPlay() : null;
                var old = document.getElementById('stopify-shuffle');
                if (old && play && old.parentElement === play.parentElement) return;
                if (old) old.remove();
                if (!play) return;
                var button = document.createElement('button');
                button.id = 'stopify-shuffle';
                button.type = 'button';
                button.setAttribute('aria-label', 'Shuffle');
                button.style.cssText = 'position:absolute;right:100%;top:50%;width:48px;height:48px;margin:-24px 28px 0 0;' +
                    'padding:10px;border:0;border-radius:50%;background:transparent;color:#1ed760;' +
                    'transition:transform .12s ease,background-color .12s ease';
                button.innerHTML = '<svg viewBox="0 0 24 24" width="28" height="28" fill="none" stroke="currentColor" ' +
                    'stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">' +
                    '<path d="M3 7h3c5 0 7 10 12 10h3M3 17h3c5 0 7-10 12-10h3M18 4l3 3-3 3M18 14l3 3-3 3"/></svg>';
                function press(down) {
                    button.style.transform = down ? 'scale(.88)' : '';
                    button.style.backgroundColor = down ? 'rgba(30,215,96,.16)' : 'transparent';
                }
                button.addEventListener('pointerdown', function() { press(true); });
                ['pointerup', 'pointercancel', 'pointerleave'].forEach(function(t) {
                    button.addEventListener(t, function() { press(false); });
                });
                button.addEventListener('click', function(event) {
                    event.preventDefault();
                    event.stopPropagation();
                    if (button.animate) button.animate([{ transform: 'scale(.88)' }, { transform: 'scale(1.12)' },
                        { transform: 'scale(1)' }], { duration: 260, easing: 'ease-out' });
                    var context = pageUri();
                    StopifyLink.shuffle(context, JSON.stringify(shown(context)));
                });
                play.parentElement.style.position = 'relative';
                play.parentElement.appendChild(button);
            }
            var adding = 0;
            new MutationObserver(function() {
                if (!adding) adding = setTimeout(function() { adding = 0; addShuffle(); addKeep(); }, 250);
            }).observe(document, { childList: true, subtree: true });

            // Perintah putar: diteruskan ke aplikasi, tidak pernah sampai ke Spotify (HP atau tablet lain).
            function blocked(url) { return /connect-state\/v1\/(player\/command|connect\/transfer)/.test(url); }
            // Web juga tidak boleh mendaftar sebagai perangkat pemutar.
            function engine(url) { return url.indexOf('/track-playback/v1/') >= 0; }

            // Pop-up yang muncul sendiri (iklan Premium dan lainnya) langsung ditutup.
            var touched = 0;
            ['touchstart', 'keydown'].forEach(function(t) {
                document.addEventListener(t, function() { touched = Date.now(); }, true);
            });
            function closePopups() {
                if (Date.now() - touched < 2500) return;
                document.querySelectorAll('button, [role="button"]').forEach(function(b) {
                    var label = b.getAttribute('aria-label') || '';
                    var close = /^(close|dismiss|tutup)/i.test(label);
                    if (!close && b.querySelector('svg') && !b.textContent.trim() && !label) {
                        var box = b.parentElement;
                        for (var i = 0; box && i < 4 && !close; i++, box = box.parentElement) {
                            var text = box.textContent;
                            close = text.length < 700 && text.indexOf('Premium') >= 0 && /plans|Try |month/i.test(text);
                        }
                    }
                    if (close) b.click();
                });
            }
            var waiting = 0;
            new MutationObserver(function() {
                if (waiting || Date.now() - touched < 2500) return;
                waiting = setTimeout(function() { waiting = 0; closePopups(); }, 500);
            }).observe(document, { childList: true, subtree: true });

            // Dialog "You are listening on": langsung lanjut tanpa sempat tampil (pemutarnya milik aplikasi).
            function autoContinue() {
                var buttons = document.querySelectorAll('button');
                for (var n = 0; n < buttons.length; n++) {
                    var b = buttons[n];
                    if (!/^(continue|lanjutkan)$/i.test(b.textContent.trim())) continue;
                    var box = b.parentElement;
                    for (var i = 0; box && i < 4; i++, box = box.parentElement) {
                        if (!/you are listening on|listen on this (phone|device)|anda mendengarkan di/i.test(box.textContent)) continue;
                        for (var o = box; o && o !== document.body; o = o.parentElement) {
                            if (getComputedStyle(o).position === 'fixed' || o.tagName === 'DIALOG') {
                                o.style.opacity = '0';
                                break;
                            }
                        }
                        b.click();
                        return;
                    }
                }
            }
            var scanning = 0;
            new MutationObserver(function() {
                if (!scanning) scanning = setTimeout(function() { scanning = 0; autoContinue(); }, 200);
            }).observe(document, { childList: true, subtree: true });

            // Menu titik tiga Spotify tidak dipakai (bisa nyangkut, back dan ketuk luar tidak menutup):
            // tombolnya disembunyikan, dan kalau menunya tetap terbuka langsung ditutup.
            window.addEventListener('contextmenu', function(e) {
                e.preventDefault();
                e.stopImmediatePropagation();
            }, true);
            function dropMenu() {
                var buttons = document.querySelectorAll('button');
                for (var n = 0; n < buttons.length; n++) {
                    var b = buttons[n];
                    if (/^(close|tutup)$/i.test(b.textContent.trim())) {
                        var box = b.parentElement;
                        for (var i = 0; box && box !== document.body && i < 5; i++, box = box.parentElement) {
                            if (/view (artist|album|track)|lihat (artis|album|lagu)/i.test(box.textContent)) {
                                b.click();
                                return;
                            }
                        }
                    }
                    var label = b.getAttribute('aria-label') || '';
                    if (/^more |options|lainnya|opsi/i.test(label) || /more-button|context-menu/.test(
                        b.getAttribute('data-testid') || '') || b.getAttribute('aria-haspopup') === 'menu') {
                        if (b.style.display !== 'none') b.style.setProperty('display', 'none', 'important');
                    }
                }
            }
            var dropping = 0;
            new MutationObserver(function() {
                if (!dropping) dropping = setTimeout(function() { dropping = 0; dropMenu(); }, 60);
            }).observe(document, { childList: true, subtree: true });

            // Geser di judul atau area kosong memindahkan tab; daftar yang bisa digeser tetap milik web.
            document.addEventListener('touchstart', function(event) {
                var free = true;
                for (var e = event.target; e && e.nodeType === 1; e = e.parentElement) {
                    if (e.tagName === 'INPUT' || (e.scrollWidth > e.clientWidth + 8 &&
                        /auto|scroll/.test(getComputedStyle(e).overflowX))) { free = false; break; }
                }
                StopifyLink.swipe(free);
            }, { capture: true, passive: true });

            // Tampilan bersih: gaya ini menyembunyikan menu bawah, pemutar web, iklan, dan footer.
            // Nama elemennya diambil dari HTML asli web player mobile.
            var style = document.createElement('style');
            style.textContent = [
                '.bottomFixed', '[data-testid="bottom-tab-navigation"]',
                '[data-testid="now-playing-bar"]', '[data-testid="now-playing-widget"]',
                '[data-testid="home-banner"]', '[data-testid="premium-banner"]',
                '[data-testid="download-button"]', '[data-testid="masthead-footer"]',
                '#onetrust-consent-sdk',
                // Titik tiga di halaman Discovery.
                '.mainContent [data-testid="more-button"]', '.mainContent button[aria-label^="More options"]',
                '.mainContent button[aria-label^="Opsi lainnya"]',
                // Tombol share.
                '.mainContent [data-testid="share-button"]', '.mainContent button[aria-label^="Share"]',
                '.mainContent button[aria-label^="Bagikan"]'
            ].join(',') + '{display:none !important}' +
                '.mainContent{--bottomMargin:0px !important}' +
                'a,button,[role="button"]{touch-action:manipulation}' +
                'a:active,button:active,[role="button"]:active{opacity:.6}';
            // Halaman sampai ke atas layar; isi awalnya diturunkan agar tidak tertutup tab.
            var topGap = StopifyLink.top();
            if (topGap) style.textContent += '.mainContent{padding-top:' + topGap + 'px !important}';
            var lowGap = StopifyLink.bottom();
            if (lowGap) style.textContent += '.mainContent{padding-bottom:' + lowGap + 'px !important}';
            // Tombol back milik web diturunkan ke bawah tab, dan warna header diteruskan sampai atas layar.
            function fitTop() {
                if (!topGap) return;
                var all = document.querySelectorAll('button, a[href], [role="button"]');
                for (var i = 0; i < all.length; i++) {
                    var b = all[i];
                    if (b.dataset.stopifyBack || !b.querySelector('svg')) continue;
                    var r = b.getBoundingClientRect();
                    var named = /back|kembali/i.test((b.getAttribute('aria-label') || '') + ' ' + (b.getAttribute('data-testid') || ''));
                    var corner = r.left < 72 && r.width >= 20 && r.width <= 64 && !b.textContent.trim();
                    if (!r.width || r.top < 0 || r.top > topGap - 30 || !(named || corner)) continue;
                    b.dataset.stopifyBack = '1';
                    b.style.setProperty('translate', '0px ' + (topGap + 8 - r.top) + 'px', 'important');
                    b.style.setProperty('background-color', 'rgba(0,0,0,.45)', 'important');
                    b.style.setProperty('border-radius', '50%', 'important');
                    b.style.setProperty('color', '#fff', 'important');
                }
                var main = document.querySelector('.mainContent');
                if (!main) return;
                var page = main.getBoundingClientRect();
                // Warna hanya dibaca saat halaman di posisi paling atas.
                if (window.scrollY > 2 || page.top < -2 || main.scrollTop > 2) return;
                var found = '', under = document.elementsFromPoint(6, topGap + 6);
                for (var n = 0; n < under.length && !found; n++) {
                    if (under[n] === main || !main.contains(under[n])) continue;
                    var color = getComputedStyle(under[n]).backgroundColor, parts = color.match(/[0-9.]+/g);
                    if (parts && (parts.length < 4 || Number(parts[3]) > 0.9)) found = color;
                }
                var paint = found ? 'linear-gradient(' + found + ',' + found + ')' : '';
                if (main.dataset.stopifyPaint !== paint) {
                    main.dataset.stopifyPaint = paint;
                    main.style.backgroundImage = paint;
                    main.style.backgroundSize = '100% ' + (topGap + 2) + 'px';
                    main.style.backgroundRepeat = 'no-repeat';
                }
            }
            var fitting = 0;
            function fitSoon() {
                if (!fitting) fitting = setTimeout(function() { fitting = 0; fitTop(); }, 150);
            }
            new MutationObserver(fitSoon).observe(document, { childList: true, subtree: true });
            window.addEventListener('scroll', fitSoon, { capture: true, passive: true });
            window.addEventListener('popstate', fitSoon);
            // Warna header sering baru muncul sesudah sampul dimuat.
            document.addEventListener('load', fitSoon, true);
            // Saat skrip jalan halaman bisa masih kosong, jadi gaya dipasang begitu elemennya ada.
            function addStyle() {
                var parent = document.head || document.documentElement;
                if (parent && !style.isConnected) parent.appendChild(style);
                return style.isConnected;
            }
            if (!addStyle()) {
                var ready = new MutationObserver(function() { if (addStyle()) ready.disconnect(); });
                ready.observe(document, { childList: true, subtree: true });
            }
            document.addEventListener('DOMContentLoaded', addStyle);

            // Tarik ke bawah saat sudah mentok atas: muncul loading, lalu halaman dimuat ulang.
            var spinner = null, startX = 0, startY = 0, pulled = 0, armed = false;
            function showSpinner(y, spinning) {
                if (!document.body) return;
                if (!spinner || !spinner.isConnected) {
                    spinner = document.createElement('div');
                    spinner.style.cssText = 'position:fixed;left:50%;top:' + topGap + 'px;width:40px;height:40px;margin-left:-20px;' +
                        'border-radius:50%;background:#282828;z-index:2147483647;pointer-events:none;';
                    var ring = document.createElement('div');
                    ring.style.cssText = 'width:20px;height:20px;margin:7px;border-radius:50%;' +
                        'border:3px solid #1ed760;border-top-color:transparent;';
                    spinner.appendChild(ring);
                    document.body.appendChild(spinner);
                }
                spinner.style.transform = 'translateY(' + y + 'px)';
                var turn = spinner.firstChild;
                if (!spinning) turn.style.transform = 'rotate(' + (y * 4) + 'deg)';
                else if (turn.animate) turn.animate([{ transform: 'rotate(0deg)' }, { transform: 'rotate(360deg)' }],
                    { duration: 700, iterations: Infinity });
            }
            function dropSpinner() { if (spinner) spinner.remove(); spinner = null; }
            function atTop(e) {
                for (; e && e.nodeType === 1; e = e.parentElement) if (e.scrollTop > 0) return false;
                return window.scrollY <= 0;
            }
            var reloading = false;
            document.addEventListener('touchstart', function(event) {
                pulled = 0;
                armed = !reloading && event.touches.length === 1 && atTop(event.target);
                if (armed) { startX = event.touches[0].clientX; startY = event.touches[0].clientY; }
            }, { capture: true, passive: true });
            document.addEventListener('touchmove', function(event) {
                if (!armed) return;
                var x = event.touches[0].clientX - startX, y = event.touches[0].clientY - startY;
                if (!pulled && (Math.abs(x) > Math.abs(y) || y < 0)) { armed = false; return; }
                if (y < 12 || !atTop(event.target)) { pulled = 0; dropSpinner(); return; }
                pulled = y;
                if (event.cancelable) event.preventDefault();
                showSpinner(Math.min(y / 2, 72), false);
            }, { capture: true, passive: false });
            function release(cancelled) {
                if (!armed) return;
                armed = false;
                if (!cancelled && pulled > 120) {
                    reloading = true;
                    dropSpinner();
                    try { sessionStorage.setItem('stopifyReload', '1'); } catch (e) {}
                    // Halaman lama difoto dulu oleh aplikasi, baru dimuat ulang (tidak berkedip).
                    setTimeout(function() { StopifyLink.reload(); reloading = false; }, 80);
                } else dropSpinner();
            }
            document.addEventListener('touchend', function() { release(false); }, true);
            document.addEventListener('touchcancel', function() { release(true); }, true);

            // Foto halaman lama baru dibuka setelah gambar halaman baru muncul (maksimal 10 detik).
            try {
                if (sessionStorage.getItem('stopifyReload')) {
                    sessionStorage.removeItem('stopifyReload');
                    var tries = 0;
                    var wait = setInterval(function() {
                        var loaded = Array.prototype.filter.call(document.querySelectorAll('.mainContent img'),
                            function(img) { return img.complete && img.naturalWidth > 0; }).length;
                        if (loaded > 2 || ++tries > 50) {
                            clearInterval(wait);
                            setTimeout(function() { StopifyLink.ready(); }, 300);
                        }
                    }, 200);
                }
            } catch (e) {}

            // Daftar lagu tiap halaman, diambil dari data yang diterima web itu sendiri.
            var lists = {};
            function pageUri() {
                var m = location.pathname.match(/\/(artist|album|playlist)\/([A-Za-z0-9]+)/);
                if (m) return 'spotify:' + m[1] + ':' + m[2];
                return location.pathname.indexOf('/collection/tracks') >= 0 ? 'collection' : '';
            }
            function key(uri) { return uri.indexOf('collection') >= 0 ? 'collection' : uri; }
            function best(sources) {
                return sources && sources.length ? sources.slice().sort(function(a, b) {
                    return (b.width || 0) - (a.width || 0); })[0].url : '';
            }
            function gather(node, out, seen, base, depth) {
                if (!node || typeof node !== 'object' || depth > 14) return;
                var t = node, uri = node.uri || node._uri;
                if (node._uri && node.data) t = node.data;
                if (typeof uri === 'string' && uri.indexOf('spotify:track:') === 0 && t.name) {
                    if (!seen[uri]) {
                        seen[uri] = 1;
                        var album = t.albumOfTrack || {};
                        var artists = (t.artists && t.artists.items) || [];
                        out.push({
                            uri: uri, name: t.name,
                            artist: artists.map(function(a) { return (a.profile && a.profile.name) || a.name || ''; })
                                .join(', ') || base.artist,
                            album: album.name || base.album,
                            cover: best(album.coverArt && album.coverArt.sources) || base.cover,
                            duration: ((t.duration || t.trackDuration || {}).totalMilliseconds) || 0
                        });
                    }
                    return;
                }
                for (var k in node) gather(node[k], out, seen, base, depth + 1);
            }
            function keep(uri, root) {
                if (!uri || !root) return;
                var base = { artist: '', album: '', cover: '' }, part = root;
                if (uri.indexOf(':artist:') >= 0) {
                    part = root.discography && root.discography.topTracks;
                    base.artist = (root.profile && root.profile.name) || '';
                } else if (uri.indexOf(':album:') >= 0) {
                    part = root.tracksV2 || root.tracks;
                    base.album = root.name || '';
                    base.cover = best(root.coverArt && root.coverArt.sources);
                }
                if (!part) return;
                var old = lists[key(uri)] || [], seen = {};
                old.forEach(function(t) { seen[t.uri] = 1; });
                var out = old.slice();
                gather(part, out, seen, base, 0);
                lists[key(uri)] = out;
            }
            function collect(text) {
                try {
                    var d = (typeof text === 'string' ? JSON.parse(text) : text).data;
                    // Semua data yang memuat lagu disimpan (pencarian, beranda, genre, section).
                    var out = [], seen = {};
                    gather(d, out, seen, { artist: '', album: '', cover: '' }, 0);
                    if (out.length) {
                        lists.search = out.concat((lists.search || []).filter(function(t) { return !seen[t.uri]; }))
                            .slice(0, 200);
                    }
                    var root = d.artistUnion || d.albumUnion || d.playlistV2 ||
                        (d.me && d.me.library && d.me.library.tracks);
                    if (root) keep(root.uri && root.uri.indexOf('spotify:') === 0 ? root.uri : pageUri(), root);
                } catch (e) {}
            }
            // Cadangan: data awal halaman, lalu tautan lagu yang tampil di layar.
            function shown(context) {
                var list = lists[key(context)];
                if (list && list.length) return list;
                try {
                    var bytes = Uint8Array.from(atob(document.getElementById('initialState').textContent),
                        function(c) { return c.charCodeAt(0); });
                    keep(context, JSON.parse(new TextDecoder().decode(bytes)).entities.items[context]);
                    list = lists[key(context)];
                    if (list && list.length) return list;
                } catch (e) {}
                if (key(pageUri()) !== key(context)) return [];
                var out = [], seen = {};
                var title = document.querySelector('.mainContent h1');
                document.querySelectorAll('.mainContent a[href*="/track/"]').forEach(function(a) {
                    var m = a.getAttribute('href').match(/\/track\/([A-Za-z0-9]+)/);
                    var name = (a.innerText || '').split('\n')[0].trim();
                    if (!m || !name || seen[m[1]]) return;
                    seen[m[1]] = 1;
                    var img = a.querySelector('img');
                    out.push({
                        uri: 'spotify:track:' + m[1], name: name,
                        artist: context.indexOf(':artist:') >= 0 && title ? title.textContent : '',
                        album: '', cover: img ? img.src : '', duration: 0
                    });
                });
                return out;
            }

            function keepList(uri, on) {
                var title = document.querySelector('.mainContent h1');
                var image = Array.prototype.filter.call(document.querySelectorAll('.mainContent img'),
                    function(i) { return i.offsetWidth >= 150; })[0];
                var meta = document.querySelector('meta[property="og:image"]');
                StopifyLink.keep(uri, title ? title.textContent.trim() : '',
                    image ? (image.currentSrc || image.src) : (meta ? meta.content : ''), on, JSON.stringify(shown(uri)));
            }

            // Tombol "Add playlist" menggantikan Follow dan love.
            function addKeep() {
                var here = pageUri();
                if (here.indexOf('spotify:playlist:') !== 0 && here.indexOf('spotify:artist:') !== 0) here = '';
                var old = document.getElementById('stopify-keep');
                var main = document.querySelector('.mainContent');
                if (!here || !main) { if (old) old.remove(); return; }
                var bar = main.querySelector('[data-testid="action-bar-row"]');
                var root = bar || main;
                var buttons = Array.prototype.filter.call(root.querySelectorAll('button'), function(b) {
                    return b.id !== 'stopify-keep';
                });
                var target = buttons.filter(function(b) {
                    return /^(follow|following|ikuti|mengikuti|diikuti)$/i.test(b.textContent.trim());
                })[0] || root.querySelector('[data-testid="add-button"]') || buttons.filter(function(b) {
                    return /(save|add|remove).*library|(simpan|tambah|hapus).*(koleksi|pustaka)/i
                        .test(b.getAttribute('aria-label') || '');
                })[0];
                if (target) target.style.setProperty('display', 'none', 'important');
                var play = mainPlay();
                var host = play ? play.parentElement : (target ? target.parentElement : bar);
                if (old && old.getAttribute('data-uri') === here && old.parentElement === host) {
                    place(old);
                    hideDots(old, root);
                    return;
                }
                if (old) old.remove();
                if (!host) return;
                var button = document.createElement('button');
                button.id = 'stopify-keep';
                button.type = 'button';
                button.setAttribute('data-uri', here);
                button.style.cssText = 'flex:none;height:32px;margin-right:16px;padding:0 16px;border-radius:16px;' +
                    'border:1px solid #7c7c7c;font:inherit;font-size:13px;font-weight:700;white-space:nowrap;' +
                    'transition:background-color .35s ease,color .35s ease,border-color .35s ease';
                var on = StopifyLink.kept(here);
                function paint() {
                    button.textContent = on ? 'Added' : 'Add playlist';
                    button.setAttribute('aria-label', button.textContent);
                    button.style.backgroundColor = on ? '#1ed760' : 'transparent';
                    button.style.borderColor = on ? '#1ed760' : '#7c7c7c';
                    button.style.color = on ? '#000' : '#fff';
                }
                paint();
                button.addEventListener('click', function(event) {
                    event.preventDefault();
                    event.stopPropagation();
                    on = !on;
                    paint();
                    place(button);
                    if (button.animate) button.animate([{ transform: 'scale(.94)' }, { transform: 'scale(1)' }],
                        { duration: 220, easing: 'ease-out' });
                    keepList(here, on);
                });
                if (play) {
                    host.style.position = 'relative';
                    host.appendChild(button);
                    place(button);
                } else if (target) host.insertBefore(button, target);
                else host.insertBefore(button, host.firstChild);
                hideDots(button, root);
            }

            // Titik tiga bawaan Spotify disembunyikan: dikenali dari namanya atau karena tertimpa tombol kita.
            function hideDots(keep, root) {
                var mine = keep.getBoundingClientRect();
                Array.prototype.forEach.call(root.querySelectorAll('button'), function(b) {
                    if (b === keep || b.id === 'stopify-shuffle' || b === mainPlay()) return;
                    var r = b.getBoundingClientRect();
                    var under = r.width > 0 && mine.width > 0 && r.left < mine.right && r.right > mine.left &&
                        r.top < mine.bottom && r.bottom > mine.top;
                    if (under || b.getAttribute('data-testid') === 'more-button')
                        b.style.setProperty('visibility', 'hidden', 'important');
                });
            }

            // Di ujung kiri, sejajar tombol acak dan play.
            function place(button) {
                var host = button.parentElement;
                if (!document.getElementById('stopify-shuffle') || !host) return;
                button.style.position = 'absolute';
                button.style.margin = '-16px 0 0 0';
                button.style.top = '50%';
                button.style.left = (48 - host.getBoundingClientRect().left) + 'px';
            }

            function read(url, text) {
                try {
                    var j = JSON.parse(text);
                    var here = pageUri();
                    if (url.indexOf('/connect-state/v1/player/command') >= 0) {
                        var c = j.command;
                        if (c && (c.endpoint === 'play' || c.endpoint === 'resume')) {
                            var s = (c.options && c.options.skip_to) || {};
                            var context = (c.context && c.context.uri) || pageUri();
                            if ((!context && !s.track_uri) || Date.now() - directAt < 3000 || Date.now() - cardAt < 5000) return;
                            StopifyLink.play(context, s.track_uri || '',
                                s.track_index == null ? -1 : s.track_index, JSON.stringify(shown(context)));
                        }
                    } else if (j.operationName === 'addToLibrary' || j.operationName === 'removeFromLibrary') {
                        var found = JSON.stringify(j.variables).match(/spotify:track:[A-Za-z0-9]+/g) || [];
                        found.forEach(function(u) { StopifyLink.like(u, j.operationName === 'addToLibrary'); });
                    }
                } catch (e) {}
            }
            function send(url, body) {
                if (url.indexOf('/player/command') < 0 && url.indexOf('pathfinder') < 0) return;
                if (typeof body === 'string') return read(url, body);
                new Response(body).arrayBuffer().then(function(buffer) {
                    var bytes = new Uint8Array(buffer);
                    var stream = new Response(buffer).body;
                    if (bytes[0] === 0x1f && bytes[1] === 0x8b) stream = stream.pipeThrough(new DecompressionStream('gzip'));
                    return new Response(stream).text();
                }).then(function(text) { read(url, text); }).catch(function() {});
            }
            var oldFetch = window.fetch;
            window.fetch = function(input, init) {
                try {
                    var url = typeof input === 'string' ? input : (input.url || String(input));
                    if (init && init.body) send(url, init.body);
                    else if (input.clone && input.method === 'POST') input.clone().blob().then(function(b) { send(url, b); });
                } catch (e) {}
                if (blocked(String((input && input.url) || input))) {
                    return Promise.resolve(new Response('{"ack_id":"0"}',
                        { status: 200, headers: { 'content-type': 'application/json' } }));
                }
                if (engine(String((input && input.url) || input))) {
                    // Tidak dikirim dan tidak dijawab: kalau dijawab gagal, web menampilkan pesan error.
                    return new Promise(function() {});
                }
                var result = oldFetch.apply(this, arguments);
                if (String((input && input.url) || input).indexOf('pathfinder') >= 0) {
                    result.then(function(r) { r.clone().text().then(function(t) { setTimeout(function() { collect(t); }, 0); }); }).catch(function() {});
                }
                return result;
            };
            var open = XMLHttpRequest.prototype.open, post = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
                this.__url = String(url);
                return open.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(body) {
                if ((this.__url || '').indexOf('pathfinder') >= 0) {
                    this.addEventListener('load', function() {
                        try {
                            if (this.responseType === 'json') collect(this.response);
                            else if (this.responseType === 'blob') this.response.text().then(collect);
                            else collect(this.responseText);
                        } catch (e) {}
                    });
                }
                if (body) send(this.__url || '', body);
                if (blocked(this.__url || '') || engine(this.__url || '')) return;
                return post.apply(this, arguments);
            };
        })();
    """.trimIndent()
}
