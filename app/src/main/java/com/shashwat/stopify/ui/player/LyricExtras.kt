package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.SpotifyLyricLine

/** Warna penyanyi kedua. */
private val DuetColor = Color(0xFFFFD58A)

internal fun voiceColor(line: SpotifyLyricLine, normal: Color) = if (line.secondVoice) DuetColor else normal

internal fun voiceAlign(line: SpotifyLyricLine) = if (line.secondVoice) TextAlign.End else TextAlign.Start

/** Tiga titik yang terisi selama intro atau jeda musik sebelum baris [index]. */
@Composable
internal fun InterludeDots(lines: List<SpotifyLyricLine>, index: Int, positionMs: Long) {
    val next = lines[index].startTimeMs
    if (next <= 0L || next == Long.MAX_VALUE) return
    val previous = lines.getOrNull(index - 1)
    val from = when {
        previous == null -> 0L
        previous.words.isBlank() || previous.words.trim() == "\u266A" -> previous.startTimeMs
        previous.endTimeMs > 0L -> previous.endTimeMs
        else -> return
    }
    if (next - from < 5_000L || positionMs < from || positionMs >= next) return
    val progress = (positionMs - from).toFloat() / (next - from)
    Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(3) { dot ->
            val fill by animateFloatAsState(if (progress > dot / 3f) 1f else 0f, label = "dot")
            Box(
                Modifier.size(12.dp)
                    .graphicsLayer {
                        alpha = 0.25f + 0.75f * fill
                        scaleX = 1f + 0.25f * fill
                        scaleY = 1f + 0.25f * fill
                    }
                    .background(Color.White, CircleShape)
            )
        }
    }
}
