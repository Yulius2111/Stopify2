package com.shashwat.stopify.ui.look

/**
 * Warna tema sebuah cover, dihitung dari semua piksel (RGB 0xRRGGBB, alpha diabaikan).
 *
 * Palette bawaan Android tidak dipakai di sini: filternya membuang hue 10-37 (krem, peach, cokelat, warna
 * kulit), sehingga cover hangat terbaca "tanpa warna".
 *
 * Hasilnya abu-abu netral kalau cover pada dasarnya hitam, putih, atau abu: warna kecil di sudut tidak boleh
 * mewarnai seluruh pemutar.
 */
fun coverTone(pixels: IntArray): Int {
    val bins = 24 // selebar 15 derajat
    val weight = FloatArray(bins)
    val red = LongArray(bins)
    val green = LongArray(bins)
    val blue = LongArray(bins)
    val count = IntArray(bins)
    var colorful = 0
    var light = 0L
    for (p in pixels) {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        light += (max + min) / 2
        val chroma = max - min
        // Chroma di bawah ~12% atau hampir hitam/putih dianggap tidak berwarna.
        if (chroma < 31 || max + min < 41 || max + min > 469) continue
        colorful++
        var hue = when (max) {
            r -> 60f * (g - b) / chroma
            g -> 60f * (b - r) / chroma + 120f
            else -> 60f * (r - g) / chroma + 240f
        }
        if (hue < 0f) hue += 360f
        val i = (hue / 15f).toInt() % bins
        weight[i] += chroma / 255f
        red[i] += r.toLong()
        green[i] += g.toLong()
        blue[i] += b.toLong()
        count[i]++
    }
    // Kurang dari 18% berwarna: netral.
    if (pixels.isEmpty() || colorful < pixels.size * 0.18f) {
        val grey = if (pixels.isEmpty()) 128 else (light / pixels.size).toInt()
        return (grey shl 16) or (grey shl 8) or grey
    }
    fun around(i: Int) = intArrayOf((i + bins - 1) % bins, i, (i + 1) % bins)
    var best = 0
    var bestWeight = -1f
    for (i in 0 until bins) {
        val w = around(i).fold(0f) { sum, k -> sum + weight[k] } + weight[i] * 0.01f
        if (w > bestWeight) {
            best = i
            bestWeight = w
        }
    }
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0
    for (k in around(best)) {
        r += red[k]
        g += green[k]
        b += blue[k]
        n += count[k]
    }
    return ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
}
