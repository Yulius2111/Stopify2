package com.shashwat.stopify.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Cari cover album tanpa kunci API, dari iTunes dan Deezer. */
object AlbumCover {
    /** "" = sudah dicari dan memang tidak ada (ConcurrentHashMap tidak bisa menyimpan null). */
    private val cache = ConcurrentHashMap<String, String>()

    /** iTunes membatasi kira-kira 20 permintaan per menit; kalau ditolak, sisanya pakai Deezer. */
    @Volatile
    private var itunesPausedUntil = 0L

    private fun query(artist: String, title: String): String {
        val who = if (artist == "Tanpa artis" || artist == "Artis tidak dikenal") "" else VideoPick.clean(artist)
        return URLEncoder.encode("$who ${VideoPick.clean(title)}".trim(), "UTF-8")
    }

    /** true selama iTunes belum menolak karena terlalu banyak permintaan. */
    val itunesReady get() = System.currentTimeMillis() >= itunesPausedUntil

    suspend fun itunes(artist: String, title: String): String? = withContext(Dispatchers.IO) {
        val key = "itunes:$artist-$title"
        cache[key]?.let { return@withContext it.ifEmpty { null } }
        if (!itunesReady) return@withContext null
        try {
            val found = get("https://itunes.apple.com/search?term=${query(artist, title)}&entity=song&limit=1")
                .optJSONArray("results")?.optJSONObject(0)?.optString("artworkUrl100")
                ?.takeIf { it.isNotEmpty() }?.replace("100x100bb", "600x600bb")
            cache[key] = found.orEmpty()
            found
        } catch (e: Exception) {
            null // gagal jaringan tidak diingat, supaya bisa dicoba lagi
        }
    }

    suspend fun deezer(artist: String, title: String): String? = withContext(Dispatchers.IO) {
        val key = "deezer:$artist-$title"
        cache[key]?.let { return@withContext it.ifEmpty { null } }
        try {
            val address = "https://api.deezer.com/search?q=${query(artist, title)}&limit=1"
            var json = get(address)
            // Deezer melaporkan kuota habis sebagai isi "error": tunggu sebentar lalu sekali lagi.
            if (json.has("error")) {
                delay(5000)
                json = get(address)
                if (json.has("error")) return@withContext null
            }
            val album = json.optJSONArray("data")?.optJSONObject(0)?.optJSONObject("album")
            val found = listOf("cover_big", "cover_medium").firstNotNullOfOrNull { name ->
                album?.takeUnless { it.isNull(name) }?.optString(name)?.takeIf { it.isNotEmpty() }
            }
            cache[key] = found.orEmpty()
            found
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun get(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        try {
            val code = connection.responseCode
            if ((code == 403 || code == 429) && connection.url.host == "itunes.apple.com") {
                itunesPausedUntil = System.currentTimeMillis() + 60_000
            }
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}
