package com.shashwat.stopify.data

import java.io.File
import kotlin.math.abs

/** ID pengganti untuk catatan lama yang tidak menyimpan ID. */
internal fun idFromUri(uri: String): String =
    if (uri.startsWith("youtube:")) "yt_" + uri.substringAfterLast(':') else uri.substringAfterLast(':')

/** Satu identitas lagu untuk semua pintu masuk (YouTube, Spotify, Liked, file lokal). */
object SongKey {
    private fun simple(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** Judul dan artis dirapikan: "Kotak - Masih Cinta (Official Video)" menjadi "Masih Cinta" / "Kotak". */
    fun tidy(track: SpotifyTrack): SpotifyTrack {
        var artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty()
            .replace(Regex("(?i)\\s*-\\s*topic$|vevo$|\\s+official$"), "").trim()
        var title = LyricsFinder.clean(track.name).substringBefore(" | ").trim()
        val parts = title.split(" - ", limit = 2)
        if (parts.size == 2) {
            val (left, right) = parts.map { it.trim() }
            val who = simple(artist)
            fun isArtist(text: String) = who.isNotEmpty() && simple(text).isNotEmpty() &&
                (who.contains(simple(text)) || simple(text).contains(who))
            if (isArtist(left)) { title = right; artist = left }
            else if (isArtist(right)) { title = left; artist = right }
        }
        return track.copy(name = title.ifBlank { track.name }, artist = artist.ifBlank { track.artist })
    }

    private fun prefix(track: SpotifyTrack): String? {
        val t = tidy(track)
        val title = simple(t.name.replace(Regex("\\(.*?\\)|\\[.*?]"), ""))
        val artist = simple(t.artist.substringBefore(',').substringBefore('&'))
        if (title.isEmpty() || artist.isEmpty() || track.durationMs <= 0) return null
        return "song~${artist.take(30)}~${title.take(50)}~"
    }

    /** File bersama lagu ini dengan durasi yang hampir sama (selisih maks. 4 detik), kalau ada. */
    fun existing(folder: File, track: SpotifyTrack): File? {
        val start = prefix(track) ?: return null
        val seconds = track.durationMs / 1000
        return folder.listFiles()?.firstOrNull {
            it.name.startsWith(start) &&
                abs((it.name.removePrefix(start).removeSuffix(".json").toLongOrNull() ?: -99L) - seconds) <= 4
        }
    }

    fun target(folder: File, track: SpotifyTrack): File? =
        existing(folder, track) ?: prefix(track)?.let { File(folder, "$it${track.durationMs / 1000}.json") }
}
