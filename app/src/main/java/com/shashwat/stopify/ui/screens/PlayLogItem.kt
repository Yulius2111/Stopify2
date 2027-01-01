package com.shashwat.stopify.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shashwat.stopify.player.PlayLog

@Composable
fun PlayLogItem() {
    var text by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().clickable { text = PlayLog.read(); copied = false }.padding(16.dp)) {
        Text("Log error Spotify", style = MaterialTheme.typography.titleMedium)
        Text(
            "Catatan waktu saat lagu mode Spotify macet atau berhenti",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val shown = text ?: return
    AlertDialog(
        onDismissRequest = { text = null },
        title = { Text("Log error Spotify") },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) } // yang terbaru di bawah
            SelectionContainer {
                Text(
                    shown.ifEmpty { "Belum ada catatan." },
                    Modifier.heightIn(max = 360.dp).verticalScroll(scroll), fontSize = 11.sp, lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(shown)); copied = true }, enabled = shown.isNotEmpty()) {
                Text(if (copied) "Tersalin" else "Salin")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { PlayLog.clear(); text = "" }) { Text("Hapus") }
                TextButton(onClick = { text = null }) { Text("Tutup") }
            }
        }
    )
}
