package com.shashwat.stopify.ui.player

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.cos
import kotlin.math.sin

/** Dua tulisan "online" hijau melengkung di tepi piringan, berseberangan dan ikut berputar. */
internal fun DrawScope.drawOnlineLabels(c: Offset, r: Float, spin: Float, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(46, 204, 113)
        this.alpha = (alpha * 255).toInt()
        textSize = r * 0.052f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val base = r * 0.985f
    val half = Math.toDegrees((paint.measureText("online") / 2 / base).toDouble()).toFloat()
    val oval = RectF(c.x - base, c.y - base, c.x + base, c.y + base)
    drawIntoCanvas { canvas ->
        for (end in 0..1) {
            val mid = 136f + spin + end * 180f
            // Sapuan negatif: huruf menghadap ke pusat, seperti di contoh.
            val path = android.graphics.Path().apply { addArc(oval, mid + 30f, -60f) }
            canvas.nativeCanvas.drawTextOnPath("online", path, 0f, 0f, paint)
            val a = Math.toRadians((mid + half + 2.2f).toDouble())
            val dr = base - paint.textSize * 0.28f
            canvas.nativeCanvas.drawCircle(c.x + dr * cos(a).toFloat(), c.y + dr * sin(a).toFloat(), paint.textSize * 0.16f, paint)
        }
    }
}
