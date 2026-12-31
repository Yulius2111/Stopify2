package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.shashwat.stopify.R

/** Tombol sumber lirik: terang kalau bisa ditekan, redup kalau otomatis sudah dapat per kata. */
@Composable
internal fun LyricsSourceIcon(enabled: Boolean, modifier: Modifier) {
    val alpha by animateFloatAsState(if (enabled) 0.95f else 0.3f, tween(600), label = "lyricsSource")
    Image(
        painterResource(R.drawable.ic_lyrics_normal),
        contentDescription = "Sumber lirik",
        modifier = modifier,
        colorFilter = ColorFilter.tint(Color.White),
        alpha = alpha
    )
}
