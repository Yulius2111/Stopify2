package com.shashwat.stopify

import android.app.Application
import com.shashwat.stopify.data.SongDb
import com.shashwat.stopify.data.WifiGate

class StopifyApp : Application(), coil.ImageLoaderFactory {
    // Cover disimpan lebih banyak di RAM supaya tidak diunduh atau dibaca ulang.
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.35).build() }
        .build()

    override fun onCreate() {
        super.onCreate()
        com.shashwat.stopify.data.Liked.app = this
        WifiGate.install(this)
        com.shashwat.stopify.data.Offline.install(this)
        SongDb.warmUp(this)
    }
}
