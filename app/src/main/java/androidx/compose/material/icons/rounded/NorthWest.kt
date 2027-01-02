package androidx.compose.material.icons.rounded

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes

public val Icons.Rounded.NorthWest: ImageVector
    get() = _northWest ?: materialIcon(name = "Rounded.NorthWest") {
        addPath(addPathNodes("M5,15h2V8.41L18.59,20L20,18.59L8.41,7H15V5H5V15z"), fill = SolidColor(Color.Black))
    }.also { _northWest = it }

private var _northWest: ImageVector? = null
