package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** Latar gaya Apple Music: warna cover yang dikaburkan. Gambar kecil supaya ringan. */
@Composable
internal fun AppleBackdrop(coverUrl: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val request = remember(coverUrl) {
        ImageRequest.Builder(context).data(coverUrl).size(40).crossfade(500).build()
    }
    val saturate = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.4f) }) }
    Box(modifier.fillMaxSize().clipToBounds()) {
        AsyncImage(
            request, null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }.blur(70.dp),
            contentScale = ContentScale.Crop,
            colorFilter = saturate
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
    }
}


/** Lirik berwaktu lengkap; teks biasa atau yang baru sebagian disinkron tetap mode biasa. */
internal fun com.shashwat.stopify.data.SpotifyColorLyrics.isTimed(): Boolean {
    val sung = lines.filter { it.words.isNotBlank() }
    return syncType != "UNSYNCED" && sung.none { it.startTimeMs == Long.MAX_VALUE } && sung.any { it.startTimeMs > 0L }
}
