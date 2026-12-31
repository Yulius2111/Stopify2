package com.shashwat.stopify.data

/** Judul video YouTube yang acak diurai dulu menjadi judul dan artis sebelum dipakai mencari. */
object SongName {
    private val NOISE = "official|video|audio|lyrics?|lirik|m/?v|klip|clip|visuali[sz]er|karaoke|cover|live|full|hd|4k|terbaru"
    private val BRACKET = Regex("(?i)[(\\[【][^)\\]】]*\\b($NOISE)\\b[^)\\]】]*[)\\]】]")
    private val LOOSE = Regex("(?i)\\b(official\\s+(music\\s+)?(video|audio|lyrics?(\\s+video)?|mv)|(music|lyrics?)\\s+video|video\\s+(klip|clip|lirik|lyrics?)|official\\s+mv)\\b")
    // Nama kanal seperti ini biasanya label, bukan penyanyi.
    private val LABEL = Regex("(?i)\\b(entertainment|records?|music|musik|production|pro|official|channel|management|studio|media|nagaswara|indonesia)\\b")

    private fun simple(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** Kemungkinan (judul, artis), yang paling yakin di depan. Lagu Spotify dibiarkan apa adanya. */
    fun candidates(track: SpotifyTrack): List<SpotifyTrack> {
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
