package com.shashwat.stopify.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Ikon sumber lirik: baris teks (biasa) atau baris teks dengan tanda plus (Lyrics+), berganti memudar. */
@Composable
internal fun LyricsSourceIcon(plus: Boolean, modifier: Modifier, tint: Color = Color.White.copy(alpha = 0.85f)) {
    Crossfade(plus, modifier.semantics { contentDescription = "Lyrics+" }, tween(350), label = "lyricsSource") { on ->
        Canvas(Modifier.fillMaxSize()) {
            val u = size.minDimension / 24f
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 2.2f * u, StrokeCap.Round)
            line(4f, 7f, if (on) 12f else 20f, 7f)
            line(4f, 12f, if (on) 11f else 17f, 12f)
            line(4f, 17f, 14f, 17f)
            if (on) {
                line(18f, 5f, 18f, 13f)
                line(14f, 9f, 22f, 9f)
            }
        }
    }
}
