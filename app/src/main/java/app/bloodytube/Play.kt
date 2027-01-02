package app.bloodytube.play

import app.bloodytube.data.Side
import kotlinx.coroutines.flow.MutableStateFlow

data class Item(val id: String, val side: Side = Side.Music)
data class Now(val item: Item? = null, val playing: Boolean = false)
object Play { val now = MutableStateFlow(Now()) }
