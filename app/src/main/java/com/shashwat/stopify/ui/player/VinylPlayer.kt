package com.shashwat.stopify.ui.player

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyLyricLine
import kotlin.math.acos
import kotlin.math.hypot

private val Vinyl = Color(0xFF454067)
private val Rim = Color(0xFF69668A)
private val Idle = Color.White.copy(alpha = 0.18f)
private val SyncOnColor = Color(0xFF3DDC84)

/** Landscape player: a spinning record on the left, lyrics and transport on the right. */
@Composable
internal fun VinylLandscapePlayer(
    coverUrl: String?,
    discText: DiscText,
    look: PlayerLook,
    lines: List<SpotifyLyricLine>,
    lyricsLoading: Boolean,
    synced: Boolean,
    canSync: Boolean,
    trackId: String,
    fraction: Float,
    paused: Boolean,
    positionMs: Long,
    isPlaying: Boolean,
    animate: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onCollapse: () -> Unit,
    onVideo: () -> Unit,
    videoSearching: Boolean,
    onPeek: () -> Unit,
    onStamp: (Int) -> Unit,
    onFindLyrics: () -> Unit,
    badge: (@Composable () -> Unit)?, // label sumber audio; null = file sendiri
    offsetMs: Long,
    onOffset: (Long) -> Unit,
    canPick: Boolean,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    plusActive: Boolean = false,
    onOwn: () -> Unit = {},
    onWeb: (() -> Unit)? = null,
    shelf: ShelfState,
    shelfKey: String,
    loading: Boolean = false
) {
    HideSystemBars()

    // Mode sync langsung di layar ini; mati lagi saat ganti lagu.
    var syncMode by remember(trackId) { mutableStateOf(false) }
    // Sudah per kata: sync manual tidak diperlukan, tombolnya disembunyikan.
    val wordSynced = remember(lines) { com.shashwat.stopify.data.LyricsParsers.level(lines, 0L) == 2 }
    val syncOn = syncMode && canSync && !wordSynced
    androidx.activity.compose.BackHandler(enabled = syncOn) { syncMode = false }

    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    val collapse by rememberUpdatedState(onCollapse)

    val spin = remember { Animatable(0f) }
    val moving = isPlaying && animate
    LaunchedEffect(moving) {
        while (moving) {
            spin.animateTo(spin.value + 360f, tween(18_000, easing = LinearEasing))
            spin.snapTo(spin.value % 360f)
        }
    }
    val ripple = rememberRippleMotion(moving)
    // Tangkai sama seperti mode tegak: mengikuti posisi lagu, dan saat ganti lagu keluar dulu
    // dari piringan lalu masuk lagi ke awal. Tidak menunggu status play, jadi tidak telat.
    // Saat dijeda tangkai terangkat; saat lagu masih dimuat tidak.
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
    val lift by animateFloatAsState(if (paused && !swapping) -14f else 0f, tween(450), label = "tonearmLift")

    // Warna sama dengan tampilan tegak: diambil dari cover lagu.
    val bg by androidx.compose.animation.animateColorAsState(look.background, tween(500), label = "landscapeBg")
    val accent by androidx.compose.animation.animateColorAsState(look.accent, tween(500), label = "landscapeAccent")
    val vinyl = androidx.compose.ui.graphics.lerp(bg, accent, 0.22f)
    val rim = androidx.compose.ui.graphics.lerp(bg, accent, 0.46f)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        // Every size follows one unit so the proportions hold on any landscape screen.
        val u = min(maxHeight, maxWidth * 0.45f)
        val top = (maxHeight - u) / 2
        // Piringan digeser ke kiri sampai lingkaran cover menyentuh tepi layar.
        val cx = u * 0.275f
        val cy = top + u * 0.382f
        val label = u * 0.55f
        // Ruang yang ditinggalkan piringan dipakai untuk teks.
        val shift = u * 0.43f - cx

        if (plusActive) AppleBackdrop(coverUrl)

        // Rak CD mendatar: halaman 3D yang sama, baru diatur untuk landscape saat layar ini dipakai.
        val layout = "{w:${maxWidth.value},h:${maxHeight.value},cx:${cx.value},cy:${cy.value},rd:${(u * 0.572f).value}}"
        LaunchedEffect(layout, shelfKey, shelf.visible) {
            kotlinx.coroutines.delay(300)
            shelf.layout(layout)
            if (!shelf.visible) shelf.prepare()
        }
        LaunchedEffect(shelf.visible, trackId) {
            do {
                DiscClock.spin = spin.value
                DiscClock.time = ripple.time.floatValue
                shelf.sync(0f)
                kotlinx.coroutines.delay(if (shelf.visible) 100L else 1000L)
            } while (true)
        }
        LaunchedEffect(trackId) { if (shelf.visible) shelf.close() }
        // Piringan asli disembunyikan selagi versi 3D-nya tampil.
        val record = Modifier.graphicsLayer { alpha = if (shelf.drawn) 0f else 1f }

        Canvas(Modifier.fillMaxSize().then(record)) {
            val r = (u * 0.572f).toPx()
            val time = ripple.time.floatValue
            drawRecord(Offset(cx.toPx(), cy.toPx()) + discWobble(time, r), r, vinyl, rim, sway = discSway(time))
        }

        Canvas(Modifier.fillMaxSize().then(record)) {
            val r = (u * 0.572f).toPx()
            drawDiscText(Offset(cx.toPx(), cy.toPx()) + discWobble(ripple.time.floatValue, r), r, spin.value, discText, accent)
        }

        Canvas(Modifier.fillMaxSize().then(record)) {
            drawCoverRipple(
                Offset(cx.toPx(), cy.toPx()), label.toPx() / 2, androidx.compose.ui.graphics.lerp(accent, Color.White, 0.25f),
                spin.value, ripple
            )
        }

        Box(
            Modifier
                .offset(x = cx - label / 2, y = cy - label / 2)
                .size(label)
                .then(record)
                .graphicsLayer { rotationZ = spin.value }
                .clip(CircleShape)
                .background(bg)
        ) {
            if (!coverUrl.isNullOrEmpty()) {
                AsyncImage(coverUrl, "Album cover", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }

        Canvas(Modifier.fillMaxSize().then(record)) {
            // Lengan ikut bergeser sejauh piringan.
            if (!shelf.drawn) translate(left = (cx - u * 0.43f).toPx()) { drawTonearm(u.toPx(), top.toPx(), arm.value, lift) }
        }

        CoverShelfView(shelf)

        // Geser piringan = buka rak cover (tutupnya datang dari kiri), geser ke bawah = tutup pemutar.
        val widthDp = maxWidth.value
        Box(
            Modifier
                .fillMaxHeight()
                .width(maxWidth * 0.48f)
                .pointerInput(layout) {
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            tracker.resetTracking(); total = 0f
                            DiscClock.spin = spin.value
                            shelf.layout(layout); shelf.sync(0f); shelf.begin()
                        },
                        onDragEnd = { shelf.release(tracker.calculateVelocity().x / density) },
                        onDragCancel = { shelf.release(0f) },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            total += dx
                            tracker.addPosition(change.uptimeMillis, Offset(total, 0f))
                            shelf.dragTo(total / density)
                        }
                    )
                }
                .pointerInput(widthDp) {
                    detectTapGestures { if (shelf.visible) shelf.tap(it.x / density, it.y / density) }
                }
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total > 140f) collapse() },
                        onVerticalDrag = { _, dy -> total += dy }
                    )
                }
        )

        VinylLyrics(
            lines, lyricsLoading, synced, syncOn, positionMs, onSeek, onStamp, u.value,
            Modifier
                .offset(x = maxWidth * 0.51f - shift, y = maxHeight * 0.14f)
                .width(maxWidth * 0.45f + shift)
                .height(maxHeight * 0.64f),
            apple = plusActive
        )

        // Baris atas: "− 0 +" untuk lirik yang sudah synced, petunjuk saat mode sync menyala.
        Row(
            Modifier
                .offset(x = maxWidth * 0.51f - shift, y = 18.dp)
                .width((maxWidth * 0.49f + shift - if (badge != null) 290.dp else 200.dp).coerceAtLeast(0.dp))
                .height(36.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (synced && canSync) LyricsTimingRow(offsetMs, onOffset, Color.White, Modifier.padding(end = 10.dp))
            if (syncOn) {
                Text(
                    "Ketuk baris saat mulai dinyanyikan",
                    color = SyncOnColor, fontSize = 12.sp, maxLines = 2, lineHeight = 15.sp,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Label sumber di sebelah kiri tombol sync, sama seperti di tampilan tegak.
        if (badge != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 200.dp).height(48.dp),
                contentAlignment = Alignment.Center
            ) { badge() }
        }

        // Sync manual (cap waktu per baris), terpisah dari tombol Lyrics+.
        if (!wordSynced) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 128.dp).height(48.dp)
                    .clickable {
                        if (!canSync) onFindLyrics()
                        else { if (plusActive) onOwn(); syncMode = !syncMode }
                    },
                contentAlignment = Alignment.Center
            ) { Text(if (syncOn) "Sync: ON" else "Sync: OFF", color = if (syncOn) SyncOnColor else Color.White, fontSize = 13.sp) }
        }
        androidx.compose.material3.IconButton(
            onWeb ?: onPlus,
            Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 76.dp).size(48.dp),
            enabled = canPick || onWeb != null
        ) {
            LyricsSourceIcon(canPick || onWeb != null, Modifier.size(28.dp))
        }
        androidx.compose.material3.IconButton(
            onVideo,
            Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 24.dp).size(48.dp)
        ) {
            androidx.compose.material3.Icon(
                PlayerIcons.Video, "Video", Modifier.size(32.dp), tint = Color.White.copy(alpha = blinkAlpha(videoSearching))
            )
        }

        val button = u * 0.15f
        val row = maxHeight * 0.865f - button / 2
        // Hati bergeser penuh bersama teks, tombol Next tetap di tempat, sisanya di antaranya.
        fun place(center: Float) = Modifier
            .offset(x = maxWidth * center - shift * ((0.911f - center) / (0.911f - 0.53f)) - button / 2, y = row)
            .size(button)

        Glyph(if (isFavorite) "Remove from favourites" else "Add to favourites", place(0.53f), onToggleFavorite) {
            drawHeart(isFavorite)
        }
        // Previous, play, next: ikon dan efek tekan yang sama dengan tampilan tegak.
        Box(place(0.708f), contentAlignment = Alignment.Center) {
            Box(Modifier.requiredSize(button * 1.2f)) { ImmBare(PlayerIcons.Rewind, "Previous", button * 1.05f, button * 1.2f, onPrevious) }
        }
        val playAlpha = if (loading) blinkAlpha(true) else 1f
        Box(place(0.809f).graphicsLayer { alpha = playAlpha }, contentAlignment = Alignment.Center) {
            Box(Modifier.requiredSize(button * 1.45f)) {
                ImmBare(
                    if (isPlaying) PlayerIcons.Pause else PlayerIcons.Play, if (isPlaying) "Pause" else "Play",
                    button * 1.26f, button * 1.45f, onTogglePlayPause
                )
            }
        }
        Box(place(0.911f), contentAlignment = Alignment.Center) {
            Box(Modifier.requiredSize(button * 1.2f)) { ImmBare(PlayerIcons.Forward, "Next", button * 1.05f, button * 1.2f, onNext) }
        }
    }
}

/** Kedip selama [active]; diam 85% kalau tidak. */
@Composable
internal fun blinkAlpha(active: Boolean): Float {
    if (!active) return 0.85f
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "blink")
    val alpha by pulse.animateFloat(
        1f, 0.15f,
        androidx.compose.animation.core.infiniteRepeatable(tween(500), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "blinkAlpha"
    )
    return alpha
}

@Composable
private fun VinylLyrics(
    lines: List<SpotifyLyricLine>,
    loading: Boolean,
    synced: Boolean,
    syncMode: Boolean,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    onStamp: (Int) -> Unit,
    unit: Float,
    modifier: Modifier,
    apple: Boolean = false
) {
    val size = with(LocalDensity.current) { (unit * 0.058f).dp.toSp() }
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.CenterStart) {
            Text(
                if (loading) "Mencari lirik…" else "Lirik tidak tersedia.",
                color = Color.White.copy(alpha = 0.6f), fontSize = size
            )
        }
        return
    }
    if (apple) {
        val big = with(LocalDensity.current) { (unit * 0.068f).dp.toSp() }
        AppleLyricsList(
            lines, positionMs, big, 0.2f, modifier, allSharp = syncMode,
            canClick = { syncMode || it.startTimeMs != Long.MAX_VALUE }
        ) { if (syncMode) onStamp(it) else onSeek(lines[it].startTimeMs) }
        return
    }
    val active = if (synced) lines.indexOfLast { it.startTimeMs <= positionMs } else -1
    val state = rememberLazyListState()
    LaunchedEffect(lines, active) {
        if (active >= 0) {
            val height = state.layoutInfo.viewportSize.height
            state.animateScrollToItem(active, -(height * 0.35f).toInt())
        }
    }
    LazyColumn(
        state = state,
        contentPadding = PaddingValues(vertical = (unit * 0.08f).dp),
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent, 0.14f to Color.Black,
                        0.86f to Color.Black, 1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        itemsIndexed(lines) { i, line ->
            InterludeDots(lines, i, positionMs)
            Text(
                karaoke(line, i == active, positionMs, voiceColor(line, Color.White)),
                textAlign = voiceAlign(line),
                color = voiceColor(line, Color.White).copy(alpha = if (i == active) 1f else 0.58f),
                fontSize = size,
                lineHeight = size * 1.3f,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = syncMode || (synced && line.startTimeMs != Long.MAX_VALUE)) {
                        if (syncMode) onStamp(i) else onSeek(line.startTimeMs)
                    }
                    .padding(vertical = (unit * 0.031f).dp)
            )
        }
    }
}

@Composable
private fun Glyph(description: String, modifier: Modifier, onClick: () -> Unit, draw: DrawScope.() -> Unit) {
    Canvas(
        modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(6.dp)
    ) { draw() }
}

internal fun DrawScope.drawRecord(c: Offset, r: Float, vinyl: Color = Vinyl, rim: Color = Rim, shine: Float = 1f, sway: Float = 0f) {
    drawCircle(Color.Black.copy(alpha = 0.18f), r * 1.025f, c + Offset(0f, r * 0.02f))
    drawCircle(rim, r, c)
    drawCircle(vinyl, r * 0.955f, c)
    var g = 0.62f
    while (g < 0.94f) {
        drawCircle(Color.White.copy(alpha = 0.04f * shine), r * g, c, style = Stroke(r * 0.004f))
        g += 0.022f
    }
    // Two soft reflections that stay put while the label spins.
    val sheen = Brush.sweepGradient(
        0f to Color.Transparent, 0.10f to Color.White.copy(alpha = 0.07f), 0.20f to Color.Transparent,
        0.50f to Color.Transparent, 0.60f to Color.White.copy(alpha = 0.07f), 0.70f to Color.Transparent,
        1f to Color.Transparent, center = c
    )
    rotate(sway, c) { drawCircle(sheen, r * 0.955f, c, alpha = shine) }
    drawCircle(Color.White.copy(alpha = 0.1f * shine), r * 0.582f, c)
}

/** Sudut tangkai supaya jarak ujungnya ke pusat piringan sama dengan mode tegak (0.64r → 0.94r). */
private fun tonearmAngle(u: Float, top: Float, arm: Float): Float {
    // Relatif terhadap poros (u * 0.81, 0).
    val headX = u * 0.038f
    val headY = top + u * 0.47f
    val discX = -u * 0.38f
    val discY = top + u * 0.382f
    val length = hypot(headX, headY)
    val reach = hypot(discX, discY)
    fun spread(d: Float) = acos(((length * length + reach * reach - d * d) / (2f * length * reach)).coerceIn(-1f, 1f))
    val now = hypot(headX - discX, headY - discY)
    val target = u * 0.572f * (0.64f + 0.30f * arm)
    return Math.toDegrees((spread(now) - spread(target)).toDouble()).toFloat()
}

private fun DrawScope.drawTonearm(u: Float, top: Float, arm: Float, lift: Float) {
    val pivot = Offset(u * 0.81f, 0f)
    val angle = tonearmAngle(u, top, arm) + lift
    rotate(angle, pivot) {
        val path = Path().apply {
            moveTo(u * 0.814f, -u * 0.02f)
            lineTo(u * 0.868f, top + u * 0.27f)
            quadraticTo(u * 0.874f, top + u * 0.30f, u * 0.871f, top + u * 0.33f)
            lineTo(u * 0.851f, top + u * 0.44f)
        }
        drawPath(path, Color.White, style = Stroke(u * 0.019f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val head = Offset(u * 0.848f, top + u * 0.47f)
        val w = u * 0.048f
        val h = u * 0.092f
        rotate(12f, head) {
            drawRoundRect(Color.White, head - Offset(w / 2, h / 2), Size(w, h), CornerRadius(w / 2))
        }
    }
}

private fun DrawScope.drawHeart(filled: Boolean) {
    val w = size.width
    val h = size.height
    val p = Path().apply {
        moveTo(w * 0.5f, h * 0.82f)
        cubicTo(w * 0.05f, h * 0.55f, w * 0.12f, h * 0.18f, w * 0.32f, h * 0.18f)
        cubicTo(w * 0.42f, h * 0.18f, w * 0.48f, h * 0.25f, w * 0.5f, h * 0.31f)
        cubicTo(w * 0.52f, h * 0.25f, w * 0.58f, h * 0.18f, w * 0.68f, h * 0.18f)
        cubicTo(w * 0.88f, h * 0.18f, w * 0.95f, h * 0.55f, w * 0.5f, h * 0.82f)
        close()
    }
    if (filled) drawPath(p, Color.White.copy(alpha = 0.85f))
    else drawPath(p, Idle, style = Stroke(w * 0.08f, join = StrokeJoin.Round))
}

private fun DrawScope.drawTriangle(x: Float, y: Float, width: Float, height: Float, color: Color) {
    val w = size.width
    val h = size.height
    val p = Path().apply {
        moveTo(w * x, h * y)
        lineTo(w * (x + width), h * (y + height / 2))
        lineTo(w * x, h * (y + height))
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.drawSkip(forward: Boolean) {
    rotate(if (forward) 0f else 180f) {
        // One path colour per half without overlap, so the translucency stays even.
        drawTriangle(0.06f, 0.24f, 0.44f, 0.52f, Idle)
        drawTriangle(0.50f, 0.24f, 0.44f, 0.52f, Idle)
    }
}

private fun DrawScope.drawPause() {
    val bar = Size(size.width * 0.22f, size.height * 0.68f)
    val round = CornerRadius(bar.width / 2)
    drawRoundRect(Idle, Offset(size.width * 0.2f, size.height * 0.16f), bar, round)
    drawRoundRect(Idle, Offset(size.width * 0.58f, size.height * 0.16f), bar, round)
}

@Composable
private fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        // Isi juga area kamera, supaya tidak ada pita hitam di samping.
        val oldCutout = if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes?.layoutInDisplayCutoutMode else null
        if (android.os.Build.VERSION.SDK_INT >= 28) window?.let {
            it.attributes = it.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            if (android.os.Build.VERSION.SDK_INT >= 28 && oldCutout != null) window?.let {
                it.attributes = it.attributes.apply { layoutInDisplayCutoutMode = oldCutout }
            }
        }
    }
}
