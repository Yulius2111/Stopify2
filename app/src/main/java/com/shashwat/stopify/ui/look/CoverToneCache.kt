package com.shashwat.stopify.ui.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TONE_PX = 112
private val tones = ConcurrentHashMap<String, Int>()
private val lock = Mutex()

/** Warna tema cover (RGB), dihitung sekali per alamat cover. null kalau gambarnya gagal dimuat. */
suspend fun coverToneOf(context: Context, url: String): Int? = tones[url] ?: lock.withLock {
    tones[url] ?: withContext(Dispatchers.IO) {
        val request = ImageRequest.Builder(context).data(url).size(TONE_PX).allowHardware(false).build()
        val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
        bitmap?.let {
            val small = Bitmap.createScaledBitmap(it, TONE_PX, TONE_PX, true)
            val pixels = IntArray(TONE_PX * TONE_PX)
            small.getPixels(pixels, 0, TONE_PX, 0, 0, TONE_PX, TONE_PX)
            coverTone(pixels)
        }
    }?.also { tones[url] = it }
}
