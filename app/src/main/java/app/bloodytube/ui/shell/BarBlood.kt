package app.bloodytube.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.min

private const val SPLASH = 520f
private val BAR_EDGE = 4.dp

/** Pil tab yang terbuka, dengan percikan saat pindah. [middle] dan [wide] bernilai 0..1 dari lebar bar. */
@Composable
internal fun BarSplash(middle: () -> Float, wide: Float, at: Int, pill: Color, drops: Color, modifier: Modifier) {
    val splash = remember { Animatable(SPLASH) }
    val known = remember { intArrayOf(at) }
    LaunchedEffect(at) {
        if (known[0] == at) return@LaunchedEffect
        known[0] = at
        splash.snapTo(0f)
        splash.animateTo(SPLASH, tween(SPLASH.toInt(), easing = LinearEasing))
    }
    Spacer(modifier.drawWithCache {
        val dp = density
        val top = BAR_EDGE.toPx()
        val broad = min(wide * size.width - 4f * dp, 84f * dp)
        onDrawBehind {
            val middleX = middle() * size.width
            drawRoundRect(pill, Offset(middleX - broad / 2, top), Size(broad, size.height - top * 2), CornerRadius(12f * dp))
            thrown(Offset(middleX, size.height / 2), splash.value, SPLASH, 130f * dp, 2.2f * dp, 12, drops)
        }
    })
}

internal fun DrawScope.thrown(from: Offset, age: Float, life: Float, reach: Float, bead: Float, count: Int, color: Color, alpha: Float = 1f) {
    val q = age / life
    if (q <= 0f || q >= 1f) return
    val t = age / 1000f
    for (k in 0 until count) {
        val angle = (k + chance(k, 2.3f)) / count * 2f * PI.toFloat()
        val speed = reach * (0.7f + 1.4f * chance(k, 3.3f))
        val vx = cos(angle) * speed
        val vy = sin(angle) * speed - reach * 0.5f
        val fall = reach * 3f
        val at = Offset(from.x + vx * t, from.y + vy * t + fall * t * t / 2)
        val r = bead * (1f - q * 0.7f) * (0.6f + 0.8f * chance(k, 4.3f))
        drawLine(color, Offset(at.x - vx * 0.03f, at.y - (vy + fall * t) * 0.03f), at, r * 0.9f, StrokeCap.Round, alpha = alpha * (1f - q * q))
        drawCircle(color, r, at, alpha * (1f - q * q))
    }
}
