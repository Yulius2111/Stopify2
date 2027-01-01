package com.shashwat.stopify.ui.player

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

internal data class DiscText(val title: String, val artist: String, val offline: Boolean, val kbps: Int? = null, val from: String = "")

/** Warna tulisan sumber: merah YouTube, hijau Spotify, abu-abu lokal. */
internal fun sourceColor(from: String): Color = when {
    from.startsWith("YouTube") -> Color(0xFFFF5252)
    from == "Spotify" -> Color(0xFF7FAE8E)
    else -> Color(0xFFA89BA3)
}

/** "JUDUL • Artis • online/offline" melengkung di busur kiri-bawah piringan, ikut berputar. */
internal fun DrawScope.drawDiscText(c: Offset, r: Float, spin: Float, text: DiscText, accent: Color, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val muted = android.graphics.Color.argb((178 * alpha).toInt(), 0xA8, 0x9B, 0xA3)
    // Judul ikut warna cover, lembut saja: cukup beda dari nama artis, tidak mencolok.
    // Cover yang nyaris abu-abu dibiarkan netral, tidak dipaksa berwarna.
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    if (hsv[1] > 0.08f) hsv[1] = hsv[1].coerceIn(0.22f, 0.38f)
    hsv[2] = 0.86f
    val bright = android.graphics.Color.HSVToColor((225 * alpha).toInt(), hsv)
    val tone = sourceColor(text.from).copy(alpha = 0.9f * alpha).toArgb()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = r * 0.068f
        typeface = Typeface.DEFAULT_BOLD
    }
    val base = r * 0.84f
    val longest = base * Math.toRadians(250.0).toFloat()
    val status = text.from
    val rate = text.kbps?.let { " • ${it}kbps" }.orEmpty()
    var title = text.title.uppercase()
    var artist = text.artist
    fun head() = "$title • $artist • "
    fun width() = paint.measureText(head() + status + rate)
    // Terlalu panjang: huruf dikecilkan dulu, baru nama dipotong.
    if (width() > longest) paint.textSize *= (longest / width()).coerceAtLeast(0.75f)
    while (width() > longest && title.length > 4) title = title.dropLast(2).trimEnd() + "…"
    while (width() > longest && artist.length > 4) artist = artist.dropLast(2).trimEnd() + "…"

    val sweep = Math.toDegrees((width() / base).toDouble()).toFloat()
    // Jalurnya berlawanan jarum jam: kepala huruf menghadap ke pusat, jadi tegak dan terbaca
    // dari kiri ke kanan di bagian bawah piringan. Garis dasar digeser keluar setinggi huruf
    // supaya tulisannya tetap di pita yang sama.
    val edge = base + paint.textSize * 0.72f
    val path = android.graphics.Path().apply {
        addArc(RectF(c.x - edge, c.y - edge, c.x + edge, c.y + edge), (170f + spin + sweep / 2) % 360f, -330f)
    }
    drawIntoCanvas { canvas ->
        paint.color = bright
        canvas.nativeCanvas.drawTextOnPath(title, path, 0f, 0f, paint)
        paint.color = muted
        canvas.nativeCanvas.drawTextOnPath(" • $artist • ", path, paint.measureText(title), 0f, paint)
        val start = paint.measureText(head())
        paint.color = tone
        canvas.nativeCanvas.drawTextOnPath(status, path, start, 0f, paint)
        paint.color = muted
        canvas.nativeCanvas.drawTextOnPath(rate, path, start + paint.measureText(status), 0f, paint)
    }
}
