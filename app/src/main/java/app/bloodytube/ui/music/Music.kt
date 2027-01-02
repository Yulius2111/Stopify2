package app.bloodytube.ui.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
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
        // Satu deret: profil dan cari tetap di kiri, chip di kanannya bisa digeser.
        item("header", "header") {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                header()
                Moods(home.moods, mood, Modifier.weight(1f)) { mood = if (mood == it) "" else it }
            }
        }
    }
}

@Composable
private fun Moods(moods: List<Mood>, on: String, modifier: Modifier, onPick: (String) -> Unit) {
    LazyRow(modifier.padding(start = 4.dp), contentPadding = PaddingValues(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(moods, { i, it -> "$i ${it.name}" }) { _, it -> Chip(it.name, it.key == on) { onPick(it.key) } }
    }
}
