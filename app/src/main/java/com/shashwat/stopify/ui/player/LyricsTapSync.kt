package com.shashwat.stopify.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shashwat.stopify.data.SpotifyColorLyrics
import com.shashwat.stopify.player.SpotifyAudioPlayer

/** Sync manual: ketuk sekali tiap baris mulai dinyanyikan. */
@Composable
internal fun LyricsTapSync(lyrics: SpotifyColorLyrics, onClose: () -> Unit, onSave: (SpotifyColorLyrics) -> Unit) {
    val context = LocalContext.current
    val player = remember { SpotifyAudioPlayer.getInstance(context) }
    val lines = remember(lyrics) { lyrics.lines.filter { it.words.isNotBlank() } }
    val times = remember { mutableStateListOf<Long>() }
    LaunchedEffect(Unit) {
        player.seekTo(0L)
        player.play()
    }
    fun now(): Long {
        player.updateProgress()
        return player.playbackState.value.currentPositionMs
    }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Baris ${times.size} / ${lines.size}", color = Color.Gray)
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                // Baris terakhir yang ditandai, lalu yang berikutnya (terang) dan sesudahnya.
                for (i in times.size - 1..times.size + 2) {
                    Text(
                        lines.getOrNull(i)?.words.orEmpty(),
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        color = if (i == times.size) Color.White else Color.Gray,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (times.size < lines.size) {
                // 200 ms: kira-kira jeda reaksi jari.
                Button({ times.add((now() - 200).coerceAtLeast(0L)) }, Modifier.fillMaxWidth().height(96.dp)) { Text("KETUK") }
            } else {
                Button({
                    onSave(lyrics.copy(syncType = "LINE_SYNCED", lines = lines.mapIndexed { i, l -> l.copy(startTimeMs = times[i]) }))
                }, Modifier.fillMaxWidth().height(96.dp)) { Text("SIMPAN") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClose) { Text("Batal") }
                TextButton({
                    if (times.isNotEmpty()) {
                        times.removeAt(times.lastIndex)
                        player.seekTo(((times.lastOrNull() ?: 0L) - 1000).coerceAtLeast(0L))
                    }
                }) { Text("Ulang 1 baris") }
            }
        }
    }
}
