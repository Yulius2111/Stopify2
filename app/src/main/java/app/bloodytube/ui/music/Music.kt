package app.bloodytube.ui.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bloodytube.engine.Mood
import app.bloodytube.ui.Chip

@Composable
fun MusicHome(pad: PaddingValues, header: @Composable () -> Unit) {
    var mood by rememberSaveable { mutableStateOf("") }
    val home = homeFeed("")
    val shown = if (mood.isEmpty()) home else homeFeed(mood)
    val state = rememberLazyListState()
    val menu = songMenu()
    OnTabAgain { state.animateScrollToItem(0) }
    ShelfList(shown, state, pad, menu) {
        item("header", "header") { header() }
        item("moods", "moods") { Moods(home.moods, mood) { mood = if (mood == it) "" else it } }
    }
}

/** Always one item tall, so the list keeps its place when the moods arrive. */
@Composable
private fun Moods(moods: List<Mood>, on: String, onPick: (String) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(moods, { i, it -> "$i ${it.name}" }) { _, it -> Chip(it.name, it.key == on) { onPick(it.key) } }
    }
}
