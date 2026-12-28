package com.shashwat.stopify.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.shashwat.stopify.player.AudioLevels
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Motion of the ripple: seconds spent playing, and the smoothed bass, mid and treble (0..1). */
internal class RippleMotion {
    val time = mutableFloatStateOf(0f)
    val bass = mutableFloatStateOf(0f)
    val mid = mutableFloatStateOf(0f)
    val treble = mutableFloatStateOf(0f)
}

@Composable
internal fun rememberRippleMotion(isPlaying: Boolean): RippleMotion {
    val motion = remember { RippleMotion() }
    LaunchedEffect(isPlaying) {
        var last = withFrameNanos { it }
        // Runs while playing, then only until the waves have settled.
        while (isPlaying || motion.bass.floatValue + motion.mid.floatValue + motion.treble.floatValue > 0.01f) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.1f)
                last = now
                if (isPlaying) motion.time.floatValue += dt
                val heard = if (isPlaying) AudioLevels.current() else null
                // Playing on another device: nothing to listen to, keep a gentle wave.
                val idle = if (isPlaying) 0.25f else 0f
                fun follow(state: MutableFloatState, target: Float) {
                    // Quick to rise on a beat, slower to fall.
                    val rate = if (target > state.floatValue) 36f else 10f
                    state.floatValue += (target - state.floatValue) * (rate * dt).coerceAtMost(1f)
                }
                follow(motion.bass, heard?.get(0) ?: idle)
                follow(motion.mid, heard?.get(1) ?: idle)
                follow(motion.treble, heard?.get(2) ?: idle)
            }
        }
    }
    return motion
}

/**
 * Wavy rings just outside the cover that move with the audio. [radius] is the cover's radius,
 * [spin] its rotation in degrees.
 */
internal fun DrawScope.drawCoverRipple(
    center: Offset, radius: Float, color: Color, spin: Float, motion: RippleMotion
) {
    val time = motion.time.floatValue
    val bass = motion.bass.floatValue
    val mid = motion.mid.floatValue
    val treble = motion.treble.floatValue
    val turn = spin * (PI.toFloat() / 180f)
    fun layer(reach: Float, lobes: Int, speed: Float, shift: Float, push: Float, height: Float, alpha: Float) {
        val base = radius * (reach + push)
        val wave = radius * (0.02f + 0.09f * height)
        val fine = radius * 0.038f * treble
        val steps = 240
        val path = Path()
        for (i in 0..steps) {
            val a = i * 2f * PI.toFloat() / steps
            val r = base +
                wave * (0.72f * sin(lobes * a + time * speed + shift) + 0.28f * sin((lobes + 5) * a - time * speed * 1.6f)) +
                fine * sin((lobes * 2 + 3) * a + time * speed * 2.5f)
            val x = center.x + r * cos(a + turn)
            val y = center.y + r * sin(a + turn)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        // Soft glow along the edge: a wide faint stroke under a narrower one.
        drawPath(path, color.copy(alpha = 0.05f + 0.04f * bass), style = Stroke(radius * 0.09f))
        drawPath(path, color.copy(alpha = 0.09f + 0.05f * bass), style = Stroke(radius * 0.035f))
        drawPath(path, color.copy(alpha = alpha))
    }
    // Faint halo that brightens a little on the beat.
    val halo = radius * 1.5f
    drawCircle(
        Brush.radialGradient(
            0.62f to color.copy(alpha = 0.14f + 0.12f * bass), 1f to color.copy(alpha = 0f),
            center = center, radius = halo
        ),
        halo, center
    )
    layer(reach = 1.18f, lobes = 11, speed = -1.4f, shift = 2.1f, push = 0.075f * bass, height = bass, alpha = 0.24f)
    layer(reach = 1.11f, lobes = 13, speed = 1.9f, shift = 0f, push = 0.045f * bass, height = mid, alpha = 0.48f)
}

/**
 * Goyangan piringan luar seperti piringan asli yang tidak benar-benar rata: bergeser sangat pelan
 * membentuk lingkaran kecil (satu putaran 7 detik). [time] berhenti saat lagu dijeda.
 */
internal fun discWobble(time: Float, radius: Float): Offset {
    val a = time * 2f * PI.toFloat() / 7f
    return Offset(cos(a), sin(a)) * (radius * 0.011f)
}

/** Pantulan cahaya di piringan ikut berayun pelan, dalam derajat. */
internal fun discSway(time: Float): Float = 6f * sin(time * 2f * PI.toFloat() / 7f)
