package com.shashwat.stopify.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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

/** Tombol mic merah; berkedip selama AI Mode mencari. */
@Composable
internal fun KaraokeButton(searching: Boolean, onClick: () -> Unit) {
    val alpha = if (searching) blinkAlpha(true) else 1f
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painterResource(R.drawable.ic_karaoke_mic), "Cari karaoke",
            Modifier.size(32.dp).graphicsLayer { this.alpha = alpha }
        )
    }
}

/** Pop-up maksimal 3 video karaoke, muncul dengan animasi. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun KaraokePopup(clips: List<KaraokeClip>?, onPick: (KaraokeClip) -> Unit, onDismiss: () -> Unit) {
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
            Row(
                Modifier.padding(horizontal = 32.dp).animateEnterExit(
                    enter = scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), initialScale = 0.6f),
                    exit = scaleOut(targetScale = 0.8f)
                ),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                shown.forEach { clip ->
                    Column(
                        Modifier.weight(1f, fill = false).widthIn(max = 240.dp)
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
