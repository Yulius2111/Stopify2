package com.shashwat.stopify.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Jendela lirik di dalam aplikasi: tidak membuka browser, musik tetap jalan. */
@Composable
internal fun LyricFindDialog(title: String, artist: String, onDismiss: () -> Unit) {
    var typed by remember(title, artist) { mutableStateOf("$title ${artist.substringBefore(',')}") }
    var request by remember(title, artist) { mutableStateOf(title to artist.substringBefore(',').trim()) }
    var loading by remember { mutableStateOf(true) }
    var hit by remember { mutableStateOf<Pair<com.shashwat.stopify.data.YtmLyrics.Hit, String?>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(request) {
        loading = true
        hit = null
        error = null
        try {
            hit = withContext(Dispatchers.IO) {
                val ytm = com.shashwat.stopify.data.YtmLyrics
                val found = ytm.find(request.first, request.second, 0)
                    ?: ytm.search("${request.first} ${request.second}".trim()).firstOrNull()
                found?.let { it to ytm.text(it.videoId) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(0.94f), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(hit?.first?.title ?: "YouTube Music", style = MaterialTheme.typography.titleMedium)
                        Text(hit?.first?.artist.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onDismiss) { Text("Tutup") }
                }
                val result = hit
                val text = result?.second
                when {
                    loading -> Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { CircularProgressIndicator() }
                    text != null -> SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                    else -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(error ?: "Lirik tidak ditemukan.")
                        OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Judul dan artis") })
                        Button(onClick = { request = typed to "" }) { Text("Cari lagi") }
                    }
                }
            }
        }
    }
}
