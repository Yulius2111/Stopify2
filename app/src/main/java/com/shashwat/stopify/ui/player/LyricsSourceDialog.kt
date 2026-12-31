package com.shashwat.stopify.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.SpotifyColorLyrics
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.data.WordLyrics

/** Daftar sumber lirik per baris untuk dipilih sendiri. */
@Composable
internal fun LyricsSourceDialog(
    track: SpotifyTrack,
    client: SpotifyWebClient?,
    color: SpotifyColorLyrics?,
    current: SpotifyColorLyrics?,
    onAuto: () -> Unit,
    onColor: () -> Unit,
    onPick: (SpotifyColorLyrics) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var found by remember(track.id) { mutableStateOf<List<SpotifyColorLyrics>?>(null) }
    LaunchedEffect(track.id) { found = WordLyrics.lineOptions(context, client, track) }

    @Composable
    fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
        Text(
            if (selected) "$label  \u2713" else label,
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lirik per baris") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Choice("Otomatis", false, onAuto)
                val own = color?.takeIf { it.syncType == "LINE_SYNCED" }
                found?.filter { it.providerDisplayName != own?.providerDisplayName && it.providerDisplayName != "KuGou" }?.forEach { option ->
                    Choice(option.providerDisplayName, current?.lines == option.lines) { onPick(option) }
                }
                if (own != null) Choice(own.providerDisplayName, current === own, onColor)
                // Cadangan selalu paling bawah.
                found?.firstOrNull { it.providerDisplayName == "KuGou" }?.let { option ->
                    Choice("KuGou (cadangan)", current?.lines == option.lines) { onPick(option) }
                }
                if (found == null) Text("Mencari sumber lain\u2026", Modifier.padding(vertical = 14.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
