package com.shashwat.stopify.ui.player

import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.hypot
import kotlin.math.pow

private const val BANDS = 12

/** "Flow" visualizer: a soft hill that follows the sound, drawn just above the progress bar. */
@Composable
internal fun FlowVisualizer(sessionId: Int, isPlaying: Boolean, color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    // Android guards the Visualizer behind the microphone permission; ask once, on first playback.
    LaunchedEffect(isPlaying) {
        val prefs = context.getSharedPreferences("flow_visualizer", 0)
        if (isPlaying && !allowed && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val target = remember { FloatArray(BANDS) }
    var shown by remember { mutableStateOf(FloatArray(BANDS)) }

    DisposableEffect(sessionId, allowed, isPlaying) {
        var visualizer: Visualizer? = null
        if (allowed && isPlaying && sessionId != 0) {
            runCatching {
                visualizer = Visualizer(sessionId).apply {
                    enabled = false
                    captureSize = Visualizer.getCaptureSizeRange()[1]
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, data: ByteArray?, rate: Int) {}
                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                            if (fft != null) fillBands(fft, target)
                        }
                    }, Visualizer.getMaxCaptureRate() / 2, false, true)
                    enabled = true
                }
            }
        }
        onDispose {
            runCatching { visualizer?.enabled = false; visualizer?.release() }
            target.fill(0f)
        }
    }

    // Ease toward the latest capture every frame; stops once the hill has settled after a pause.
    LaunchedEffect(isPlaying, allowed) {
        while (isPlaying || shown.any { it > 0.01f }) {
            withFrameNanos { }
            shown = FloatArray(BANDS) { shown[it] + (target[it] - shown[it]) * 0.18f }
        }
    }

    Box(
        if (allowed) modifier else modifier.clickable { ask.launch(Manifest.permission.RECORD_AUDIO) },
        contentAlignment = Alignment.Center
    ) {
        if (!allowed) Text("Tap to turn on the visualizer", color = color.copy(alpha = 0.6f), fontSize = 12.sp)
        Canvas(Modifier.matchParentSize()) {
            val step = size.width / (BANDS + 1)
            val xs = FloatArray(BANDS + 2) { it * step }
            val ys = FloatArray(BANDS + 2) { i ->
                if (i == 0 || i == BANDS + 1) size.height else size.height * (1f - shown[i - 1] * 0.95f)
            }
            val path = Path().apply {
                moveTo(xs[0], ys[0])
                for (i in 1 until xs.size) {
                    val mid = (xs[i - 1] + xs[i]) / 2
                    cubicTo(mid, ys[i - 1], mid, ys[i], xs[i], ys[i])
                }
                close()
            }
            drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = 0.6f), color.copy(alpha = 0.12f))))
        }
    }
}

/** Groups the FFT into logarithmic bands, 0..1. */
private fun fillBands(fft: ByteArray, out: FloatArray) {
    val bins = fft.size / 2
    var from = 1
    for (band in 0 until BANDS) {
        val to = (bins * 0.6f).pow((band + 1f) / BANDS).toInt().coerceIn(from + 1, bins)
        var peak = 0f
        for (i in from until to) peak = maxOf(peak, hypot(fft[2 * i].toFloat(), fft[2 * i + 1].toFloat()))
        out[band] = (kotlin.math.ln(1f + peak) / kotlin.math.ln(128f)).coerceIn(0f, 1f)
        from = to.coerceAtMost(bins - 1)
    }
}
