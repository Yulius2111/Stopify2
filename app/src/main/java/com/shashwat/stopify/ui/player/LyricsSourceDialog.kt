package com.shashwat.stopify.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.LyricsParsers
import com.shashwat.stopify.data.SpotifyColorLyrics
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.data.WordLyrics

/** Daftar semua sumber lirik, dikelompokkan: per kata, per kalimat, teks. */
@Composable
internal fun LyricsSourceDialog(
    track: SpotifyTrack,
    client: SpotifyWebClient?,
    color: SpotifyColorLyrics?,
    current: SpotifyColorLyrics?,
    onAuto: () -> Unit,
    onPick: (SpotifyColorLyrics) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val own = listOfNotNull(color?.takeIf { it.providerDisplayName == "Buatan sendiri" })
    val saved = remember(track.id) { WordLyrics.readScan(context, track.id) }
    var found by remember(track.id) { mutableStateOf(saved ?: own) }
    var searching by remember(track.id) { mutableStateOf(saved == null) }
    var reloads by remember(track.id) { mutableStateOf(0) }
    LaunchedEffect(track.id, reloads) {
        if (reloads == 0 && saved != null) return@LaunchedEffect
        searching = true
        // Hasil lama tetap tampil; diganti begitu sumber yang sama menjawab lagi.
        WordLyrics.allOptions(context, client, track, reloads > 0) { new ->
            found = found.filterNot { it.providerDisplayName == new.providerDisplayName } + new
        }
        WordLyrics.saveScan(context, track.id, found)
        searching = false
    }

    // 2 = per kata, 1 = per kalimat, 0 = teks saja.
    fun group(lyrics: SpotifyColorLyrics) =
        if (lyrics.syncType == "UNSYNCED") 0 else LyricsParsers.level(lyrics.lines, track.durationMs)
    val order = listOf("Buatan sendiri", "Lyrics+", "Unison", "KuGou", "LRCLIB", "Spotify", "YouTube Music")
    fun rank(lyrics: SpotifyColorLyrics) = order.indexOfFirst { lyrics.providerDisplayName.startsWith(it) }

    @Composable
    fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
        Text(
            if (selected) "$label  \u2713" else label,
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih lirik") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { reloads++ }, enabled = !searching) { Text("\u21bb Reload") }
                Choice("Otomatis (utamakan per kata)", false, onAuto)
                listOf(2 to "Per kata", 1 to "Per kalimat", 0 to "Teks saja").forEach { (level, title) ->
                    val options = found.filter { group(it) == level }.sortedBy { rank(it) }
                    if (options.isNotEmpty()) {
                        Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary)
                        options.forEach { option ->
                            val selected = current != null && current.providerDisplayName == option.providerDisplayName && group(current) == level
                            Choice(option.providerDisplayName, selected) { onPick(option) }
                        }
                    }
                }
                if (searching) Text("Mencari sumber lain\u2026", Modifier.padding(vertical = 12.dp))
                else if (found.isEmpty()) Text("Tidak ada lirik ditemukan.", Modifier.padding(vertical = 12.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
