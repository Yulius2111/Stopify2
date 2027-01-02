@file:JvmName("BridgeUi")
package app.bloodytube.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bloodytube.engine.Card
import app.bloodytube.engine.Track

/** Penghubung tampilan asli BloodyTube ke navigasi dan pemutar Stopify. */
sealed interface Spot { data class Mix(val card: Card) : Spot }

object Nav {
    var playerOpen = false
    var wanted by mutableStateOf<Card?>(null)
    var play: (List<Track>, Int) -> Unit = { _, _ -> }
    var pick: (Track) -> Unit = {}
    fun go(spot: Spot) { if (spot is Spot.Mix) wanted = spot.card }
}

@Composable
fun across(each: Dp, narrow: Int = 1, most: Int = 4): Int =
    (LocalConfiguration.current.screenWidthDp.dp / each).toInt().coerceIn(narrow, most)
