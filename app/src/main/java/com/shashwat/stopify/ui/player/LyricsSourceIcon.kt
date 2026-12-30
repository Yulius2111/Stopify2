package com.shashwat.stopify.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.shashwat.stopify.R

/** Ikon sumber lirik: Lyrics+ (default) atau lirik biasa, berganti memudar. */
@Composable
internal fun LyricsSourceIcon(plus: Boolean, modifier: Modifier, tint: Color = Color.White.copy(alpha = 0.85f)) {
    Crossfade(plus, modifier.semantics { contentDescription = "Lyrics+" }, tween(600), label = "lyricsSource") { on ->
        Image(
            painterResource(if (on) R.drawable.ic_lyrics_plus else R.drawable.ic_lyrics_normal),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            colorFilter = ColorFilter.tint(tint)
        )
    }
}

/** Latar bulat tombol lirik, memudar seirama dengan ikonnya. */
@Composable
internal fun lyricsButtonColor(plus: Boolean): Color {
    val color by animateColorAsState(Color.Gray.copy(alpha = if (plus) 0.35f else 0f), tween(600), label = "lyricsButton")
    return color
}
