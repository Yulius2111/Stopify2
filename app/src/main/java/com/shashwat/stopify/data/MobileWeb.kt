package com.shashwat.stopify.data

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/** Satu definisi mode HP untuk semua WebView Spotify, dipasang sebelum halaman pertama dimuat. */
fun WebSettings.mobileWeb() {
    var ua = userAgentString.orEmpty().replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
    if (!ua.contains("Android")) {
        ua = "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    } else if (!ua.contains("Mobile")) {
        // UA tablet tidak memuat kata "Mobile", lalu Spotify menolaknya: samakan dengan HP.
        ua = ua.replace(" Safari/", " Mobile Safari/")
    }
    userAgentString = ua
    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        WebSettingsCompat.setUserAgentMetadata(this, UserAgentMetadata.Builder().setMobile(true).setPlatform("Android").build())
    }
}
