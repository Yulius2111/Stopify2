package com.shashwat.stopify.ui.player

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shashwat.stopify.data.SpotifyColorLyrics

private val Sung = Color(0xFFFFD60A)

/** Lirik punya waktu per baris, jadi bisa berjalan. */
internal fun SpotifyColorLyrics.canRun(): Boolean =
    syncType != "UNSYNCED" && lines.isNotEmpty() && lines.none { it.words.isNotBlank() && it.startTimeMs == Long.MAX_VALUE }

/** Satu kalimat ala karaoke: putih, lalu tersapu kuning mengikuti lagu. */
@Composable
internal fun VideoKaraokeLine(lyrics: SpotifyColorLyrics, positionMs: Long, modifier: Modifier) {
    // Posisi pemutar jarang diperbarui: dihaluskan per frame, maksimal 700 ms ke depan (diam saat jeda).
    var now by remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs) {
        val begin = withFrameMillis { it }
        now = positionMs
        while (now - positionMs < 700) now = positionMs + withFrameMillis { it } - begin
    }
    val index = lyrics.lines.indexOfLast { it.startTimeMs <= now }
    val line = lyrics.lines.getOrNull(index) ?: return
    val words = line.words.trim()
    if (words.isEmpty() || words == "\u266A") return

    val next = lyrics.lines.getOrNull(index + 1)?.startTimeMs ?: (line.startTimeMs + 6_000L)
    // Tanpa waktu per suku kata, lama nyanyi diperkirakan dari panjang kalimat.
    val length = if (line.endTimeMs > line.startTimeMs) line.endTimeMs - line.startTimeMs
        else minOf(next - line.startTimeMs, words.length * 130L + 800L)
    // Jeda panjang antar bait: kalimat lama disembunyikan.
    if (now > line.startTimeMs + length + 2_500L) return

    val text = buildAnnotatedString {
        fun sweep(part: String, done: Float) {
            val head = done * (part.length + 2)
            part.forEachIndexed { i, letter ->
                withStyle(SpanStyle(color = lerp(Color.White, Sung, ((head - i) / 2f).coerceIn(0f, 1f)))) { append(letter) }
            }
        }
        if (line.parts.isEmpty()) {
            sweep(words, ((now - line.startTimeMs).toFloat() / length.coerceAtLeast(1)).coerceIn(0f, 1f))
        } else line.parts.forEach { part ->
            sweep(part.text, ((now - part.startMs).toFloat() / part.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f))
        }
    }
    Text(
        text,
        modifier.fillMaxWidth().padding(horizontal = 32.dp),
        style = TextStyle(
            fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            shadow = Shadow(Color.Black, Offset(2f, 2f), 10f)
        )
    )
}
