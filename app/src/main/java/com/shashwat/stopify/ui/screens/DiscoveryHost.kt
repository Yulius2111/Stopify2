package com.shashwat.stopify.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * Wadah web Discovery: halamannya tetap hidup saat pindah tab, muat ulang ditutup foto halaman lama,
 * dan geseran di area kosong diteruskan ke tab.
 */
@SuppressLint("ViewConstructor")
class DiscoveryHost(context: Context, private val web: WebView) : FrameLayout(context) {
    /** Diisi skrip halaman: true bila sentuhan tidak berada di daftar yang bisa digeser. */
    var free = false
    var onSwipe: (Float) -> Unit = {}
    var onSwipeEnd: (Float) -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    private var locked = false
    private var tracker: VelocityTracker? = null
    private var cover: FrameLayout? = null
    private var covering = false
    private val timeout = Runnable { uncover() }

    init {
        // Pakai lebih banyak RAM: proses web tidak gampang dimatikan.
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setBackgroundColor(0xFF121212.toInt())
    }

    private val show = Runnable { web.animate().alpha(1f).setDuration(250L).start() }

    /** Dipasang lagi ke layar: web memudar masuk setelah siap digambar, bukan berkedip. */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (cover != null) return
        web.animate().cancel()
        web.alpha = 0f
        web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) { show.run() }
        })
        postDelayed(show, 600L)
    }

    /** Pindah halaman dari aplikasi: ditutup warna latar sampai halaman baru siap, lalu memudar. */
    fun load(url: String) {
        veil()
        web.evaluateJavascript("window.__veil=1") { web.loadUrl(url) }
    }

    private fun veil() {
        if (cover != null) return
        val layer = FrameLayout(context).apply { setBackgroundColor(0xFF121212.toInt()) }
        cover = layer
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        postDelayed(timeout, 8_000L)
        watch(layer, 0)
    }

    private fun watch(layer: FrameLayout, tries: Int) {
        postDelayed({
            if (cover !== layer) return@postDelayed
            web.evaluateJavascript(
                "!window.__veil && document.readyState === 'complete' && Array.prototype.filter.call(" +
                    "document.images, function(i) { return i.complete && i.naturalWidth > 0; }).length >= 3"
            ) { ready ->
                if (ready == "true" || tries >= 40) uncover() else watch(layer, tries + 1)
            }
        }, 150L)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Posisi layar, supaya hitungan tidak ikut bergeser bersama halaman.
        val screen = MotionEvent.obtain(ev).apply { offsetLocation(ev.rawX - ev.x, ev.rawY - ev.y) }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = ev.rawX
            downY = ev.rawY
            dragging = false
            locked = false
            free = cover != null
            tracker?.recycle()
            tracker = VelocityTracker.obtain()
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        tracker?.addMovement(screen)
        screen.recycle()
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (!dragging) locked = true
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging && !locked) {
                    if (abs(dy) > slop && abs(dy) > abs(dx)) locked = true
                    else if (free && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                        dragging = true
                        lastX = ev.rawX
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                }
                if (dragging) {
                    onSwipe(lastX - ev.rawX)
                    lastX = ev.rawX
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                tracker?.computeCurrentVelocity(1000)
                onSwipeEnd(tracker?.xVelocity ?: 0f)
                return true
            }
        }
        return if (dragging) true else super.dispatchTouchEvent(ev)
    }

    fun reload() {
        if (covering || cover != null) return
        val window = (context as? android.app.Activity)?.window
        if (width <= 0 || height <= 0) {
            web.reload()
            return
        }
        covering = true
        val shot = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (Build.VERSION.SDK_INT >= 26 && window != null) {
            val at = IntArray(2)
            getLocationInWindow(at)
            PixelCopy.request(window, Rect(at[0], at[1], at[0] + width, at[1] + height), shot, { result ->
                if (result != PixelCopy.SUCCESS) web.draw(Canvas(shot))
                coverAndReload(shot)
            }, Handler(Looper.getMainLooper()))
        } else {
            web.draw(Canvas(shot))
            coverAndReload(shot)
        }
    }

    private fun coverAndReload(shot: Bitmap) {
        covering = false
        val density = resources.displayMetrics.density
        val layer = FrameLayout(context)
        layer.addView(ImageView(context).apply { setImageBitmap(shot) },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        layer.addView(ProgressBar(context).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFF1ED760.toInt())
        }, LayoutParams((36 * density).toInt(), (36 * density).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = (120 * density).toInt() })
        cover = layer
        addView(layer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        postDelayed(timeout, 11_000L)
        web.reload()
    }

    fun uncover() {
        val layer = cover ?: return
        removeCallbacks(timeout)
        layer.animate().alpha(0f).setDuration(350L).withEndAction {
            removeView(layer)
            if (cover === layer) cover = null
        }.start()
    }

    companion object {
        private val adHosts = listOf("doubleclick.net", "google-analytics.com", "googletagmanager.com",
            "googlesyndication.com", "googleadservices.com", "scorecardresearch.com", "hotjar.com", "sentry.io")

        /** Iklan dan pelacak dijawab kosong supaya tidak ikut memakan jaringan. */
        fun tracker(request: android.webkit.WebResourceRequest?): android.webkit.WebResourceResponse? {
            val uri = request?.url ?: return null
            val host = uri.host.orEmpty()
            val path = uri.path.orEmpty()
            val stats = host == "music.youtube.com" && (path.startsWith("/youtubei/v1/log_event") ||
                path.startsWith("/api/stats/") || path.startsWith("/ptracking"))
            if (!stats && adHosts.none { host == it || host.endsWith(".$it") }) return null
            return android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
        }

        /** true selama web Discovery ada di halaman dalam (bukan halaman utamanya). */
        var deep by mutableStateOf(false)
            private set
        private var kept: DiscoveryHost? = null

        /** Tinggi bar Home/Search milik aplikasi (dp). */
        const val NAV = 50
        /** true selama tab Discovery tampil tanpa halaman lain di atasnya. */
        var nav by mutableStateOf(false)
        /** true selama web berada di halaman Search. */
        var searching by mutableStateOf(false)
            private set

        /** Pindah Home/Search lewat tautan milik web sendiri, tanpa memuat ulang halaman. */
        fun tab(search: Boolean) {
            val web = kept?.web ?: return
            if (android.net.Uri.parse(web.url ?: return).host != "open.spotify.com") return
            fromHome = false
            val path = if (search) "/search" else "/"
            val link = if (search) "a[href$=\"/search\"]" else "a[href=\"/\"]"
            web.evaluateJavascript(
                "(function(){var a=document.querySelector('[data-testid=\"bottom-tab-navigation\"] $link');" +
                    "if(a)a.click();else if(location.pathname!=='$path'){history.pushState({},'','$path');" +
                    "dispatchEvent(new PopStateEvent('popstate'))}window.__stopifyTop?window.__stopifyTop():window.scrollTo(0,0)})()", null
            )
        }
        private var keptSession = ""

        fun visited(web: WebView, url: String?) {
            if (kept?.web !== web) return
            val path = android.net.Uri.parse(url ?: return).path.orEmpty().trim('/')
            deep = path.isNotEmpty() && !path.matches(Regex("intl-[a-z]+"))
            searching = path.replace(Regex("^intl-[a-z]+/"), "").startsWith("search")
            if (!fromHome) return
            val at = web.copyBackForwardList().currentIndex
            if (entry < 0) {
                if (path.endsWith(opened)) entry = at
            } else if (at < entry || !deep) leave() // termasuk panah kecil di halaman web
        }

        /** true selama halaman dibuka dari playlist di Home. */
        var fromHome by mutableStateOf(false)
        /** Diminta kembali ke tab Home. */
        var goHome by mutableStateOf(false)
        private var opened = ""
        private var entry = -1
        private var pending: String? = null

        /** Hanya membuka link playlist-nya, tidak mengimpor lagu apa pun. */
        fun openFromHome(id: String) = openPathFromHome("playlist/$id")

        fun openPathFromHome(path: String) {
            opened = path
            entry = -1
            fromHome = true
            val url = "https://open.spotify.com/$opened"
            val web = kept?.web
            if (web == null) pending = url
            else if (web.url?.substringBefore('?')?.endsWith(opened) == true) entry = web.copyBackForwardList().currentIndex
            else kept?.load(url)
        }

        /** Dari Browse all: dibuka sebagai halaman Discovery biasa, back tidak pulang ke Home. */
        fun openInDiscovery(path: String) {
            fromHome = false
            val url = "https://open.spotify.com/$path"
            val host = kept
            if (host == null) pending = url
            else if (host.web.url?.substringBefore('?')?.endsWith(path) != true) host.load(url)
        }

        private fun leave() {
            fromHome = false
            goHome = true
        }

        /** Sama dengan panah kecil di halaman web. */
        fun back() {
            val web = kept?.web ?: return
            if (fromHome && (!web.canGoBack() || web.url?.substringBefore('?')?.endsWith(opened) == true)) {
                if (web.canGoBack()) web.goBack()
                leave()
                return
            }
            if (web.canGoBack()) web.goBack() else web.loadUrl("https://open.spotify.com/")
        }

        /** [keep] = halaman disimpan dan dipakai lagi selama layar dan akunnya masih sama. */
        fun obtain(context: Context, session: String, keep: Boolean, create: () -> WebView): DiscoveryHost {
            val old = kept
            if (keep && old != null && old.context === context && keptSession == session) {
                (old.parent as? ViewGroup)?.removeView(old)
                pending?.let { old.load(it) }
                pending = null
                return old
            }
            val host = DiscoveryHost(context, create())
            if (keep) {
                old?.let {
                    (it.parent as? ViewGroup)?.removeView(it)
                    it.removeAllViews()
                    it.web.destroy()
                }
                kept = host
                deep = false
                keptSession = session
                host.veil()
                pending?.let { host.load(it) }
                pending = null
            }
            return host
        }
    }
}
