package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
    /** Menutup halaman web setelah lagu pindah ke pemutar aplikasi. */
    var close: () -> Unit = {}

    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val known = mutableMapOf<String, SpotifyTrack>()
    private var lastPlay = ""
    private var lastPlayAt = 0L

    @SuppressLint("JavascriptInterface")
    fun attach(web: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun play(context: String, track: String, index: Int) {
                main.post { handlePlay(web, context, track, index) }
            }

            @JavascriptInterface
            fun like(uri: String, liked: Boolean) {
                main.post { handleLike(uri, liked) }
            }
        }, "StopifyLink")
        WebViewCompat.addDocumentStartJavaScript(web, SCRIPT, setOf("https://open.spotify.com"))
    }

    private fun handlePlay(web: WebView, context: String, track: String, index: Int) {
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
            runCatching { web.evaluateJavascript("window.__stopifyStop && window.__stopifyStop()", null) }
            onPlay(list, start)
            close()
        }
    }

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
            var media = [];
            var play = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function() {
                if (media.indexOf(this) < 0) media.push(this);
                return play.apply(this, arguments);
            };
            window.__stopifyStop = function() { media.forEach(function(m) { m.pause(); }); };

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

            function read(url, text) {
                try {
                    var j = JSON.parse(text);
                    if (url.indexOf('/connect-state/v1/player/command') >= 0) {
                        var c = j.command;
                        if (c && c.endpoint === 'play') {
                            var s = (c.options && c.options.skip_to) || {};
                            StopifyLink.play((c.context && c.context.uri) || '', s.track_uri || '',
                                s.track_index == null ? -1 : s.track_index);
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
                return oldFetch.apply(this, arguments);
            };
            var open = XMLHttpRequest.prototype.open, post = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
                this.__url = String(url);
                return open.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(body) {
                if (body) send(this.__url || '', body);
                return post.apply(this, arguments);
            };
        })();
    """.trimIndent()
}
