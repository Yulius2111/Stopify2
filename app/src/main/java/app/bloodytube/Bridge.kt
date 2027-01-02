@file:JvmName("BridgeUi")
package app.bloodytube.ui

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bloodytube.engine.Card
import app.bloodytube.engine.Track

/** Penghubung tampilan asli BloodyTube ke navigasi dan pemutar Stopify. */
sealed interface Spot {
    data object Search : Spot
    data class MusicFound(val query: String) : Spot
    data class Mix(val card: Card) : Spot
}

object Nav {
    /** True selama tab lain yang terlihat: tombol back BloodyTube dimatikan. */
    var playerOpen by mutableStateOf(false)
    /** Halaman yang terbuka di atas Home/Explore. */
    var stack by mutableStateOf(emptyList<Spot>()); private set
    var toTop by mutableIntStateOf(0); private set

    var play: (List<Track>, Int) -> Unit = { _, _ -> }
    var pick: (Track) -> Unit = {}
    var radio: (Track) -> Unit = {}
    var playNext: (Track) -> Unit = {}
    var addQueue: (Track) -> Unit = {}
    var isLiked: (Track) -> Boolean = { false }
    var toggleLike: (Track) -> Unit = {}
    var save: (Context, Card) -> Unit = { _, _ -> }

    fun go(spot: Spot) { if (stack.lastOrNull() != spot) stack = stack + spot }
    fun instead(spot: Spot) { stack = stack.dropLast(1) + spot }
    fun back() { stack = stack.dropLast(1) }
    fun reset() { stack = emptyList(); toTop++ }
}

@Composable
fun across(each: Dp, narrow: Int = 1, most: Int = 4): Int =
    (LocalConfiguration.current.screenWidthDp.dp / each).toInt().coerceIn(narrow, most)
