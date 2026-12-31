package com.shashwat.stopify.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Lirik teks biasa dari YouTube Music (InnerTube, tanpa login; tidak resmi, bisa berubah). */
object YtmLyrics {
    class Hit(val videoId: String, val title: String, val artist: String, val seconds: Int)

    private const val VERSION = "1.20261201.01.00"
    private const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="

    internal fun post(path: String, body: JSONObject): JSONObject {
        body.put("context", JSONObject().put("client", JSONObject()
            .put("clientName", "WEB_REMIX").put("clientVersion", VERSION).put("hl", "id").put("gl", "ID")))
        val c = URL("https://music.youtube.com/youtubei/v1/$path?prettyPrint=false").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Origin", "https://music.youtube.com")
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Safari/537.36")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    /** Semua objek bernama [key], sedalam apa pun. */
    internal fun all(node: Any?, key: String, out: MutableList<JSONObject> = mutableListOf()): List<JSONObject> {
        if (node is JSONObject) node.keys().forEach {
            val child = node.opt(it)
            if (it == key && child is JSONObject) out.add(child)
            all(child, key, out)
        } else if (node is JSONArray) for (i in 0 until node.length()) all(node.opt(i), key, out)
        return out
    }

    internal fun runs(text: JSONObject?): String {
        val array = text?.optJSONArray("runs") ?: return ""
        return (0 until array.length()).joinToString("") { array.getJSONObject(it).optString("text") }
    }

    fun search(query: String): List<Hit> {
        val root = post("search", JSONObject().put("query", query).put("params", SONGS))
        return all(root, "musicResponsiveListItemRenderer").mapNotNull { row ->
            val id = row.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val columns = all(row, "musicResponsiveListItemFlexColumnRenderer").map { runs(it.optJSONObject("text")) }
            if (id.isEmpty() || columns.size < 2) return@mapNotNull null
            val info = columns[1].split(" • ")
            val time = info.lastOrNull { it.matches(Regex("\\d+:\\d{2}")) }?.split(":")
            val seconds = if (time == null) 0 else time[0].toInt() * 60 + time[1].toInt()
            Hit(id, columns[0], info.first(), seconds)
        }
    }

    fun text(videoId: String): String? {
        val next = post("next", JSONObject().put("videoId", videoId))
        val id = all(next, "browseEndpoint").map { it.optString("browseId") }
            .firstOrNull { it.startsWith("MPLY") } ?: return null
        val page = post("browse", JSONObject().put("browseId", id))
        return all(page, "musicDescriptionShelfRenderer")
            .map { runs(it.optJSONObject("description")) }.firstOrNull { it.isNotBlank() }
    }

    fun lyrics(text: String) = SpotifyColorLyrics(
        "UNSYNCED", text.lines().map { SpotifyLyricLine(0L, it.trim()) }, 0xFF3D2A2A.toInt(), -1, -1, "YouTube Music"
    )

    internal fun simple(s: String) = s.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), "").filter { it.isLetterOrDigit() }

    /** Hanya diterima kalau judul, artis, dan durasi cocok, supaya tidak tertukar lagu. */
    fun find(title: String, artist: String, seconds: Long): Hit? {
        val wanted = simple(title)
        val singer = simple(artist.substringBefore(','))
        if (wanted.isEmpty()) return null
        return search("$title $artist".trim()).firstOrNull {
            val found = simple(it.title)
            val sameTitle = found.isNotEmpty() && (found == wanted || wanted.contains(found) && singer.isEmpty() || wanted.contains(found) && wanted.contains(simple(it.artist)))
            val sameArtist = singer.isEmpty() || simple(it.artist).contains(singer) || wanted.contains(simple(it.artist))
            val sameLength = seconds <= 0 || it.seconds == 0 || kotlin.math.abs(it.seconds - seconds) <= 10
            sameTitle && sameArtist && sameLength
        }
    }
}
