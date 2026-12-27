package com.shashwat.stopify.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/** Pencocokan lagu Spotify ke YouTube Music ala spotDL: ISRC, durasi, judul, dan artis. */
object YtMatcher {
    data class Hit(val videoId: String, val title: String, val info: String, val seconds: Int)

    private val DURATION = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})""")
    private val VARIANTS = listOf("live", "remix", "karaoke", "instrumental", "cover", "sped up", "slowed", "nightcore", "reverb", "8d", "acoustic")

    fun parse(json: JSONObject): List<Hit> {
        val out = mutableListOf<Hit>()
        walk(json) { item ->
            val videoId = item.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            val columns = item.optJSONArray("flexColumns") ?: return@walk
            val title = columnText(columns, 0)
            val info = (1 until columns.length()).joinToString(" • ") { columnText(columns, it) }
            val seconds = info.split("•").mapNotNull { seconds(it.trim()) }.firstOrNull() ?: 0
            if (videoId.isNotEmpty() && title.isNotEmpty()) out.add(Hit(videoId, title, info, seconds))
        }
        return out
    }

    private fun walk(node: Any?, found: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> node.keys().forEach { key ->
                val child = node.opt(key)
                if (key == "musicResponsiveListItemRenderer" && child is JSONObject) found(child) else walk(child, found)
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), found)
        }
    }

    private fun columnText(columns: JSONArray, index: Int): String {
        val runs = columns.optJSONObject(index)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun seconds(text: String): Int? {
        val m = DURATION.matchEntire(text) ?: return null
        val (h, min, s) = m.destructured
        return (h.toIntOrNull() ?: 0) * 3600 + min.toInt() * 60 + s.toInt()
    }

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

    /** Judul tanpa keterangan tambahan seperti "(feat. X)" atau "- Remastered 2011". */
    fun coreTitle(title: String): String =
        normalize(title.replace(Regex("""\(.*?\)|\[.*?]"""), " ").substringBefore(" - ")).ifEmpty { normalize(title) }

    /** Nilai kecocokan; null berarti ditolak. */
    fun score(hit: Hit, name: String, artist: String, durationMs: Long): Int? {
        val wanted = (durationMs / 1000).toInt()
        val diff = if (wanted > 0 && hit.seconds > 0) abs(hit.seconds - wanted) else null
        if (diff != null && diff > 15) return null

        val info = " ${normalize(hit.info)} "
        val title = " ${normalize(hit.title)} "
        val artists = artist.split(",", "&").map { normalize(it) }.filter { it.isNotEmpty() }
        val artistHits = artists.count { info.contains(" $it ") || title.contains(" $it ") }
        if (artists.isNotEmpty() && artistHits == 0) return null

        val words = coreTitle(name).split(" ")
        val found = words.count { title.contains(" $it ") }
        if (found * 3 < words.size * 2) return null

        val original = " ${normalize(name)} "
        val wrongVariant = VARIANTS.any { title.contains(" $it ") != original.contains(" $it ") }

        var total = found * 40 / words.size + artistHits * 20
        total += when {
            diff == null -> 0
            diff <= 3 -> 40
            diff <= 8 -> 20
            else -> 0
        }
        if (wrongVariant) total -= 50
        return total.takeIf { it > 0 }
    }

    fun best(hits: List<Hit>, name: String, artist: String, durationMs: Long): Hit? =
        hits.mapNotNull { hit -> score(hit, name, artist, durationMs)?.let { hit to it } }
            .maxByOrNull { it.second }?.first
}
