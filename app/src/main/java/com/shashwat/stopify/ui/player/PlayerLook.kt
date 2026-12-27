package com.shashwat.stopify.ui.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.shashwat.stopify.ui.look.MeshPalette

/** Flat, muted colours taken from the cover. */
internal data class PlayerLook(val background: Color, val sheet: Color, val accent: Color)

internal fun playerLookOf(palette: MeshPalette): PlayerLook {
    val source = palette.colors.firstOrNull { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) >= 0.08f }
    val hsl = floatArrayOf(248f, 0.25f, 0.2f)
    if (source != null) ColorUtils.colorToHSL(source.toArgb(), hsl)
    val hue = hsl[0]
    val sat = hsl[1].coerceIn(0.18f, 0.28f)
    fun tone(s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(hue, s, l)))
    return PlayerLook(background = tone(sat, 0.2f), sheet = tone(sat, 0.235f), accent = tone(0.26f, 0.69f))
}

internal object PlayerIcons {
    private fun icon(path: String, stroke: Boolean = false): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                fill = if (stroke) null else SolidColor(Color.Black),
                stroke = if (stroke) SolidColor(Color.Black) else null,
                strokeLineWidth = if (stroke) 2f else 0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            .build()

    val Rewind = icon("M11 18V6l-8.5 6 8.5 6zM11.5 12l8.5 6V6l-8.5 6z")
    val Forward = icon("M4 18l8.5-6L4 6v12zM13 6v12l8.5-6L13 6z")
    val Sliders = icon("M8 3v5M8 14v7M16 3v11M16 20v1M6 11a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M14 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", stroke = true)
    val QueueShuffle = icon("M3 6h6M3 12h7M3 19h17M13 4l7 7M13 11l7-7M17 4h3v3M17 11h3v-3", stroke = true)
    val Locate = icon("M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", stroke = true)
    val Broom = icon("M10 4a2 2 0 0 1 4 0v6h4v4H6v-4h4V4zM6 14l-1 7h14l-1-7M10 21v-3", stroke = true)
    val Handle = icon("M5 9h14M5 15h14", stroke = true)
    val Bars = icon("M5 10v6M10 6v12M15 10v6M20 9v8", stroke = true)
    val RemoveCircle = icon("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0M8 12h8", stroke = true)
    val RepeatOne = icon("M7 7h10v3l4-4-4-4v3H5v6h2V7zM17 17H7v-3l-4 4 4 4v-3h12v-6h-2v4zM13 15V9h-1l-2 1v1h1.5v4H13z")
}
