package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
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

/**
 * Tampilan satu baris: baris aktif tajam dan terang, baris lain makin redup dan kabur
 * sesuai jaraknya. [distance] = indeks baris dikurangi indeks aktif. Saat digulir jari ([browsing])
 * semua baris jadi tajam supaya terbaca.
 */
@Composable
internal fun Modifier.appleLine(distance: Int, browsing: Boolean, end: Boolean): Modifier {
    val away = kotlin.math.abs(distance)
    val alpha by animateFloatAsState(
        when {
            distance == 0 -> 1f
            browsing -> 0.55f
            distance < 0 -> 0.2f
            else -> (0.46f - 0.08f * away).coerceAtLeast(0.18f)
        },
        tween(400), label = "lineAlpha"
    )
    val radius by animateDpAsState(
        if (distance == 0 || browsing) 0.dp else (1.5f * away + if (distance < 0) 1f else 0f).coerceAtMost(7f).dp,
        tween(400), label = "lineBlur"
    )
    val scale by animateFloatAsState(
        if (distance == 0) 1f else 0.95f,
        spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow), label = "lineScale"
    )
    val layered = graphicsLayer {
        this.alpha = alpha
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(if (end) 1f else 0f, 0.5f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
    return if (radius > 0.dp) layered.blur(radius, BlurredEdgeTreatment.Unbounded) else layered
}

/** Gulir lembut ala pegas; [top] = jarak baris aktif dari tepi atas daftar (px). */
internal suspend fun LazyListState.appleScroll(index: Int, top: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) animateScrollToItem(index, -top)
    else animateScrollBy((item.offset - top).toFloat(), spring(dampingRatio = 0.9f, stiffness = 90f))
}
