package com.shashwat.stopify.ui.player

import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.shashwat.stopify.data.SpotifyTrack
import kotlinx.coroutines.launch

private val RowHeight = 64.dp
private val DeleteRed = Color(0xFFDD4F43)

/** Queue sheet: the list (swipe left to remove, drag the handle to sort). [drag] menggeser lembarnya. */
@Composable
internal fun QueueSheet(
    current: SpotifyTrack,
    queue: List<SpotifyTrack>,
    look: PlayerLook,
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
    onToggleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
    drag: Modifier = Modifier,
    mini: Boolean = false // panel kecil di layar video
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val rowHeight = if (mini) 50.dp else RowHeight
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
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
        modifier
            .fillMaxSize()
            .clip(if (mini) RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(look.sheet.copy(alpha = if (mini) 0.86f else 0.72f))
            .pointerInput(Unit) { detectTapGestures { } }
            .then(if (mini) Modifier else Modifier.navigationBarsPadding())
    ) {
            Column(drag) {
                if (!mini) Box(Modifier.fillMaxWidth().height(32.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = if (mini) 12.dp else 16.dp, vertical = if (mini) 2.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Queue", color = Color.White, fontSize = if (mini) 17.sp else 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextAction("Acak") {
                        com.shashwat.stopify.QueueMix.run()
                        scope.launch { listState.animateScrollToItem(0) }
                    }
                    RoundIcon(PlayerIcons.Broom, "Clear queue", Color.White.copy(alpha = 0.6f), onClear)
                }
            }

            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                item(key = "now-playing") {
                    QueueRow(current, playing = true, onClick = onTogglePlayPause, height = rowHeight)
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
                        SwipeToRemove(rowHeight, onRemove = { onRemove(latestIndex) }) {
                            QueueRow(
                                track,
                                playing = false,
                                onClick = { onPlay(latestIndex) },
                                height = rowHeight,
                                background = if (dragging) look.sheet else Color.Transparent,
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

            Row(Modifier.fillMaxWidth().padding(if (mini) 10.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pill(PlayerIcons.RepeatOne, "Repeat this song", isRepeat, look, Modifier.weight(1f)) { onToggleRepeat() }
                val sourceActive = com.shashwat.stopify.QueueMix.sourceOn &&
                    com.shashwat.stopify.PlaybackQueueStore.group.any { it.uri == current.uri }
                Pill(Icons.Rounded.Shuffle, "Acak dari sumber lagu ini", sourceActive, look, Modifier.weight(1f)) {
                    com.shashwat.stopify.QueueMix.runSource()
                    scope.launch { listState.animateScrollToItem(0) }
                }
            }
    }
}

@Composable
private fun Cover(url: String?, playing: Boolean = false, size: Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNullOrEmpty()) Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.35f))
        else AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (playing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                Icon(PlayerIcons.Bars, "Now playing", tint = Color.White, modifier = Modifier.size(size * 0.58f))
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
    handle: Modifier = Modifier,
    height: Dp = RowHeight
) {
    val small = height < RowHeight
    Row(
        Modifier.fillMaxWidth().height(height).background(background).clickable(onClick = onClick).padding(start = if (small) 12.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(track.coverUrl, playing, if (small) 38.dp else 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = if (small) 10.dp else 16.dp)) {
            Text(track.name, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(handle.width(if (small) 40.dp else 48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Icon(PlayerIcons.Handle, "Drag to sort", tint = Color.White.copy(alpha = 0.55f))
        }
    }
}

/** Swipe left like Lark Player: a red strip appears, letting go far enough removes the row. */
@Composable
private fun SwipeToRemove(height: Dp, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val remove by rememberUpdatedState(onRemove)
    Box(
        Modifier.fillMaxWidth().height(height).pointerInput(Unit) {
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
            val revealed = with(LocalDensity.current) { (-offset.value).toDp() }
            Box(Modifier.align(Alignment.CenterEnd).width(revealed).fillMaxHeight().clipToBounds().background(DeleteRed), contentAlignment = Alignment.CenterEnd) {
                Icon(PlayerIcons.RemoveCircle, "Remove", tint = Color.White, modifier = Modifier.padding(end = if (height < RowHeight) 20.dp else 72.dp).size(28.dp))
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
private fun TextAction(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.height(48.dp).pressScale(source).clip(CircleShape)
            .clickable(interactionSource = source, indication = ripple(), onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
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
