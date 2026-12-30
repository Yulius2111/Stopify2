package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.SpotifyLyricLine
import kotlin.math.abs
import kotlin.math.sqrt

/* Angka gerak di bawah diukur per frame dari video acuan (60 fps). */
private const val STIFFNESS = 130f          // pegas tanpa pantulan, selesai sekitar 0,5 detik
private const val STAGGER = 0.06f           // jeda antar baris (detik), membentuk gelombang
private val HEADROOM = 180.dp               // ruang di atas layar agar baris lama tidak hilang mendadak

/** Posisi lagu yang diperbarui tiap frame dan tidak mundur karena laporan pemutar yang telat. */
@Composable
private fun rememberSmoothPosition(positionMs: Long): LongState {
    val now = remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs) {
        val begin = withFrameMillis { it }
        if (positionMs >= now.longValue || now.longValue - positionMs > 400) now.longValue = positionMs
        var passed = 0L
        while (passed < 700) {
            passed = withFrameMillis { it } - begin
            now.longValue = maxOf(now.longValue, positionMs + passed)
        }
    }
    return now
}

private class Motion {
    var x by mutableFloatStateOf(0f)
    var v = 0f
}

/** Daftar dipindah seketika, lalu tiap baris menyusul dengan pegasnya sendiri. */
private class Wave {
    private val rows = HashMap<Int, Motion>()
    fun row(index: Int) = rows.getOrPut(index) { Motion() }

    suspend fun moveTo(state: LazyListState, target: Int) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (item == null) {
            rows.values.forEach { it.x = 0f; it.v = 0f }
            state.scrollToItem(target)
        } else {
            val moved = state.dispatchRawDelta(item.offset.toFloat())
            for (i in (target - 8)..(target + 16)) row(i).x += moved
        }
        val damping = 2f * sqrt(STIFFNESS)
        var last = withFrameNanos { it }
        val begin = last
        var busy = true
        while (busy) {
            val frame = withFrameNanos { it }
            val step = ((frame - last) / 1e9f).coerceAtMost(1f / 30f) / 4f
            val time = (frame - begin) / 1e9f
            last = frame
            busy = false
            for ((i, m) in rows) {
                if (m.x == 0f && m.v == 0f) continue
                busy = true
                if (m.v == 0f && time < (i - target + 1).coerceIn(0, 6) * STAGGER) continue
                var x = m.x
                repeat(4) {
                    m.v += (-STIFFNESS * x - damping * m.v) * step
                    x += m.v * step
                }
                if (abs(x) < 0.4f && abs(m.v) < 6f) { x = 0f; m.v = 0f }
                m.x = x
            }
        }
    }
}

/** Lirik gaya Apple Music, dipakai di tampilan tegak, landscape, dan layar penuh. */
@Composable
internal fun AppleLyricsList(
    lines: List<SpotifyLyricLine>,
    positionMs: Long,
    fontSize: TextUnit,
    anchor: Float,
    modifier: Modifier = Modifier,
    allSharp: Boolean = false,
    canClick: (SpotifyLyricLine) -> Boolean = { true },
    onClick: (Int) -> Unit
) {
    val now = rememberSmoothPosition(positionMs)
    // Pindah baris 120 ms lebih awal supaya geraknya pas dengan suara.
    val active by remember(lines) { derivedStateOf { lines.indexOfLast { it.startTimeMs <= now.longValue + 120 } } }
    val state = rememberLazyListState()
    val wave = remember(lines) { Wave() }
    val dragged by state.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(wave, active) { wave.moveTo(state, active.coerceAtLeast(0)) }

    BoxWithConstraints(
        modifier
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, anchor * 0.8f to Color.Black, 0.72f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        val height = maxHeight
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(top = HEADROOM + height * anchor, bottom = height),
            modifier = Modifier.layout { measurable, constraints ->
                val extra = HEADROOM.roundToPx()
                val full = constraints.maxHeight + extra
                val placed = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
                layout(placed.width, constraints.maxHeight) { placed.place(0, -extra) }
            }
        ) {
            itemsIndexed(lines) { i, line ->
                val motion = wave.row(i)
                Column(Modifier.fillMaxWidth().graphicsLayer { translationY = motion.x }) {
                    InterludeDots(lines, i, positionMs)
                    AppleLine(
                        line, i - active, dragged || allSharp, now, fontSize,
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = canClick(line)
                        ) { onClick(i) }
                    )
                }
            }
        }
    }
}

/** Baris aktif tajam dan disapu terang; baris lain redup dan kabur sesuai jaraknya. */
@Composable
private fun AppleLine(line: SpotifyLyricLine, distance: Int, sharp: Boolean, now: LongState, fontSize: TextUnit, modifier: Modifier) {
    val current = distance == 0
    val away = abs(distance)
    val alpha by animateFloatAsState(
        when {
            current -> 1f
            sharp -> 0.55f
            distance < 0 -> 0.22f
            else -> (0.46f - 0.07f * away).coerceAtLeast(0.18f)
        },
        tween(280), label = "lineAlpha"
    )
    val radius by animateDpAsState(
        if (current || sharp) 0.dp else (1.4f * away + if (distance < 0) 1.5f else 0f).coerceAtMost(7f).dp,
        tween(450), label = "lineBlur"
    )
    val base by animateFloatAsState(if (current) 0.45f else 1f, tween(280), label = "lineBase")
    val lit by animateFloatAsState(if (current) 1f else 0f, tween(280), label = "lineLit")

    val text = line.words.ifBlank { "\u266A" }
    val color = voiceColor(line, Color.White)
    val style = TextStyle(
        fontSize = fontSize, lineHeight = fontSize * 1.22f,
        fontWeight = FontWeight.ExtraBold, textAlign = voiceAlign(line)
    )
    var measured by remember { mutableStateOf<TextLayoutResult?>(null) }

    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp)
            .graphicsLayer { this.alpha = alpha; compositingStrategy = CompositingStrategy.ModulateAlpha }
            .then(if (radius > 0.dp) Modifier.blur(radius, BlurredEdgeTreatment.Unbounded) else Modifier)
    ) {
        Text(text, Modifier.fillMaxWidth(), color = color.copy(alpha = base), style = style, onTextLayout = { measured = it })
        if (current || lit > 0.01f) {
            Text(
                text,
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { this.alpha = lit; compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val result = measured ?: return@drawWithContent
                        if (!current || line.parts.isEmpty()) return@drawWithContent
                        // Sampai huruf ke berapa (pecahan) sudah dinyanyikan.
                        val time = now.longValue
                        var reached = 0f
                        var start = 0
                        for (part in line.parts) {
                            val done = ((time - part.startMs).toFloat() / part.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
                            if (done > 0f) reached = start + done * part.text.length
                            start += part.text.length
                        }
                        val edge = fontSize.toPx() * 0.9f
                        for (row in 0 until result.lineCount) {
                            val first = result.getLineStart(row)
                            val end = result.getLineEnd(row, visibleEnd = true)
                            if (reached >= end || end <= first) continue
                            val top = result.getLineTop(row)
                            val area = Size(size.width, result.getLineBottom(row) - top)
                            if (reached <= first) {
                                drawRect(Color.Transparent, Offset(0f, top), area, blendMode = BlendMode.DstIn)
                                continue
                            }
                            val letter = reached.toInt().coerceIn(first, end - 1)
                            val box = result.getBoundingBox(letter)
                            val share = (reached - first) / (end - first)
                            val x = box.left + box.width * (reached - letter) + (share - 0.5f) * edge
                            drawRect(
                                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = x - edge / 2, endX = x + edge / 2),
                                Offset(0f, top), area, blendMode = BlendMode.DstIn
                            )
                        }
                    },
                color = color, style = style
            )
        }
    }
}
