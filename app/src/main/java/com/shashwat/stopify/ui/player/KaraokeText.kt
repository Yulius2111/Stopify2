package com.shashwat.stopify.ui.player

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import com.shashwat.stopify.data.SpotifyLyricLine

/** Teks baris; baris aktif yang punya suku kata terisi terang sedikit demi sedikit. */
@Composable
internal fun karaoke(line: SpotifyLyricLine, active: Boolean, positionMs: Long, color: Color): AnnotatedString {
    if (!active || line.parts.isEmpty()) return AnnotatedString(line.words.ifBlank { "\u266A" })
    // Posisi pemutar jarang diperbarui: dihaluskan per frame, maksimal 700 ms ke depan (diam saat jeda).
    var now by remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs) {
        val begin = withFrameMillis { it }
        now = positionMs
        while (now - positionMs < 700) now = positionMs + withFrameMillis { it } - begin
    }
    return buildAnnotatedString {
        line.parts.forEach { part ->
            val done = ((now - part.startMs).toFloat() / part.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
            val style = SpanStyle(
                color = color.copy(alpha = color.alpha * (0.35f + 0.65f * done)),
                fontStyle = if (part.background) FontStyle.Italic else FontStyle.Normal
            )
            if (done <= 0f || done >= 1f) {
                withStyle(style) { append(part.text) }
            } else {
                // Suku kata yang sedang dinyanyikan: terang menyapu huruf demi huruf, tepinya lembut.
                val head = done * (part.text.length + 2)
                part.text.forEachIndexed { i, letter ->
                    val lit = ((head - i) / 2f).coerceIn(0f, 1f)
                    withStyle(style.copy(color = color.copy(alpha = color.alpha * (0.35f + 0.65f * lit)))) { append(letter) }
                }
            }
        }
    }
}
