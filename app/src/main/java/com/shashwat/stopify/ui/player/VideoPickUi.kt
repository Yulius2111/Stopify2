package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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

/** Pilihan video: deretan kecil di bawah, videonya tetap kelihatan. Ketuk di luar untuk menutup. */
@Composable
internal fun ClipStrip(
    clips: List<VideoPick.Clip>,
    current: String?,
    onPick: (VideoPick.Clip) -> Unit,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
    onAgain: (() -> Unit)? = null
) {
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Cari ulang" to onAgain, "Kembalikan awal" to onReset).forEach { (label, action) ->
                    if (action != null) Text(
                        label,
                        Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { action() }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        color = Color.White, fontSize = 13.sp
                    )
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                clips.forEachIndexed { index, clip ->
                    val shape = RoundedCornerShape(14.dp)
                    AsyncImage(
                        clip.thumbnail, "Video ${index + 1}",
                        Modifier.width(150.dp).aspectRatio(16f / 9f).clip(shape).background(Color(0xFF1E1E1E))
                            // Bingkai putih: yang sedang diputar.
                            .then(if (clip.id == current) Modifier.border(3.dp, Color.White, shape) else Modifier)
                            .clickable { onPick(clip) },
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
    }
}
