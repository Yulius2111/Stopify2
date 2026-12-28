package com.shashwat.stopify.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.YtDefault

private val Red = Color(0xFFE53935)

/**
 * Label sumber suara. Kalau ada res/drawable/ic_youtube (ikon resmi dari halaman brand YouTube),
 * gambar itu yang dipakai; kalau tidak ada, label teks merah.
 */
@Composable
internal fun YouTubeBadge(onClick: () -> Unit) {
    val context = LocalContext.current
    val icon = remember { context.resources.getIdentifier("ic_youtube", "drawable", context.packageName) }
    // Area ketuk dibuat lebih besar daripada labelnya.
    Box(Modifier.clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp)) {
        if (icon != 0) {
            androidx.compose.foundation.Image(painterResource(icon), "YouTube", Modifier.height(14.dp))
        } else {
            Text(
                "YouTube",
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Red).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
internal fun YtDefaultDialog(
    track: SpotifyTrack,
    playlistName: String?,
    onPick: (String) -> Unit,
    onOriginal: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val current = remember(track.id) { YtDefault.get(context, track.id) }
    var options by remember(track.id) { mutableStateOf<List<YtDefault.Saved>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(track.id) {
        options = try {
            YtDefault.options(context, track)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            listOfNotNull(current) // tanpa internet: tampilkan yang sedang dipakai saja
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Hapus lagu?") },
            text = { Text("'${track.name}' dihapus dari playlist '$playlistName'.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Hapus", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Batal") } }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih suara default") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val list = options
                if (list == null) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (list.isEmpty()) {
                    Text("Tidak ada hasil, cek internet.")
                } else {
                    list.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().clickable { if (option.id == current?.id) onDismiss() else onPick(option.id) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AsyncImage(
                                option.thumbnail, null,
                                Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(Modifier.weight(1f)) {
                                Text(option.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                Text(option.channel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (option.id == current?.id) Icon(Icons.Rounded.Check, "Dipakai", tint = Red)
                        }
                    }
                }
                TextButton(onClick = onOriginal) { Text("Pakai suara asli lagi") }
                if (playlistName == null) {
                    Text("Lagu ini tidak diputar dari playlist, jadi tidak ada yang bisa dihapus.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { confirmDelete = true }, enabled = playlistName != null) {
                Text("Hapus lagu", color = if (playlistName != null) Red else Color.Gray)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
