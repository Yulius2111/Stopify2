package com.shashwat.stopify.ui.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import kotlin.math.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** queueIndex < 0 = riwayat atau lagu sekarang. */
internal class ShelfItem(val track: SpotifyTrack, val queueIndex: Int)

/** Rak cover: kiri riwayat (maks 10), tengah lagu sekarang, kanan antrean (maks 20). */
internal class ShelfState(private val scope: CoroutineScope) {
    var items by mutableStateOf<List<ShelfItem>>(emptyList())
    var now by mutableIntStateOf(0)
    var visible by mutableStateOf(false)
    val open = Animatable(0f)
    val pos = Animatable(0f)
    private var drag = 0f
    var build: () -> Pair<List<ShelfItem>, Int> = { emptyList<ShelfItem>() to 0 }

    fun begin() {
        if (!visible) {
            val (list, at) = build()
            if (list.isEmpty()) return
            items = list; now = at; drag = at.toFloat(); visible = true
            scope.launch { pos.snapTo(at.toFloat()) }
        } else drag = pos.value
        scope.launch { open.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
    }

    fun dragBy(covers: Float) {
        if (!visible) return
        drag = (drag + covers).coerceIn(-0.3f, items.lastIndex + 0.3f)
        val to = drag
        scope.launch { pos.snapTo(to) }
    }

    /** Meluncur sesuai kecepatan jari, berhenti pas di satu cover. */
    fun fling(speed: Float) {
        if (!visible) return
        val to = (drag + speed.coerceIn(-11f, 11f) * 0.5f).roundToInt().coerceIn(0, items.lastIndex)
        val ms = (350 + abs(to - drag) * 110).toInt().coerceAtMost(1200)
        scope.launch { pos.animateTo(to.toFloat(), tween(ms, easing = LinearOutSlowInEasing)) }
    }

    fun close(at: Int = now) {
        now = at
        scope.launch {
            pos.animateTo(at.toFloat(), tween(250))
            open.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
            visible = false
        }
    }
}

@Composable
internal fun CoverShelf(state: ShelfState, accent: Color, onPlay: (ShelfItem) -> Unit) {
    if (!state.visible) return
    BackHandler { state.close() }

    // miring mengikuti HP (atas-bawah), posisi saat rak dibuka dianggap lurus
    var tilt by remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        var zero: Float? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val angle = Math.toDegrees(atan2(e.values[2].toDouble(), e.values[1].toDouble())).toFloat()
                val base = zero ?: angle.also { zero = it }
                tilt += (((angle - base) / 28f).coerceIn(-1f, 1f) * 22f - tilt) * 0.2f
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        manager.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { manager.unregisterListener(listener) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val caseH = min(w * 0.86f, h * 0.35f)
        val caseW = caseH * 135f / 190f
        val cy = h * 0.215f
        val density = LocalDensity.current
        val sizeW = with(density) { caseW.toDp() }
        val sizeH = with(density) { caseH.toDp() }
        val centre = state.pos.value.roundToInt()

        state.items.forEachIndexed { i, item ->
            if (abs(i - centre) > 3) return@forEachIndexed
            val chosen = i == state.now
            fun near() = abs(state.pos.value - i)
            Box(
                Modifier
                    .zIndex(-abs(i - centre).toFloat())
                    .size(sizeW, sizeH)
                    .graphicsLayer {
                        val d = i - state.pos.value
                        val m = min(abs(d), 1f)
                        val o = state.open.value
                        translationX = (w - caseW) / 2 + sign(d) * (m * 0.5f + max(abs(d) - 1f, 0f) * 0.095f) * w
                        translationY = cy - caseH / 2
                        val s = (1f - m * 0.24f) * (if (chosen) 1f else ((o - 0.6f) / 0.4f).coerceIn(0f, 1f))
                        scaleX = s; scaleY = s
                        rotationX = tilt * (1f - m) * o
                    }
            ) {
                // CD: dari piringan besar menyusut masuk ke kotak
                if (chosen) Box(
                    Modifier.align(Alignment.Center).size(sizeW * 0.9f).graphicsLayer {
                        val k = 1f - (state.open.value / 0.85f).coerceIn(0f, 1f)
                        val s = 1f + k * (w * 1.15f / (caseW * 0.9f) - 1f)
                        scaleX = s; scaleY = s
                        translationX = k * w * 0.13f
                        translationY = k * (h * 0.165f - cy)
                        alpha = (state.open.value * 4f).coerceIn(0f, 1f)
                    }.clip(CircleShape).background(Color(0xFF3A444C))
                ) {
                    AsyncImage(item.track.coverUrl, null, Modifier.fillMaxSize().padding(sizeW * 0.2f).clip(CircleShape), contentScale = ContentScale.Crop)
                }
                // tutup berengsel di kanan
                Column(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            val a = if (chosen) ((state.open.value - 0.08f) / 0.92f).coerceIn(0f, 1f) else 1f
                            transformOrigin = TransformOrigin(1f, 0.5f)
                            rotationY = (1f - a) * 155f
                            cameraDistance = 16f * density.density
                            alpha = if (chosen) (state.open.value * 3f).coerceIn(0f, 1f) else 1f
                        }
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF17181B))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                        .clickable {
                            if (near() > 0.6f) state.fling((i - state.pos.value) * 2f)
                            else {
                                if (i != state.now) onPlay(item)
                                state.close(i)
                            }
                        }
                        .padding(6.dp)
                ) {
                    Text(item.track.name, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.track.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AsyncImage(item.track.coverUrl, item.track.name, Modifier.padding(top = 4.dp).fillMaxWidth().weight(1f), contentScale = ContentScale.Crop)
                }
            }
        }
        val label = when {
            centre < state.now -> "Recent"
            centre > state.now -> "Antrean ${centre - state.now}"
            else -> "Sedang diputar"
        }
        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().graphicsLayer { translationY = cy - caseH / 2 - 18.dp.toPx(); alpha = state.open.value })
    }
}
