package androidx.compose.material.icons.rounded

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes

public val Icons.Rounded.PlaylistPlay: ImageVector
    get() = _playlistPlay ?: materialIcon(name = "Rounded.PlaylistPlay") {
        addPath(addPathNodes("M3,10h11v2L3,12zM3,6h11v2L3,8zM3,14h7v2L3,16zM16,13v8l6,-4z"), fill = SolidColor(Color.Black))
    }.also { _playlistPlay = it }

private var _playlistPlay: ImageVector? = null
