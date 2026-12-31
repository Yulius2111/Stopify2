package com.shashwat.stopify.data

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

/** Parser lirik (TTML, Lyricsfile, LRC) dan saringan kualitasnya. */
internal object LyricsParsers {
    /** "1.2", "0:01.2", "1:02:03.4", "1.5s", "500ms" menjadi milidetik; -1 kalau tidak terbaca. */
    fun time(text: String): Long {
        val t = text.trim()
        if (t.endsWith("ms")) return t.dropLast(2).toDoubleOrNull()?.toLong() ?: -1L
        var seconds = 0.0
        for (piece in t.removeSuffix("s").split(':')) seconds = seconds * 60 + (piece.toDoubleOrNull() ?: return -1L)
        return Math.round(seconds * 1000)
    }

    private fun Node.children(): List<Node> = (0 until childNodes.length).map { childNodes.item(it) }

    fun ttml(body: String): List<SpotifyLyricLine> {
        if (body.contains("<!DOCTYPE", ignoreCase = true)) return emptyList()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(body.byteInputStream())
        val agents = doc.getElementsByTagName("ttm:agent")
        val groups = (0 until agents.length).map { agents.item(it) as Element }
            .filter { it.getAttribute("type") == "group" }.map { it.getAttribute("xml:id") }.toSet() + "v1000"
        var lead: String? = null
        val paragraphs = doc.getElementsByTagName("p")
        return (0 until paragraphs.length).mapNotNull { i ->
            val p = paragraphs.item(i) as Element
            val start = time(p.getAttribute("begin"))
            if (start < 0) return@mapNotNull null
            val main = mutableListOf<LyricPart>()
            val back = mutableListOf<LyricPart>()
            val loose = StringBuilder()
            fun space(into: MutableList<LyricPart>) {
                val last = into.lastOrNull() ?: return
                if (!last.text.endsWith(" ")) into[into.lastIndex] = last.copy(text = last.text + " ")
            }
            fun walk(node: Node, background: Boolean) {
                val into = if (background) back else main
                for (child in node.children()) {
                    if (child is Element) {
                        val role = child.getAttribute("ttm:role")
                        if (role == "x-translation" || role == "x-roman") continue
                        val begin = time(child.getAttribute("begin"))
                        val timed = begin >= 0 && child.children().none { it is Element }
                        if (timed) {
                            val end = time(child.getAttribute("end")).coerceAtLeast(begin)
                            val text = child.textContent.replace(Regex("\\s+"), " ")
                            if (text.isNotBlank()) into.add(LyricPart(begin, end - begin, text, background))
                        } else walk(child, background || role == "x-bg")
                    } else if (child.nodeType == Node.TEXT_NODE) {
                        val text = child.nodeValue.orEmpty()
                        if (text.isBlank()) { if (text.isNotEmpty()) space(into) } else loose.append(text)
                    }
                }
            }
            walk(p, false)
            if (back.isNotEmpty()) space(main)
            val parts = (main + back).toMutableList()
            if (parts.isNotEmpty()) {
                parts[0] = parts[0].copy(text = parts[0].text.trimStart())
                parts[parts.lastIndex] = parts.last().copy(text = parts.last().text.trimEnd())
            }
            val words = if (parts.isEmpty()) loose.toString().trim() else parts.joinToString("") { it.text }
            val singer = p.getAttribute("ttm:agent")
            val solo = singer.isNotEmpty() && singer !in groups
            if (solo && lead == null) lead = singer
            val end = time(p.getAttribute("end")).coerceAtLeast(start)
            SpotifyLyricLine(start, words, end, parts, solo && singer != lead)
        }.sortedBy { it.startTimeMs }
    }

    /** Lyricsfile (YAML) milik LRCLIB. */
    fun lyricsfile(body: String): List<SpotifyLyricLine> {
        val root = Load(LoadSettings.builder().build()).loadFromString(body) as? Map<*, *> ?: return emptyList()
        val rows = (root["lines"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        fun ms(map: Map<*, *>?, key: String) = (map?.get(key) as? Number)?.toLong()
        return rows.mapIndexedNotNull { i, row ->
            val start = ms(row, "start_ms") ?: return@mapIndexedNotNull null
            val end = ms(row, "end_ms") ?: ms(rows.getOrNull(i + 1), "start_ms") ?: (start + 4000)
            val words = (row["words"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            val parts = words.mapIndexedNotNull { j, word ->
                val begin = ms(word, "start_ms") ?: return@mapIndexedNotNull null
                val until = ms(word, "end_ms") ?: ms(words.getOrNull(j + 1), "start_ms") ?: end
                LyricPart(begin, (until - begin).coerceAtLeast(0), word["text"]?.toString().orEmpty())
            }
            val text = if (parts.isEmpty()) row["text"]?.toString().orEmpty().trim()
            else parts.joinToString("") { it.text }.trimEnd()
            SpotifyLyricLine(start, text, end, parts)
        }.sortedBy { it.startTimeMs }
    }

    /** LRC biasa, hanya per baris; tag per kata diabaikan. */
    fun lrc(body: String): List<SpotifyLyricLine> {
        val stamp = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]")
        return body.lines().flatMap { row ->
            val stamps = stamp.findAll(row).toList()
            val words = row.replace(stamp, "").replace(Regex("<\\d+:[\\d.]+>"), "").trim()
            stamps.map { SpotifyLyricLine(time(it.groupValues[1] + ":" + it.groupValues[2]), words) }
        }.sortedBy { it.startTimeMs }
    }

    /** 2 = per kata/suku kata, 1 = per baris, 0 = tidak layak dipakai. */
    fun level(lines: List<SpotifyLyricLine>, durationMs: Long): Int {
        val sung = lines.filter { it.words.isNotBlank() }
        if (sung.size < 3 || sung.all { it.startTimeMs == 0L }) return 0
        if (lines.zipWithNext().any { (a, b) -> b.startTimeMs < a.startTimeMs }) return 0
        if (durationMs > 0 && sung.last().startTimeMs > durationMs + 3000) return 0
        // Per kata harus mencakup hampir semua baris, dan benar-benar lebih halus dari per baris.
        val timed = sung.count { it.parts.isNotEmpty() }
        val detailed = sung.count { it.parts.size > 1 }
        return if (timed >= sung.size * 0.8 && detailed >= sung.size * 0.5) 2 else 1
    }
}
