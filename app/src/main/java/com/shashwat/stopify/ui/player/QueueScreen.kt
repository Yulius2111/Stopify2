package com.shashwat.stopify.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import kotlinx.coroutines.launch

private val RowHeight = 64.dp
private val DeleteRed = Color(0xFFDD4F43)

/** Queue page: mini player on top, then the list (swipe left to remove, drag the handle to sort). */
@Composable
internal fun QueueScreen(
    current: SpotifyTrack,
    queue: List<SpotifyTrack>,
    look: PlayerLook,
    fraction: Float,
    isPlaying: Boolean,
    isShuffle: Boolean,
    isRepeat: Boolean,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPlay: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rowPx = with(LocalDensity.current) { RowHeight.toPx() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }

    // Keys follow the song, not the position, so a row keeps its gesture while it is being moved.
    val seen = HashMap<String, Int>()
    val rows = queue.toList().map { t ->
        val n = seen.getOrElse(t.uri) { 0 }
        seen[t.uri] = n + 1
        "${t.uri}#$n" to t
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(look.background)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClose).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Cover(current.coverUrl)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(current.name, color = look.accent, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(current.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))) {
                    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(look.accent.copy(alpha = 0.65f)))
                }
            }
            RoundIcon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", look.accent, onTogglePlayPause)
        }

        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(look.sheet)
                .navigationBarsPadding()
        ) {
            Box(Modifier.fillMaxWidth().height(32.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Queue", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RoundIcon(PlayerIcons.Locate, "Go to current song", Color.White.copy(alpha = 0.6f)) {
                    scope.launch { listState.animateScrollToItem(0) }
                }
                RoundIcon(PlayerIcons.Broom, "Clear queue", Color.White.copy(alpha = 0.6f), onClear)
            }

            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                item(key = "now-playing") {
                    QueueRow(current, playing = true, onClick = onTogglePlayPause)
                }
                itemsIndexed(rows, key = { _, row -> row.first }) { index, (key, track) ->
                    val latestIndex by rememberUpdatedState(index)
                    val size by rememberUpdatedState(rows.size)
                    val move by rememberUpdatedState(onMove)
                    val dragging = dragKey == key
                    Box(
                        Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer { translationY = if (dragging) dragY else 0f }
                    ) {
                        SwipeToRemove(onRemove = { onRemove(latestIndex) }) {
                            QueueRow(
                                track,
                                playing = false,
                                onClick = { onPlay(latestIndex) },
                                background = look.sheet,
                                handle = Modifier.pointerInput(key) {
                                    var at = 0
                                    detectDragGestures(
                                        onDragStart = { at = latestIndex; dragKey = key; dragY = 0f },
                                        onDragEnd = { dragKey = null },
                                        onDragCancel = { dragKey = null }
                                    ) { change, amount ->
                                        change.consume()
                                        dragY += amount.y
                                        while (dragY > rowPx / 2 && at < size - 1) { move(at, at + 1); at++; dragY -= rowPx }
                                        while (dragY < -rowPx / 2 && at > 0) { move(at, at - 1); at--; dragY += rowPx }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pill(PlayerIcons.RepeatOne, "Repeat this song", isRepeat, look, Modifier.weight(1f)) { onToggleRepeat() }
                Pill(Icons.Rounded.Shuffle, "Shuffle", isShuffle, look, Modifier.weight(1f), onToggleShuffle)
            }
        }
    }
}

@Composable
private fun Cover(url: String?, playing: Boolean = false) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNullOrEmpty()) Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.35f))
        else AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (playing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                Icon(PlayerIcons.Bars, "Now playing", tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun QueueRow(
    track: SpotifyTrack,
    playing: Boolean,
    onClick: () -> Unit,
    background: Color = Color.Transparent,
    handle: Modifier = Modifier
) {
    Row(
        Modifier.fillMaxWidth().height(RowHeight).background(background).clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(track.coverUrl, playing)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(track.name, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(handle.width(48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Icon(PlayerIcons.Handle, "Drag to sort", tint = Color.White.copy(alpha = 0.55f))
        }
    }
}

/** Swipe left like Lark Player: a red strip appears, letting go far enough removes the row. */
@Composable
private fun SwipeToRemove(onRemove: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val remove by rememberUpdatedState(onRemove)
    Box(
        Modifier.fillMaxWidth().height(RowHeight).pointerInput(Unit) {
            var x = 0f
            detectHorizontalDragGestures(
                onDragStart = { x = offset.value },
                onDragEnd = {
                    scope.launch {
                        if (x < -size.width * 0.35f) {
                            offset.animateTo(-size.width.toFloat())
                            remove()
                            offset.snapTo(0f)
                        } else offset.animateTo(0f)
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f) } }
            ) { change, amount ->
                change.consume()
                x = (x + amount).coerceAtMost(0f)
                scope.launch { offset.snapTo(x) }
            }
        }
    ) {
        if (offset.value < 0f) {
            Box(Modifier.matchParentSize().background(DeleteRed), contentAlignment = Alignment.CenterEnd) {
                Icon(PlayerIcons.RemoveCircle, "Remove", tint = Color.White, modifier = Modifier.padding(end = 72.dp).size(28.dp))
            }
        }
        Box(Modifier.graphicsLayer { translationX = offset.value }) { content() }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).pressScale(source).clip(CircleShape)
            .clickable(interactionSource = source, indication = ripple(), onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { MorphIcon(icon, tint, Modifier.size(26.dp)) }
}

@Composable
private fun Pill(icon: ImageVector, description: String, active: Boolean, look: PlayerLook, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (active) look.accent else Color.White.copy(alpha = 0.05f), tween(250), label = "pillFill")
    val ink by animateColorAsState(if (active) look.background else Color.White.copy(alpha = 0.6f), tween(250), label = "pillInk")
    Box(
        modifier
            .height(36.dp)
            .pressScale(source)
            .clip(CircleShape)
            .background(fill)
            .clickable(interactionSource = source, indication = ripple(), onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp)) }
}
