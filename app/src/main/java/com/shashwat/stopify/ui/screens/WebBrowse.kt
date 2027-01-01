package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/** "Browse all" = halaman cari web Spotify apa adanya; tersimpan di cache, diperbarui tiap pencarian dibuka. */
object WebBrowse {
    private const val SEARCH = "https://open.spotify.com/search"

    /** Diisi Library: membuka halaman web kotak yang diketuk (di Discovery). */
    var open: (String) -> Unit = {}

    private var kept: WebView? = null
    /** Foto tampilan terakhir, penutup selagi halaman dimuat ulang (tidak berkedip). */
    private var shot: android.graphics.Bitmap? = null

    /** Halaman dianggap siap kalau gambar kotaknya sudah muncul. */
    private const val READY = """(function() {
        return document.readyState === 'complete' && Array.prototype.filter.call(document.images,
            function(i) { return i.complete && i.naturalWidth > 0; }).length >= 4;
    })()"""

    private fun snapshot(web: WebView) {
        if (web.width <= 0 || web.height <= 0 || web.alpha < 1f) return
        shot = runCatching {
            android.graphics.Bitmap.createBitmap(web.width, web.height, android.graphics.Bitmap.Config.ARGB_8888).also {
                val canvas = android.graphics.Canvas(it)
                canvas.drawColor(android.graphics.Color.BLACK)
                canvas.translate(-web.scrollX.toFloat(), -web.scrollY.toFloat())
                web.draw(canvas)
            }
        }.getOrNull()
    }

    /** Tunggu halaman siap (paling lama 8 detik), lalu pudarkan dari foto lama ke yang baru. */
    private fun reveal(web: WebView, cover: android.widget.ImageView?, tries: Int = 0) {
        web.postDelayed({
            web.evaluateJavascript(CLEAN) {
                web.evaluateJavascript(READY) { ready ->
                    if (ready != "true" && tries < 40) reveal(web, cover, tries + 1)
                    else {
                        web.animate().alpha(1f).setDuration(350L).start()
                        cover?.animate()?.alpha(0f)?.setDuration(350L)?.withEndAction {
                            (cover.parent as? ViewGroup)?.removeView(cover)
                        }?.start()
                    }
                }
            }
        }, 200L)
    }

    /** Menyembunyikan judul, kotak cari, menu bawah, dan pemutar milik web. */
    private const val CLEAN = """(function() {
        var style = document.getElementById('stopify-browse');
        if (!style && document.head) {
            style = document.createElement('style');
            style.id = 'stopify-browse';
            style.textContent = '.bottomFixed,[data-testid="bottom-tab-navigation"],[data-testid="now-playing-bar"],' +
                '[data-testid="now-playing-widget"],[data-testid="home-banner"],[data-testid="premium-banner"],' +
                '[data-testid="download-button"],[data-testid="masthead-footer"],#onetrust-consent-sdk,header' +
                '{display:none !important}';
            document.head.appendChild(style);
        }
        var titles = document.querySelectorAll('h1,h2,h3');
        for (var i = 0; i < titles.length; i++) {
            if (!/^(browse all|telusuri semua|jelajahi semua)$/i.test(titles[i].textContent.trim())) continue;
            for (var e = titles[i]; e && e.tagName !== 'MAIN' && e !== document.body; e = e.parentElement)
                for (var s = e.previousElementSibling; s; s = s.previousElementSibling) s.style.display = 'none';
        }
    })()"""

    private val TILE = Regex("""^(?:intl-[a-z]+/)?((?:genre|section|concerts|playlist|album|artist|show|episode|audiobook|collection)(?:/.*)?)$""")

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context): WebView {
        val web = WebView(context)
        com.shashwat.stopify.data.WifiGate.guard(web)
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        val ua = web.settings.userAgentString
            .replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s*"""), "")
        web.settings.userAgentString = if (ua.contains("Mobile")) ua else ua.replace(" Safari/", " Mobile Safari/")
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        // Web berupa aplikasi satu halaman: ketukan kotak hanya mengganti alamat.
        web.webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                val path = android.net.Uri.parse(url ?: return).path.orEmpty().trim('/')
                val tile = TILE.matchEntire(path)?.groupValues?.get(1) ?: return
                view.post {
                    if (view.canGoBack()) view.goBack() else view.loadUrl(SEARCH)
                    open(tile)
                }
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?) =
                DiscoveryHost.tracker(request)
        }
        // Isi halaman muncul belakangan, jadi dibersihkan berkala selama tampil.
        web.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            val tick = object : Runnable {
                override fun run() {
                    web.evaluateJavascript(CLEAN, null)
                    web.postDelayed(this, 700L)
                }
            }

            override fun onViewAttachedToWindow(v: android.view.View) { web.post(tick) }
            override fun onViewDetachedFromWindow(v: android.view.View) { web.removeCallbacks(tick) }
        })
        // Kode yang sama dengan Discovery: play, shuffle, love, pemutar web dimatikan.
        SpotifyLink.attach(web)
        web.loadUrl(SEARCH)
        return web
    }

    @Composable
    fun View(modifier: Modifier) {
        val context = LocalContext.current
        val web = remember(context) {
            val old = kept
            if (old != null && old.context === context) {
                // Diperbarui tiap dibuka; selagi dimuat, foto lama yang tampil.
                old.onResume()
                old.reload()
                old
            } else {
                old?.destroy()
                shot = null
                create(context).also { kept = it }
            }
        }
        DisposableEffect(web) {
            onDispose {
                snapshot(web)
                web.onPause()
            }
        }
        AndroidView(
            modifier = modifier,
            factory = {
                (web.parent as? ViewGroup)?.removeView(web)
                val match = ViewGroup.LayoutParams.MATCH_PARENT
                val box = android.widget.FrameLayout(it)
                web.animate().cancel()
                web.alpha = 0f
                box.addView(web, ViewGroup.LayoutParams(match, match))
                val cover = shot?.let { picture ->
                    android.widget.ImageView(it).apply {
                        scaleType = android.widget.ImageView.ScaleType.FIT_START
                        setImageBitmap(picture)
                    }
                }
                if (cover != null) box.addView(cover, ViewGroup.LayoutParams(match, match))
                reveal(web, cover)
                box
            }
        )
    }
}
