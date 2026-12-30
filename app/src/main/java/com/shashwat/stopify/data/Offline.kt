package com.shashwat.stopify.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Status tanpa internet, dan lagu mana yang tetap bisa diputar saat itu. */
object Offline {
    var active by mutableStateOf(false)
        private set

    @Volatile private var online = true
    private val main = Handler(Looper.getMainLooper())

    fun install(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun usable(c: NetworkCapabilities?) = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        online = usable(cm.getNetworkCapabilities(cm.activeNetwork))
        refresh()
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                online = usable(capabilities)
                refresh()
            }
            override fun onLost(network: Network) { online = false; refresh() }
        })
    }

    /** Mode "hanya Wi-Fi" tanpa Wi-Fi juga dihitung offline. */
    fun refresh() {
        main.post { active = !online || !WifiGate.allowed }
    }

    private var indexed: List<SpotifyTrack>? = null
    private var index: Map<String, SpotifyTrack> = emptyMap()

    /** File di HP dengan judul dan artis yang sama. */
    fun localCopy(context: Context, track: SpotifyTrack): SpotifyTrack? {
        val songs = LocalMusic.cached
        if (songs !== indexed) {
            val map = HashMap<String, SpotifyTrack>()
            songs.forEach { song -> Liked.key(context, song)?.let { map[it] = song } }
            index = map
            indexed = songs
        }
        return Liked.key(context, track)?.let { index[it] }
    }

    /** Punya filenya sendiri: lagu HP atau unduhan. */
    fun hasFile(context: Context, track: SpotifyTrack): Boolean =
        LocalMusic.isLocal(track.uri) ||
            StopifyDownloadManager.getInstance(context).getDownloadedAudioFile(track.id) != null ||
            YtFiles.uriFor(context, track.id) != null

    fun playable(context: Context, track: SpotifyTrack): Boolean =
        hasFile(context, track) || localCopy(context, track) != null
}
