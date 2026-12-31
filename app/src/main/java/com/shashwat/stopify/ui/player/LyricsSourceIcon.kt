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

/** Lirik hanya teks: cari halamannya di LyricFind lewat browser (musik tetap jalan). */
internal fun openLyricFind(context: android.content.Context, title: String, artist: String) {
    val query = "site:lyrics.lyricfind.com $title ${artist.substringBefore(',')}"
    val url = android.net.Uri.parse("https://www.google.com/search").buildUpon()
        .appendQueryParameter("q", query).build()
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, url)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { android.widget.Toast.makeText(context, "Tidak ada browser", android.widget.Toast.LENGTH_SHORT).show() }
}
