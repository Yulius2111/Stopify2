package com.shashwat.stopify.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Judul video YouTube yang acak diurai dulu menjadi judul dan artis sebelum dipakai mencari. */
object SongName {
    private val NOISE = "official|video|audio|lyrics?|lirik|m/?v|klip|clip|visuali[sz]er|karaoke|cover|live|full|hd|4k|terbaru"
    private val BRACKET = Regex("(?i)[(\\[【][^)\\]】]*\\b($NOISE)\\b[^)\\]】]*[)\\]】]")
    private val LOOSE = Regex("(?i)\\b(official\\s+(music\\s+)?(video|audio|lyrics?(\\s+video)?|mv)|(music|lyrics?)\\s+video|video\\s+(klip|clip|lirik|lyrics?)|official\\s+mv)\\b")
    // Nama kanal seperti ini biasanya label, bukan penyanyi.
    private val LABEL = Regex("(?i)\\b(entertainment|records?|music|musik|production|pro|official|channel|management|studio|media|nagaswara|indonesia)\\b")

    private fun simple(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    // Hasil iTunes dan YouTube Music per lagu, diingat selama aplikasi terbuka.
    private val online = java.util.concurrent.ConcurrentHashMap<String, List<SpotifyTrack>>()
    private val lock = Mutex()

    /** Urutan: iTunes, YouTube Music (ID video), pengurai judul, nama asli. Lagu Spotify dibiarkan. */
    fun candidates(track: SpotifyTrack): List<SpotifyTrack> =
        (online[track.id].orEmpty() + parsed(track)).distinct()

    /** Tanya sumber online sekali per lagu. Panggil sebelum [candidates]. */
    suspend fun prepare(track: SpotifyTrack) {
        if (track.uri.startsWith("spotify:")) return
        lock.withLock {
            if (online.containsKey(track.id)) return
            withContext(Dispatchers.IO) {
                val apple = runCatching { itunes(track) }
                val ytm = runCatching { youtubeMusic(track) }
                val found = listOfNotNull(apple.getOrNull(), ytm.getOrNull())
                // Gagal karena jaringan tidak diingat, supaya dicoba lagi nanti.
                if (found.isNotEmpty() || (apple.isSuccess && ytm.isSuccess)) online[track.id] = found
            }
        }
    }

    private fun itunes(track: SpotifyTrack): SpotifyTrack? {
        val guess = parsed(track).first()
        val term = URLEncoder.encode("${guess.name} ${guess.artist}".trim(), "UTF-8")
        val c = URL("https://itunes.apple.com/search?media=music&entity=song&country=ID&limit=10&term=$term")
            .openConnection() as HttpURLConnection
        val body = try {
            c.connectTimeout = 3_000
            c.readTimeout = 4_000
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
        val results = JSONObject(body).getJSONArray("results")
        val raw = simple(track.name + " " + track.artist)
        val seconds = track.durationMs / 1000
        return (0 until results.length()).map { results.getJSONObject(it) }.firstOrNull {
            val title = simple(it.optString("trackName").substringBefore(" (").substringBefore(" - "))
            val artist = simple(it.optString("artistName").substringBefore(',').substringBefore('&'))
            val gap = if (seconds > 0) kotlin.math.abs(it.optLong("trackTimeMillis") / 1000 - seconds) else 99L
            // Judul harus ada di nama aslinya; artisnya juga, atau durasinya nyaris sama.
            title.isNotEmpty() && raw.contains(title) && (artist.isNotEmpty() && raw.contains(artist) && gap <= 20 || gap <= 3)
        }?.let { track.copy(name = it.getString("trackName"), artist = it.getString("artistName")) }
    }

    /** Judul dan artis resmi dari YouTube Music; video unggahan biasa diabaikan. */
    private fun youtubeMusic(track: SpotifyTrack): SpotifyTrack? {
        if (!track.uri.startsWith("youtube:track:")) return null
        val id = track.uri.substringAfterLast(':')
        val next = YtmLyrics.post("next", JSONObject().put("videoId", id))
        val item = YtmLyrics.all(next, "playlistPanelVideoRenderer").firstOrNull { it.optString("videoId") == id } ?: return null
        val kind = item.toString()
        if ("MUSIC_VIDEO_TYPE_ATV" !in kind && "MUSIC_VIDEO_TYPE_OMV" !in kind) return null
        val title = YtmLyrics.runs(item.optJSONObject("title"))
        val artist = YtmLyrics.runs(item.optJSONObject("longBylineText")).substringBefore(" • ")
        return if (title.isBlank() || artist.isBlank()) null else track.copy(name = title, artist = artist)
    }

    private fun parsed(track: SpotifyTrack): List<SpotifyTrack> {
        if (track.uri.startsWith("spotify:")) return listOf(track)
        val channel = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty()
            .replace(Regex("(?i)\\s*-\\s*topic$|vevo$|\\s+official$"), "").trim()
        val cleaned = LyricsFinder.clean(track.name)
            .replace(BRACKET, " ").replace(LOOSE, " ").replace(Regex("#\\S+"), " ")
            .replace(Regex("[\"“”]"), " ").replace(Regex("\\s+"), " ").trim()
        // Bagian setelah "|" atau "//" biasanya keterangan tambahan.
        val main = cleaned.split("|", "//").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: cleaned
        val parts = main.split(Regex("\\s+[-–—~]\\s+|\\s*[–—]\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
        val singer = if (LABEL.containsMatchIn(channel)) "" else channel
        fun make(title: String, artist: String) = track.copy(
            name = title.replace(Regex("(?i)\\s+(feat|ft)\\.?\\s.*$"), "").trim(' ', '-', ':').ifBlank { track.name },
            artist = artist.replace(Regex("(?i)\\s+(feat|ft)\\.?\\s.*$"), "").trim(' ', '-', ':')
        )
        if (parts.size < 2) return listOf(make(main, singer), track).distinct()
        val (left, right) = parts
        val who = simple(channel)
        fun isChannel(text: String) = who.isNotEmpty() && simple(text).isNotEmpty() &&
            (who.contains(simple(text)) || simple(text).contains(who))
        // Umumnya "Artis - Judul"; dibalik kalau kanalnya cocok dengan sisi kanan.
        val first = if (isChannel(right)) make(left, right) else make(right, left)
        val second = if (isChannel(right)) make(right, left) else make(left, right)
        return listOf(first, second, track).distinct()
    }
}
