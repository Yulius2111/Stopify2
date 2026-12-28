package com.shashwat.stopify.ui.player

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

internal data class DiscText(val title: String, val artist: String, val offline: Boolean)

/** "JUDUL • Artis • online/offline" melengkung di busur kiri piringan, ikut berputar. */
internal fun DrawScope.drawDiscText(c: Offset, r: Float, spin: Float, text: DiscText, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val muted = android.graphics.Color.argb((178 * alpha).toInt(), 0xA8, 0x9B, 0xA3)
    val green = android.graphics.Color.argb((230 * alpha).toInt(), 46, 204, 113)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = r * 0.068f
        typeface = Typeface.DEFAULT_BOLD
    }
    val base = r * 0.84f
    val longest = base * Math.toRadians(250.0).toFloat()
    val status = if (text.offline) "offline" else "online"
    var title = text.title.uppercase()
    var artist = text.artist
    fun head() = "$title • $artist • "
    fun width() = paint.measureText(head() + status)
    // Terlalu panjang: huruf dikecilkan dulu, baru nama dipotong.
    if (width() > longest) paint.textSize *= (longest / width()).coerceAtLeast(0.75f)
    while (width() > longest && title.length > 4) title = title.dropLast(2).trimEnd() + "…"
    while (width() > longest && artist.length > 4) artist = artist.dropLast(2).trimEnd() + "…"

    val sweep = Math.toDegrees((width() / base).toDouble()).toFloat()
    val path = android.graphics.Path().apply {
        addArc(RectF(c.x - base, c.y - base, c.x + base, c.y + base), (170f + spin - sweep / 2) % 360f, 330f)
    }
    drawIntoCanvas { canvas ->
        paint.color = muted
        canvas.nativeCanvas.drawTextOnPath(head(), path, 0f, 0f, paint)
        val start = paint.measureText(head())
        paint.color = if (text.offline) muted else green
        canvas.nativeCanvas.drawTextOnPath(status, path, start, 0f, paint)
    }
}
