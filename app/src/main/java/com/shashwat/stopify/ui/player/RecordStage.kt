package com.shashwat.stopify.ui.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import com.shashwat.stopify.data.SpotifyLyricLine

/** Tinggi bagian atas saat antrian terbuka, dan ukuran piringan kecil di sisi kanannya. */
internal val MiniHeader = 120.dp
internal val MiniDisc = 92.dp

/**
 * Big record used as the player's backdrop. [progress] 0 = besar di atas; 1 = kecil di kanan atas
 * (antrian terbuka). Nilainya hanya dibaca saat menggambar, jadi transisinya tidak menyusun ulang layar.
 */
@Composable
internal fun RecordBackdrop(trackId: String, coverUrl: String?, isPlaying: Boolean, look: PlayerLook, fraction: Float, discText: DiscText, progress: () -> Float) {
    val spin = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            spin.animateTo(spin.value + 360f, tween(18_000, easing = LinearEasing))
            spin.snapTo(spin.value % 360f)
        }
    }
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
            val time = ripple.time.floatValue
            // Goyangan memudar saat piringan mengecil ke antrian.
            val wobble = discWobble(time, radius(p)) * (1f - p)
            drawRecord(center(p) + wobble, radius(p), vinyl, rim, shine = 1f - p, sway = discSway(time))
        }

        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - progress() * 1.6f).coerceIn(0f, 1f) }) {
            val p = progress()
            if (p < 0.625f) drawCoverRipple(center(p), label(p) / 2, lerp(look.accent, Color.White, 0.25f), spin.value, ripple)
        }

        Canvas(Modifier.fillMaxSize()) {
            val p = progress()
            val wobble = discWobble(ripple.time.floatValue, radius(p)) * (1f - p)
            drawDiscText(center(p) + wobble, radius(p), spin.value, discText, look.accent, (1f - p * 1.6f).coerceIn(0f, 1f))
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

        // Ganti lagu: ujung tangkai keluar dulu dari piringan, baru masuk lagi ke awal.
        val arm = remember { Animatable(fraction) }
        var settledTrack by remember { mutableStateOf(trackId) }
        val swapping = trackId != settledTrack
        LaunchedEffect(trackId) {
            if (trackId != settledTrack) {
                arm.animateTo(1.35f, tween(350))
                arm.animateTo(0f, tween(500))
                settledTrack = trackId
            }
        }
        LaunchedEffect(fraction, swapping) {
            if (!swapping) arm.animateTo(fraction, tween(200))
        }

        // Satu tangkai utuh, berporos tepat di tepi kanan layar: pangkalnya diam, ujungnya berayun.
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - progress() * 4f).coerceIn(0f, 1f) }) {
            val pivot = Offset(w, bigCenter.y + w * 0.399f)
            val head = Offset(w * 0.525f, pivot.y + w * 0.041f)
            rotate(10.8f - 21.8f * arm.value, pivot) {
                val path = Path().apply {
                    moveTo(head.x, head.y)
                    lineTo(w * 0.715f, pivot.y + w * 0.061f)
                    lineTo(w * 1.02f, pivot.y - w * 0.004f)
                }
                drawPath(path, Color.White, style = Stroke(w * 0.016f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val hw = w * 0.082f
                val hh = w * 0.044f
                rotate(8f, head) {
                    drawRoundRect(Color.White, head - Offset(hw / 2, hh / 2), Size(hw, hh), CornerRadius(hh / 2))
                }
            }
        }
    }
}

/** Tarik ujung tangkai ke bawah (maju) atau ke atas (mundur). */
@Composable
internal fun ArmSeek(fraction: Float, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val top = constraints.maxHeight * 0.165f
        val density = LocalDensity.current
        val now by rememberUpdatedState(fraction)
        val drag by rememberUpdatedState(onDrag)
        val done by rememberUpdatedState(onDone)
        Box(
            Modifier
                .offset { IntOffset((width * 0.43f).toInt(), (top + width * 0.31f).toInt()) }
                .size(with(density) { (width * 0.22f).toDp() }, with(density) { (width * 0.26f).toDp() })
                .pointerInput(width) {
                    var value = 0f
                    detectVerticalDragGestures(
                        onDragStart = { value = now; drag(value) },
                        onDragEnd = { done() },
                        onDragCancel = { done() },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            value = (value + dy / (width * 0.18f)).coerceIn(0f, 1f)
                            drag(value)
                        }
                    )
                }
        )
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
    modifier: Modifier = Modifier,
    apple: Boolean = false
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
    val browsing by state.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(lines, active) {
        val height = state.layoutInfo.viewportSize.height
        val top = (height * 0.14f).toInt()
        if (apple) state.appleScroll(active.coerceAtLeast(0), top)
        else state.animateScrollToItem(active.coerceAtLeast(0), -top)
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
            InterludeDots(lines, i, positionMs)
            val current = i == active
            Row(
                Modifier.fillMaxWidth().clickable(enabled = synced) { onSeek(line.startTimeMs) }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (current && !apple) {
                    Box(Modifier.width(4.dp).height(28.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    karaoke(line, current, positionMs, voiceColor(line, Color.White)),
                    textAlign = voiceAlign(line),
                    color = voiceColor(line, Color.White).copy(alpha = if (current || apple) 1f else 0.55f),
                    fontSize = if (apple) 27.sp else if (current) 25.sp else 20.sp,
                    lineHeight = if (apple) 33.sp else if (current) 31.sp else 26.sp,
                    fontWeight = if (apple) FontWeight.ExtraBold else FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                        .then(if (apple) Modifier.appleLine(i - active, browsing, line.secondVoice) else Modifier)
                )
            }
        }
    }
}
