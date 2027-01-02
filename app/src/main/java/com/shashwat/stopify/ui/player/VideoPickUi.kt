package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shashwat.stopify.data.VideoPick
import kotlin.math.cos
import kotlin.math.sin

/** Tombol bulat "cari video klip lain": dua panah melingkar, berputar selama mencari. */
@Composable
internal fun FindMoreButton(searching: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val angle = if (searching) {
        val value by rememberInfiniteTransition(label = "find").animateFloat(
            0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle"
        )
        value
    } else 0f
    Box(
        modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
            .clickable(enabled = !searching, onClick = onClick)
            .semantics { contentDescription = "Cari video klip lain" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(28.dp).rotate(angle)) {
            val stroke = size.width * 0.11f
            val radius = size.width / 2f - stroke * 1.4f
            val head = stroke * 1.8f
            for (start in listOf(20f, 200f)) {
                drawArc(
                    Color.White, start, 130f, false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                val a = Math.toRadians((start + 130f).toDouble())
                val out = Offset(cos(a).toFloat(), sin(a).toFloat())
                val ahead = Offset(-out.y, out.x)
                val end = center + out * radius
                val tip = end + ahead * (head * 1.3f)
                val left = end + out * head
                val right = end - out * head
                drawPath(Path().apply {
                    moveTo(tip.x, tip.y); lineTo(left.x, left.y); lineTo(right.x, right.y); close()
                }, Color.White)
            }
        }
    }
}

/** Thumbnail 3 kolom, 3 baris per layar, geser ke atas untuk lainnya. Tidak ada tombol batal: cukup tekan back. */
@Composable
internal fun ClipGrid(
    clips: List<VideoPick.Clip>,
    current: String?,
    onPick: (VideoPick.Clip) -> Unit,
    onReset: (() -> Unit)? = null
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } } // ketukan di sela tidak tembus ke video
    ) {
    val rowHeight = (maxHeight - 52.dp) / 3
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        for (row in 0 until (clips.size + 2) / 3) {
            Row(Modifier.height(rowHeight).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (column in 0 until 3) {
                    val clip = clips.getOrNull(row * 3 + column)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (clip != null) {
                            val shape = RoundedCornerShape(10.dp)
                            Box(
                                Modifier.fillMaxSize().clip(shape)
                                    .border(if (clip.id == current) 3.dp else 0.dp, if (clip.id == current) Color.White else Color.Transparent, shape)
                                    .clickable { onPick(clip) }
                            ) {
                                AsyncImage(clip.thumbnail, clip.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Text(
                                    if (clip.seconds == 0) clip.title
                                    else "%d:%02d • %s • %s".format(clip.seconds / 60, clip.seconds % 60, clip.title, clip.channel),
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    onReset?.let { reset ->
        Text(
            "Kembalikan awal",
            Modifier.align(Alignment.BottomEnd).padding(20.dp).clip(RoundedCornerShape(50))
                .background(Color.White).clickable(onClick = reset).padding(horizontal = 18.dp, vertical = 10.dp),
            color = Color.Black, fontSize = 14.sp
        )
    }
    }
}
