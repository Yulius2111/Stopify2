package com.shashwat.stopify.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shashwat.stopify.data.LyricsFinder
import com.shashwat.stopify.data.SpotifyColorLyrics
import com.shashwat.stopify.data.SpotifyTrack
import kotlinx.coroutines.launch

/** Search YouTube Music, pick the right version, and nudge the timing if it runs early or late. */
@Composable
internal fun LyricsSearchDialog(
    track: SpotifyTrack,
    offsetMs: Long,
    onOffset: (Long) -> Unit,
    onPick: (SpotifyColorLyrics) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember(track.id) { mutableStateOf(LyricsFinder.suggestedQuery(track)) }
    var results by remember(track.id) { mutableStateOf<List<LyricsFinder.Match>>(emptyList()) }
    var message by remember(track.id) { mutableStateOf("") }
    var busy by remember(track.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (busy || query.isBlank()) return
        busy = true
        message = ""
        scope.launch {
            try {
                results = LyricsFinder.search(query.trim())
                if (results.isEmpty()) message = "Nothing found. Try the title only."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                results = emptyList()
                message = "Could not reach YouTube Music. Check your connection."
            }
            busy = false
        }
    }
    LaunchedEffect(track.id) { search() }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Find lyrics") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Title and artist") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { search() }, enabled = !busy) { Text("Search YouTube Music") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(results) { match ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                            busy = true
                            message = ""
                            scope.launch {
                                val found = try { LyricsFinder.load(match) }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { null }
                                busy = false
                                if (found != null) onPick(found) else message = "No lyrics for this version."
                            }
                        }.padding(vertical = 8.dp)) {
                            Text(match.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${match.artist} · %d:%02d".format(
                                    match.seconds / 60, match.seconds % 60
                                ),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Timing %+.1f s".format(offsetMs / 1000f), Modifier.weight(1f))
                    TextButton(onClick = { onOffset(offsetMs - 500) }) { Text("Later") }
                    TextButton(onClick = { onOffset(offsetMs + 500) }) { Text("Earlier") }
                }
            }
        }
    )
}
