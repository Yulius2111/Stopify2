package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyLyricLine

/** Tinggi bagian atas saat antrian terbuka, dan ukuran piringan kecil di sisi kanannya. */
internal val MiniHeader = 120.dp
internal val MiniDisc = 92.dp

/**
 * Big record used as the player's backdrop. [progress] 0 = besar di atas; 1 = kecil di kanan atas
 * (antrian terbuka). Nilainya hanya dibaca saat menggambar, jadi transisinya tidak menyusun ulang layar.
 */
@Composable
internal fun RecordBackdrop(coverUrl: String?, isPlaying: Boolean, look: PlayerLook, progress: () -> Float = { 0f }) {
    val spin = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            spin.animateTo(spin.value + 360f, tween(18_000, easing = LinearEasing))
            spin.snapTo(spin.value % 360f)
        }
    }
    val arm by animateFloatAsState(if (isPlaying) 0f else -12f, tween(450), label = "arm")
    val ripple = rememberRippleMotion(isPlaying)
    val vinyl = lerp(look.background, look.accent, 0.22f)
    val rim = lerp(look.background, look.accent, 0.46f)
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val bigRadius = w * 0.575f
        val bigCenter = Offset(w * 0.63f, h * 0.165f)
        val smallRadius = with(density) { MiniDisc.toPx() / 2 }
        val smallCenter = Offset(
            w - with(density) { 20.dp.toPx() } - smallRadius,
            statusTop + with(density) { MiniHeader.toPx() / 2 }
        )
        fun center(p: Float) = androidx.compose.ui.geometry.lerp(bigCenter, smallCenter, p)
        fun radius(p: Float) = bigRadius + (smallRadius - bigRadius) * p
        // cover mengisi lebih banyak bagian piringan saat kecil
        fun label(p: Float) = radius(p) * 2f * (0.54f + 0.16f * p)
        val fullLabel = label(0f)

        Canvas(Modifier.fillMaxSize()) {
            val p = progress()
            drawRecord(center(p), radius(p), vinyl, rim, shine = 1f - p)
        }

        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - progress() * 1.6f).coerceIn(0f, 1f) }) {
            val p = progress()
            if (p < 0.625f) drawCoverRipple(center(p), label(p) / 2, lerp(look.accent, Color.White, 0.25f), spin.value, ripple)
        }

        // Satu gambar yang sama digeser dan diperkecil, sambil tetap berputar.
        Box(
            Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .requiredSize(with(density) { fullLabel.toDp() })
                .graphicsLayer {
                    val p = progress()
                    val c = center(p)
                    translationX = c.x - fullLabel / 2
                    translationY = c.y - fullLabel / 2
                    scaleX = label(p) / fullLabel
                    scaleY = scaleX
                    rotationZ = spin.value
                    shape = CircleShape
                    clip = true
                }
                .background(look.background)
        ) {
            if (!coverUrl.isNullOrEmpty()) {
                AsyncImage(coverUrl, "Album cover", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }

        // Tonearm, resting on the record while playing; hilang lebih dulu saat piringan mengecil.
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - progress() * 4f).coerceIn(0f, 1f) }) {
            val y = bigCenter.y
            val pivot = Offset(w * 0.98f, 0f)
            rotate(arm, pivot) {
                val path = Path().apply {
                    moveTo(w * 0.98f, -w * 0.02f)
                    lineTo(w * 0.93f, y + w * 0.12f)
                    lineTo(w * 0.82f, y + w * 0.29f)
                }
                drawPath(path, Color.White, style = Stroke(w * 0.016f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Offset(w * 0.805f, y + w * 0.315f)
                val hw = w * 0.044f
                val hh = w * 0.082f
                rotate(34f, head) {
                    drawRoundRect(Color.White, head - Offset(hw / 2, hh / 2), Size(hw, hh), CornerRadius(hw / 2))
                }
            }
        }
    }
}

/** Large lyrics straight on the background; the line being sung stays near the middle. */
@Composable
internal fun StageLyrics(
    lines: List<SpotifyLyricLine>,
    synced: Boolean,
    loading: Boolean,
    positionMs: Long,
    accent: Color,
    onSeek: (Long) -> Unit,
    onFind: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
            else Text(
                "No lyrics · tap to search",
                color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(accent.copy(alpha = 0.14f))
                    .clickable(onClick = onFind).padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }
        return
    }
    val active = if (synced) lines.indexOfLast { it.startTimeMs <= positionMs } else -1
    val state = rememberLazyListState()
    LaunchedEffect(lines, active) {
        val height = state.layoutInfo.viewportSize.height
        state.animateScrollToItem(active.coerceAtLeast(0), -(height * 0.14f).toInt())
    }
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(top = 16.dp, bottom = 120.dp),
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 0.18f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        itemsIndexed(lines) { i, line ->
            val current = i == active
            Row(
                Modifier.fillMaxWidth().clickable(enabled = synced) { onSeek(line.startTimeMs) }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (current) {
                    Box(Modifier.width(4.dp).height(28.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    line.words.ifBlank { "♪" },
                    color = Color.White.copy(alpha = if (current) 1f else 0.55f),
                    fontSize = if (current) 25.sp else 20.sp,
                    lineHeight = if (current) 31.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
