package app.bloodytube.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import app.bloodytube.data.Settings
import app.bloodytube.data.Side
import app.bloodytube.ui.Ink
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.min

private const val SPLASH = 520f
private val BAR_EDGE = 4.dp

/** The open page's place in the bar, a blood plate like [bloodPlate]. [middle] is where it lies and [wide] how wide its place is, both 0..1 of the bar. */
@Composable
internal fun BarBlood(middle: () -> Float, wide: Float, at: Int, modifier: Modifier) {
    val blood = rememberBleeding(3f)
    val splash = remember { Animatable(SPLASH) }
    val known = remember { intArrayOf(at) }
    LaunchedEffect(at) {
        if (known[0] == at) return@LaunchedEffect
        known[0] = at
        if (Settings.bloodEffects.value) { splash.snapTo(0f); splash.animateTo(SPLASH, tween(SPLASH.toInt(), easing = LinearEasing)) }
    }
    Spacer(modifier.drawWithCache {
        val dp = density
        val top = BAR_EDGE.toPx()
        val mark = MarkShape(Side.Tube, size.height - top * 2, fine = true, width = min(wide * size.width - 4f * dp, 84f * dp))
        onDrawBehind {
            val left = middle() * size.width - mark.wide / 2
            translate(left, top) { drawPlate(mark, blood) }
            thrown(Offset(left + mark.wide / 2, size.height / 2), splash.value, SPLASH, 130f * dp, 2.2f * dp, 12)
        }
    })
}

internal fun DrawScope.thrown(from: Offset, age: Float, life: Float, reach: Float, bead: Float, count: Int, alpha: Float = 1f) {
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
        drawLine(Ink.Bright, Offset(at.x - vx * 0.03f, at.y - (vy + fall * t) * 0.03f), at, r * 0.9f, StrokeCap.Round, alpha = alpha * (1f - q * q))
        drawCircle(Ink.Bright, r, at, alpha * (1f - q * q))
    }
}
