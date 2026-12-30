package com.shashwat.stopify.data

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import java.io.IOException
import java.net.*
import java.util.Collections
import java.util.WeakHashMap

/** Mode "hanya Wi-Fi" (default aktif): semua koneksi aplikasi tidak boleh memakai paket data. */
object WifiGate {
    private const val PREF = "pref_wifi_only"
    private lateinit var app: Context
    private lateinit var cm: ConnectivityManager
    @Volatile private var enabled = true
    @Volatile private var wifi: Network? = null
    private val webViews = Collections.newSetFromMap(WeakHashMap<WebView, Boolean>())

    val allowed: Boolean get() = !enabled || wifi != null

    private fun prefs() = app.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) =
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getBoolean(PREF, true)

    fun setEnabled(value: Boolean) {
        enabled = value
        prefs().edit().putBoolean(PREF, value).apply()
        apply()
    }

    fun install(application: Application) {
        app = application
        cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        enabled = isEnabled(app)

        // OkHttp (termasuk Coil): diarahkan ke proxy yang tidak ada saat diblokir.
        val system = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> =
                if (!allowed) listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("wifi-only.invalid", 9)))
                else system?.select(uri) ?: listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: SocketAddress?, e: IOException?) {
                if (allowed) system?.connectFailed(uri, sa, e)
            }
        })
        // HttpURLConnection (termasuk ExoPlayer): dibatalkan sebelum tersambung.
        val cookies = CookieHandler.getDefault()
        CookieHandler.setDefault(object : CookieHandler() {
            override fun get(uri: URI, headers: Map<String, List<String>>): Map<String, List<String>> {
                if (!allowed) throw IOException("Hanya Wi-Fi: tidak ada Wi-Fi")
                return cookies?.get(uri, headers) ?: emptyMap()
            }
            override fun put(uri: URI, headers: Map<String, List<String>>) { cookies?.put(uri, headers) }
        })

        @Suppress("DEPRECATION")
        wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.let { c ->
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            } == true
        }
        apply()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { wifi = network; apply() }
            override fun onLost(network: Network) {
                if (wifi == network) { wifi = null; apply() }
            }
        })
    }

    /** WebView tidak memakai proxy Java, jadi diblokir lewat pengaturannya sendiri. */
    fun guard(view: WebView) {
        webViews.add(view)
        view.settings.blockNetworkLoads = !allowed
    }

    private fun apply() {
        // Saat Wi-Fi hilang proses sengaja tetap terikat ke jaringan lama, sehingga tidak pindah ke data.
        if (!enabled) cm.bindProcessToNetwork(null) else wifi?.let { cm.bindProcessToNetwork(it) }
        Offline.refresh()
        Handler(Looper.getMainLooper()).post {
            webViews.toList().forEach { it.settings.blockNetworkLoads = !allowed }
        }
    }
}
