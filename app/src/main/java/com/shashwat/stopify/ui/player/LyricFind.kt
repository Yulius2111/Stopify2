package com.shashwat.stopify.ui.player

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Lirik diambil langsung dari lyrics.lyricfind.com (tidak resmi, bisa berubah kapan saja). */
private object LyricFind {
    private const val SITE = "https://lyrics.lyricfind.com"
    private const val AGENT = "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    class Hit(val title: String, val artist: String, val page: String, val lyrics: String?)

    private fun get(address: String): String {
        val conn = URL(address).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", AGENT)
            if (conn.responseCode !in 200..299) throw Exception("LyricFind HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Semua objek di dalam JSON, sedalam apa pun. */
    private fun objects(node: Any?, out: MutableList<JSONObject>) {
        if (node is JSONObject) {
            out.add(node)
            node.keys().forEach { objects(node.opt(it), out) }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) objects(node.opt(i), out)
        }
    }

    private fun simple(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    suspend fun find(title: String, artist: String): Hit? = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("\\(.*?\\)|\\[.*?]| - .*"), "").trim().ifEmpty { title }
        val query = URLEncoder.encode("$clean $artist".trim(), "UTF-8")
        val json = JSONObject(get("$SITE/api/v1/search?reqtype=default&territory=ID&searchtype=track" +
            "&all=$query&alltracks=no&limit=10&output=json"))
        val all = mutableListOf<JSONObject>().also { objects(json, it) }
        val found = all.filter { it.optString("slug").isNotEmpty() && it.optString("title").isNotEmpty() }
        fun artistOf(o: JSONObject) = o.optJSONObject("artist")?.optString("name")
            ?: o.optJSONArray("artists")?.optJSONObject(0)?.optString("name") ?: ""
        val best = found.firstOrNull {
            simple(it.optString("title")) == simple(clean) && simple(artistOf(it)).contains(simple(artist))
        } ?: found.firstOrNull { simple(it.optString("title")) == simple(clean) }
            ?: found.firstOrNull() ?: return@withContext null
        val page = "$SITE/lyrics/${best.optString("slug")}"
        val lyrics = runCatching {
            val data = get(page).substringAfter("id=\"__NEXT_DATA__\"", "").substringAfter('>').substringBefore("</script>")
            val inside = mutableListOf<JSONObject>().also { objects(JSONObject(data), it) }
            inside.map { it.opt("lyrics") }.filterIsInstance<String>().filter { '\n' in it }.maxByOrNull { it.length }
        }.getOrNull()
        Hit(best.optString("title"), artistOf(best), page, lyrics)
    }
}

/** Jendela lirik di dalam aplikasi: tidak membuka browser, musik tetap jalan. */
@Composable
internal fun LyricFindDialog(title: String, artist: String, onDismiss: () -> Unit) {
    var typed by remember(title, artist) { mutableStateOf("$title ${artist.substringBefore(',')}") }
    var request by remember(title, artist) { mutableStateOf(title to artist.substringBefore(',').trim()) }
    var loading by remember { mutableStateOf(true) }
    var hit by remember { mutableStateOf<LyricFind.Hit?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(request) {
        loading = true
        hit = null
        error = null
        try {
            hit = LyricFind.find(request.first, request.second)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(0.94f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(hit?.title ?: "LyricFind", style = MaterialTheme.typography.titleMedium)
                        Text(hit?.artist.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                val result = hit
                val text = result?.lyrics
                when {
                    loading -> Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { CircularProgressIndicator() }
                    text != null -> SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                    // Teks tidak terbaca: tampilkan halaman LyricFind-nya di sini.
                    result != null -> AndroidView(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        factory = {
                            WebView(it).apply {
                                com.shashwat.stopify.data.WifiGate.guard(this)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = WebViewClient()
                                loadUrl(result.page)
                            }
                        },
                        onRelease = { it.destroy() }
                    )
                    else -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(error ?: "Lirik tidak ditemukan.")
                        OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Judul dan artis") })
                        Button(onClick = { request = typed to "" }) { Text("Cari lagi") }
                    }
                }
            }
        }
    }
}
