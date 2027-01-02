package com.shashwat.stopify.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/** Autoplay dan picture-in-picture, seperti di pengaturan BloodyTube. */
object PlayPrefs {
    val autoplay = mutableStateOf(true)
    val pip = mutableStateOf(true)
    /** Mode video sedang terbuka: hanya saat itu jendela kecil dipakai. */
    var videoOn = false
    /** Aplikasi sedang berupa jendela kecil. */
    val small = mutableStateOf(false)

    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    fun load(context: Context) {
        autoplay.value = prefs(context).getBoolean("autoplay", true)
        pip.value = prefs(context).getBoolean("pip", true)
    }

    fun setAutoplay(context: Context, on: Boolean) { autoplay.value = on; prefs(context).edit().putBoolean("autoplay", on).apply() }
    fun setPip(context: Context, on: Boolean) { pip.value = on; prefs(context).edit().putBoolean("pip", on).apply() }
}
