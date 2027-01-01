package com.shashwat.stopify.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shashwat.stopify.R

/** Satu pilihan video karaoke. Tidak pernah disimpan. */
internal data class KaraokeClip(val id: String, val title: String, val channel: String) {
    val thumbnail get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}

/** Jumlah pilihan karaoke, diatur di Pengaturan. */
internal object KaraokeCount {
    const val DEFAULT = 3
    const val MAX = 10
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("karaoke", android.content.Context.MODE_PRIVATE)
    fun get(context: android.content.Context) = prefs(context).getInt("count", DEFAULT).coerceIn(1, MAX)
    fun set(context: android.content.Context, value: Int) =
        prefs(context).edit().putInt("count", value.coerceIn(1, MAX)).apply()
}

/** Toggle karaoke: gelap = mati, merah = aktif; knop bergeser, berkedip selama lagu ini masih dicari. */
@Composable
internal fun KaraokeToggle(on: Boolean, searching: Boolean, onClick: () -> Unit) {
    val alpha = if (searching) blinkAlpha(true) else 1f
    val red = Color(0xFFFF2A2E)
    val dark = Color(0xFF333333)
    val track by androidx.compose.animation.animateColorAsState(if (on) red else dark, tween(260), label = "karaokeTrack")
    val shift by androidx.compose.animation.core.animateDpAsState(
        if (on) 40.dp else 0.dp, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "karaokeKnob"
    )
    Box(
        Modifier.size(92.dp, 52.dp).graphicsLayer { this.alpha = alpha }
            .clip(CircleShape).background(track).clickable(onClick = onClick).padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.offset(x = shift).size(44.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Image(
                painterResource(R.drawable.ic_karaoke_stars), "Karaoke otomatis", Modifier.size(30.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (on) red else dark)
            )
        }
    }
}

/** Pop-up video karaoke, muncul dengan animasi. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun KaraokePopup(clips: List<KaraokeClip>?, title: String?, onPick: (KaraokeClip) -> Unit, onDismiss: () -> Unit) {
    // Daftar terakhir disimpan supaya animasi tutupnya tetap berisi.
    var shown by remember { mutableStateOf<List<KaraokeClip>>(emptyList()) }
    if (clips != null) shown = clips
    BackHandler(enabled = clips != null, onBack = onDismiss)
    AnimatedVisibility(clips != null, Modifier.fillMaxSize(), fadeIn(), fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.Center
        ) {
            if (title != null) Text(
                title, Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold
            )
            Row(
                Modifier.padding(horizontal = 32.dp)
                    .then(if (shown.size > 3) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .animateEnterExit(
                    enter = scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), initialScale = 0.6f),
                    exit = scaleOut(targetScale = 0.8f)
                ),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                shown.forEach { clip ->
                    Column(
                        (if (shown.size > 3) Modifier.width(200.dp) else Modifier.weight(1f, fill = false).widthIn(max = 240.dp))
                            .clip(RoundedCornerShape(14.dp)).background(Color(0xFF1E1E1E))
                            .clickable { onPick(clip) }
                    ) {
                        AsyncImage(
                            clip.thumbnail, clip.title, Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            contentScale = ContentScale.Crop
                        )
                        Column(Modifier.padding(10.dp)) {
                            Text(clip.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(clip.channel, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** Karaoke tidak ada: lewati lagunya, atau putar video klipnya (bawaan kalau dibiarkan). */
@Composable
internal fun KaraokeMissing(title: String, onSkip: () -> Unit, onClip: () -> Unit) {
    BackHandler(onBack = onClip)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(Unit) { detectTapGestures { onClip() } },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf("Lewati lagu" to onSkip, "Putar video klip" to onClip).forEach { (label, action) ->
                    Text(
                        label,
                        Modifier.clip(CircleShape).background(Color(0xFF333333)).clickable { action() }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        color = Color.White, fontSize = 15.sp
                    )
                }
            }
        }
    }
}
