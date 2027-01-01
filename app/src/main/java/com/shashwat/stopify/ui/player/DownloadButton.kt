package com.shashwat.stopify.ui.player

import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.DownloadState
import com.shashwat.stopify.data.LocalMusic
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.StopifyDownloadManager
import com.shashwat.stopify.data.YtDownload
import com.shashwat.stopify.data.YtFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tombol unduh di pemutar utama: putih, saat mengunduh dialiri merah-putih ke bawah. */
@Composable
internal fun PlayerDownloadButton(track: SpotifyTrack) {
    val context = LocalContext.current
    val manager = remember { StopifyDownloadManager.getInstance(context) }
    val jobs by manager.jobs.collectAsState()
    val busy = jobs.any { it.track.id == track.id && it.state != DownloadState.FAILED }
    val scope = rememberCoroutineScope()
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) {
            if (busy) toast("Sedang diunduh")
            else scope.launch {
                val there = LocalMusic.isLocal(track.uri) ||
                    withContext(Dispatchers.IO) { YtFiles.exists(context, track) }
                if (there) toast("Sudah diunduh") else YtDownload.choose(context, track)
            }
        },
        contentAlignment = Alignment.Center
    ) {
        // Animasi hanya hidup selama mengunduh.
        val flow = if (!busy) Modifier else {
            val shift by rememberInfiniteTransition(label = "dl").animateFloat(
                0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart), label = "dlShift"
            )
            Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                val period = size.height * 0.55f
                val red = Color(0xFFFF3B4E)
                drawRect(
                    Brush.linearGradient(
                        listOf(red, Color.White, red),
                        start = Offset(0f, shift * period), end = Offset(0f, shift * period + period),
                        tileMode = TileMode.Repeated
                    ),
                    blendMode = BlendMode.SrcIn
                )
            }
        }
        Icon(Icons.Rounded.Download, "Download", tint = Color.White, modifier = Modifier.size(30.dp).then(flow))
    }
}
