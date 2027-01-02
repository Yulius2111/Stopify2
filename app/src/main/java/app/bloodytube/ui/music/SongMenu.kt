package app.bloodytube.ui.music

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bloodytube.engine.Track
import app.bloodytube.ui.*
import kotlinx.coroutines.launch

/** Place once in a page; call the result with a song to open its menu. */
@Composable
internal fun songMenu(): (Track) -> Unit {
    val chosen = remember { mutableStateOf<Track?>(null) }
    chosen.value?.let { SongMenu(it) { chosen.value = null } }
    return remember { { chosen.value = it } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongMenu(track: Track, onClosed: () -> Unit) {
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var liked by remember(track.id) { mutableStateOf(Nav.isLiked(track)) }
    fun pick(act: () -> Unit) { act(); scope.launch { sheet.hide() }.invokeOnCompletion { onClosed() } }

    ModalBottomSheet(onClosed, sheetState = sheet, containerColor = Ink.Raised, contentColor = Ink.Text) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Art(track.coverAt(px(56)), Modifier.size(56.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = Type.Head, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (track.artist.isNotEmpty()) Text(track.artist, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = Ink.Line)
            Choice(Icons.Rounded.PlaylistPlay, "Play next") { pick { Nav.playNext(track); say(context, "Diputar berikutnya") } }
            Choice(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue") { pick { Nav.addQueue(track); say(context, "Masuk antrean") } }
            Choice(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Unlike" else "Like", if (liked) Ink.Bright else Ink.Text) { pick { Nav.toggleLike(track); liked = !liked } }
            Choice(Icons.Rounded.Radio, "Start radio") { pick { Nav.radio(track) } }
            Choice(Icons.Rounded.Share, "Share") { pick { share(context, track) } }
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, label: String, tint: Color = Ink.Text, onPress: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onPress).padding(horizontal = 22.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint)
        Text(label, style = Type.Label)
    }
}

private fun say(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

private fun share(context: Context, track: Track) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, track.title).putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=${track.id}")
    context.startActivity(Intent.createChooser(send, null))
}
