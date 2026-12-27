package androidx.compose.material.icons.rounded

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes

public val Icons.Rounded.MoreHoriz: ImageVector
    get() {
        _moreHoriz?.let { return it }
        return materialIcon(name = "Rounded.MoreHoriz") {
            addPath(
                pathData = addPathNodes("M6,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM18,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"),
                fill = SolidColor(Color.Black)
            )
        }.also { _moreHoriz = it }
    }

private var _moreHoriz: ImageVector? = null
