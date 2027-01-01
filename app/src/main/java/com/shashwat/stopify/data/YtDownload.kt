package com.shashwat.stopify.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** "Download YT": cari lagunya di YouTube Music lalu bagikan link-nya ke aplikasi Maglev. */
object YtDownload {
    private const val TAG = "YtDownload"
    private const val SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
    private const val SONGS_ONLY = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

    private const val VIDEOS_ONLY = "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"
    private val videoCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /** Calon video, terbaik dulu: video klip lalu versi lagu (sebagian video menolak di-embed). */
    suspend fun videoIds(track: SpotifyTrack): List<String> = videoCache[track.id] ?: withContext(Dispatchers.IO) {
        try {
            val query = "${track.artist} ${track.name}"
            val ids = listOf(VIDEOS_ONLY, SONGS_ONLY).flatMap { params ->
                search(query, params).mapNotNull { hit ->
                    YtMatcher.score(hit, track.name, track.artist, track.durationMs)?.let { hit.videoId to it }
                }.sortedByDescending { it.second }.take(3).map { it.first }
            }.distinct()
            if (ids.isNotEmpty()) videoCache[track.id] = ids
            ids
        } catch (e: Exception) {
            Log.w(TAG, "Video tidak didapat", e)
            emptyList()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Video yang sama dengan yang dipakai tombol Download YT. */
    suspend fun findId(track: SpotifyTrack, client: SpotifyWebClient?): String? =
        withContext(Dispatchers.IO) { find(track, client)?.videoId }

    /** Diatur di Pengaturan: menyala = kirim link ke Maglev, mati = unduh audionya di sini. */
    const val MAGLEV_KEY = "pref_dl_maglev"

    fun choose(context: Context, track: SpotifyTrack) {
        val maglev = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getBoolean(MAGLEV_KEY, false)
        if (maglev) start(context, track) else saveHere(context, track)
    }

    private fun saveHere(context: Context, track: SpotifyTrack) {
        val app = context.applicationContext
        val manager = StopifyDownloadManager.getInstance(app)
        // Sudah pernah diunduh = download ulang.
        val again = manager.isDownloaded(track.id) || YtFiles.wasSaved(app, track.id)
        manager.enqueue(track, youtube = true, again = again)
    }

    /**
     * Link untuk diunduh: pilihanmu sendiri atau yang sudah terbukti benar, selain itu dicari lewat AI Mode.
     * null = pakai pencocokan biasa.
     */
    suspend fun linkFor(context: Context, track: SpotifyTrack): String? =
        VideoPick.saved(context, track) ?: YtDefault.get(context, track.id)?.id
            ?: com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(track)?.id
            ?: VideoPick.proven(context, track)
            ?: com.shashwat.stopify.ui.player.AiLinks.find(track)

    /** Sama seperti [linkFor], tetapi video [skip] (pilihanmu) tidak dipakai. */
    suspend fun linkWithout(context: Context, track: SpotifyTrack, skip: String?): String? =
        VideoPick.saved(context, track)?.takeIf { it != skip }
            ?: com.shashwat.stopify.ui.screens.YtMusicLink.videoOf(track)?.id?.takeIf { it != skip }
            ?: VideoPick.proven(context, track)?.takeIf { it != skip }
            ?: com.shashwat.stopify.ui.player.AiLinks.find(track)?.takeIf { it != skip }

    fun start(context: Context, track: SpotifyTrack) {
        val app = context.applicationContext
        val client = StopifyDownloadManager.getInstance(app).client
        scope.launch {
            try {
                val id = linkFor(app, track) ?: withContext(Dispatchers.IO) { find(track, client) }?.videoId
                if (id == null) searchOnYouTube(app, track)
                else share(app, "https://music.youtube.com/watch?v=$id")
            } catch (e: Exception) {
                Log.e(TAG, "Pencarian gagal", e)
                toast(app, "Download YT gagal: ${e.message}")
            }
        }
    }

    // urutan spotDL: ISRC dulu, lalu daftar lagu, terakhir semua hasil (termasuk video)
    private suspend fun find(track: SpotifyTrack, client: SpotifyWebClient?): YtMatcher.Hit? {
        val isrc = client?.let { isrc(track.id, it) }
        if (isrc != null) {
            match(search(isrc, SONGS_ONLY), track)?.let { return it }
        }
        val query = "${track.artist} ${track.name}"
        return match(search(query, SONGS_ONLY), track) ?: match(search(query, null), track)
    }

    private fun match(hits: List<YtMatcher.Hit>, track: SpotifyTrack) =
        YtMatcher.best(hits, track.name, track.artist, track.durationMs)

    /** ISRC hanya pelengkap: kalau Spotify menolak, pencarian biasa tetap jalan. */
    internal suspend fun isrc(trackId: String, client: SpotifyWebClient): String? = try {
        client.getAccessToken().getOrNull()?.let { token ->
            val request = Request.Builder()
                .url("https://api.spotify.com/v1/tracks/$trackId")
                .header("Authorization", "Bearer $token")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else JSONObject(response.body?.string().orEmpty())
                    .optJSONObject("external_ids")?.optString("isrc")?.ifEmpty { null }
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "ISRC tidak didapat", e)
        null
    }

    private fun search(query: String, params: String?): List<YtMatcher.Hit> {
        val client = JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", "1.20240101.01.00")
            .put("hl", "en")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("query", query)
        if (params != null) body.put("params", params)
        val request = Request.Builder()
            .url(SEARCH_URL)
            .header("User-Agent", SpotifyWebClient.USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("YouTube Music HTTP ${response.code}")
            YtMatcher.parse(JSONObject(response.body?.string().orEmpty()))
        }
    }

    // Tidak ketemu: buka aplikasi YouTube langsung di halaman hasil pencarian.
    private fun searchOnYouTube(context: Context, track: SpotifyTrack) {
        val artist = track.artist.takeUnless { it == "Artis tidak dikenal" }.orEmpty()
        val url = Uri.parse("https://www.youtube.com/results").buildUpon()
            .appendQueryParameter("search_query", "$artist ${track.name}".trim()).build()
        val view = Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(Intent(view).setPackage("com.google.android.youtube"))
        } catch (e: ActivityNotFoundException) {
            // Aplikasi YouTube tidak ada: buka lewat browser atau aplikasi lain yang bisa.
            runCatching { context.startActivity(view) }
                .onFailure { toast(context, "Tidak ada aplikasi untuk membuka YouTube.") }
        }
    }

    // langsung ke Maglev kalau terpasang; kalau tidak, tampilkan menu Bagikan
    private fun share(context: Context, url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
            .putExtra("download_type", "audio") // dibaca Maglev: langsung pilih audio
        val pm = context.packageManager
        val maglev = pm.queryIntentActivities(send, 0).firstOrNull {
            it.activityInfo.packageName.contains("maglev", ignoreCase = true) ||
                it.loadLabel(pm).toString().contains("maglev", ignoreCase = true)
        }
        val intent = if (maglev != null) {
            send.setClassName(maglev.activityInfo.packageName, maglev.activityInfo.name)
        } else {
            Intent.createChooser(send, "Download YT")
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
