package com.shashwat.stopify.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class DownloadState { QUEUED, DOWNLOADING, FAILED }

/** One entry of the download queue, shown with its progress in the Library. */
data class DownloadJob(
    val track: SpotifyTrack,
    val progress: Float = 0f,
    val state: DownloadState = DownloadState.QUEUED,
    val error: String? = null,
    /** Audio diambil dari YouTube, bukan dari Spotify. */
    val youtube: Boolean = false,
    /** Lagu ini sudah pernah diunduh: file lamanya diganti. */
    val again: Boolean = false
)

class StopifyDownloadManager private constructor(private val appContext: Context) {

    companion object {
        private const val TAG = "StopifyDownloadMgr"
        private const val DOWNLOADS_DIR_NAME = "downloads"

        @Volatile
        private var INSTANCE: StopifyDownloadManager? = null

        fun getInstance(context: Context): StopifyDownloadManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: StopifyDownloadManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val downloadsDir = File(appContext.filesDir, DOWNLOADS_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _downloadedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedTrackIds: StateFlow<Set<String>> = _downloadedTrackIds.asStateFlow()

    private val _downloadedTracks = MutableStateFlow<List<SpotifyTrack>>(emptyList())
    val downloadedTracks: StateFlow<List<SpotifyTrack>> = _downloadedTracks.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val managerScope = CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    /** Queued, running and failed downloads, oldest first. Finished ones leave this list. */
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    private val slots = kotlinx.coroutines.sync.Semaphore(2)

    private val notifier = DownloadNotifier(appContext)
    /** Nomor antrean terbaru per lagu, supaya unduhan yang dibatalkan tidak ikut jalan. */
    private val tickets = ConcurrentHashMap<String, Long>()
    private val nextTicket = java.util.concurrent.atomic.AtomicLong()

    private fun setJob(track: SpotifyTrack, transform: (DownloadJob) -> DownloadJob) {
        synchronized(_jobs) {
            val cur = _jobs.value
            val idx = cur.indexOfFirst { it.track.id == track.id }
            _jobs.value = if (idx >= 0) cur.toMutableList().also { it[idx] = transform(it[idx]) }
            else cur + transform(DownloadJob(track))
        }
    }

    private fun dropJob(trackId: String) {
        synchronized(_jobs) { _jobs.value = _jobs.value.filter { it.track.id != trackId } }
    }

    /** Queues one track; ignored when it is already saved or already queued. */
    fun enqueue(track: SpotifyTrack, clientOverride: SpotifyWebClient? = null, youtube: Boolean = false, again: Boolean = false) {
        val existing = _jobs.value.firstOrNull { it.track.id == track.id }
        val redo = again || existing?.again == true
        if (isDownloaded(track.id) && !redo) return
        if (existing != null && existing.state != DownloadState.FAILED) return
        val activeClient = clientOverride ?: client
        // Dicoba ulang dari daftar unduhan: tetap pakai sumber yang sama.
        val fromYouTube = youtube || existing?.youtube == true || track.uri.startsWith("youtube:")
        if (activeClient == null) {
            _downloadStatusMessage.value = "Download failed: Spotify client not ready"
            return
        }
        setJob(track) { it.copy(progress = 0f, state = DownloadState.QUEUED, error = null, youtube = fromYouTube, again = redo) }
        _downloadStatusMessage.value = "Queued '${track.name}' for download"
        val ticket = nextTicket.incrementAndGet()
        tickets[track.id] = ticket
        notifier.queued(track, redo)
        managerScope.launch {
            slots.acquire()
            try {
                if (tickets[track.id] != ticket) return@launch // sudah dibatalkan
                setJob(track) { it.copy(state = DownloadState.DOWNLOADING) }
                var res = downloadTrack(track, activeClient, youtube = fromYouTube)
                if (res.isFailure && res.exceptionOrNull()?.message != "Download already in progress") {
                    // A first failure is usually an expired token or CDN link: renew and try once more.
                    try { activeClient.getAccessToken(forceRefresh = true) } catch (_: Exception) {}
                    res = downloadTrack(track, activeClient, youtube = fromYouTube)
                }
                if (res.isSuccess) {
                    dropJob(track.id)
                    notifier.done(track, redo)
                    _downloadStatusMessage.value = "Downloaded '${track.name}'"
                } else {
                    val err = res.exceptionOrNull()?.message ?: "Unknown error"
                    setJob(track) { it.copy(state = DownloadState.FAILED, error = err) }
                    notifier.failed(track, redo, err)
                    _downloadStatusMessage.value = "Download failed: $err"
                    if (fromYouTube) toast("Unduhan gagal: $err")
                    Log.e(TAG, "Download failed for ${track.name}: $err")
                }
            } finally {
                slots.release()
            }
        }
    }

    fun enqueueAll(tracks: List<SpotifyTrack>) = tracks.forEach { enqueue(it) }

    /** Removes a queued or failed entry from the list. */
    fun dismissJob(trackId: String) {
        if (activeDownloads[trackId] == true) return
        tickets.remove(trackId)
        dropJob(trackId)
        notifier.cancel(trackId)
    }

    private val _downloadStatusMessage = MutableStateFlow<String?>(null)
    val downloadStatusMessage: StateFlow<String?> = _downloadStatusMessage.asStateFlow()

    private val activeDownloads = ConcurrentHashMap<String, Boolean>()

    @Volatile
    var client: SpotifyWebClient? = null

    init {
        notifier.clearStale()
        loadDownloadedTracks()
        managerScope.launch { restoreFromDownloadFolder() }
    }

    /** One version kept downloads in Download/Stopify; move those back into private storage. */
    private fun restoreFromDownloadFolder() {
        val shared = File(
            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Stopify"
        )
        // Only folders named by song id; readable-named copies are duplicates and are left alone.
        shared.listFiles { f ->
            f.isDirectory && runCatching { JSONObject(File(f, "metadata.json").readText()).optString("id") == f.name }.getOrDefault(false)
        }?.forEach { old ->
            try {
                old.copyRecursively(File(downloadsDir, old.name), overwrite = true)
                old.deleteRecursively()
                loadDownloadedTracks()
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore download ${old.name}", e)
            }
        }
        File(shared, ".nomedia").delete()
        shared.delete() // only succeeds once it is empty
    }

    fun toggleDownload(track: SpotifyTrack, clientOverride: SpotifyWebClient? = null) {
        if (isDownloaded(track.id)) {
            deleteDownload(track.id)
            _downloadStatusMessage.value = "Removed download: '${track.name}'"
        } else {
            val existing = _jobs.value.firstOrNull { it.track.id == track.id }
            if (existing != null && existing.state != DownloadState.FAILED) {
                dismissJob(track.id) // tapping a queued item again takes it off the queue
            } else {
                enqueue(track, clientOverride)
            }
        }
    }

    fun isDownloaded(trackId: String): Boolean {
        return _downloadedTrackIds.value.contains(trackId)
    }

    fun isDownloading(trackId: String): Boolean {
        return activeDownloads[trackId] == true
    }

    fun getDownloadedAudioFile(trackId: String): File? {
        val file = File(File(downloadsDir, trackId), "audio.mp4")
        return if (file.exists() && file.length() > 0) file else null
    }

    fun getDownloadedTrack(trackId: String): SpotifyTrack? {
        return _downloadedTracks.value.firstOrNull { it.id == trackId }
    }

    fun loadDownloadedTracks() {
        try {
            val trackDirs = downloadsDir.listFiles { f -> f.isDirectory } ?: emptyArray()
            val list = mutableListOf<SpotifyTrack>()
            val ids = mutableSetOf<String>()

            for (dir in trackDirs) {
                val audioFile = File(dir, "audio.mp4")
                val metaFile = File(dir, "metadata.json")
                if (audioFile.exists() && audioFile.length() > 0 && metaFile.exists()) {
                    try {
                        val json = JSONObject(metaFile.readText())
                        val track = SpotifyTrack(
                            id = json.optString("id", dir.name),
                            uri = json.optString("uri", "spotify:track:${dir.name}"),
                            name = json.optString("name", "Unknown Track"),
                            artist = json.optString("artist", "Unknown Artist"),
                            album = json.optString("album", ""),
                            coverUrl = json.optString("coverUrl").ifEmpty { null },
                            durationMs = json.optLong("durationMs", 0L)
                        )
                        list.add(track)
                        ids.add(track.id)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error parsing metadata for downloaded track ${dir.name}", e)
                    }
                }
            }

            _downloadedTracks.value = list
            _downloadedTrackIds.value = ids
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load downloaded tracks from disk", e)
        }
    }

    suspend fun downloadTrack(
        track: SpotifyTrack,
        client: SpotifyWebClient,
        onProgress: ((Float) -> Unit)? = null,
        youtube: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (activeDownloads[track.id] == true) {
            return@withContext Result.failure(Exception("Download already in progress"))
        }

        activeDownloads[track.id] = true
        updateProgress(track.id, 0.05f)
        onProgress?.invoke(0.05f)

        if (youtube) return@withContext downloadFromYouTube(track, client, onProgress)

        val trackDir = File(downloadsDir, track.id).apply { if (!exists()) mkdirs() }
        val tempAudioFile = File(trackDir, "audio.mp4.tmp")
        val finalAudioFile = File(trackDir, "audio.mp4")
        val metaFile = File(trackDir, "metadata.json")

        try {
            Log.d(TAG, "Starting download for track '${track.name}' (${track.id})")
            val streamRes = client.resolveTrackAudioStream(track.uri)
            if (streamRes.isFailure) {
                val err = streamRes.exceptionOrNull() ?: Exception("Failed to resolve audio stream")
                Log.e(TAG, "Failed stream resolve for ${track.id}", err)
                cleanup(track.id, tempAudioFile)
                return@withContext Result.failure(err)
            }

            val cdnUrl = streamRes.getOrThrow()
            updateProgress(track.id, 0.15f)
            onProgress?.invoke(0.15f)

            val req = Request.Builder()
                .url(cdnUrl)
                .header("User-Agent", SpotifyWebClient.USER_AGENT)
                .header("Origin", "https://open.spotify.com")
                .header("Referer", "https://open.spotify.com/")
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
                .build()

            val response = okHttpClient.newCall(req).execute()
            Log.d(TAG, "CDN HTTP response for '${track.name}': ${response.code}")
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                cleanup(track.id, tempAudioFile)
                Log.e(TAG, "CDN error HTTP $code downloading ${track.name}")
                return@withContext Result.failure(Exception("HTTP $code from Spotify CDN"))
            }

            val body = response.body ?: run {
                cleanup(track.id, tempAudioFile)
                return@withContext Result.failure(Exception("Empty body downloading track"))
            }

            val totalBytes = body.contentLength()
            var downloadedBytes = 0L

            body.byteStream().use { input ->
                FileOutputStream(tempAudioFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0) {
                            val prog = 0.15f + ((downloadedBytes.toFloat() / totalBytes) * 0.80f)
                            updateProgress(track.id, prog)
                            onProgress?.invoke(prog)
                        }
                    }
                    output.flush()
                }
            }

            if (totalBytes > 0 && downloadedBytes != totalBytes) {
                cleanup(track.id, tempAudioFile)
                return@withContext Result.failure(Exception("Connection dropped at ${downloadedBytes * 100 / totalBytes}%"))
            }

            if (tempAudioFile.length() == 0L) {
                cleanup(track.id, tempAudioFile)
                return@withContext Result.failure(Exception("Downloaded file has 0 bytes"))
            }

            if (finalAudioFile.exists()) finalAudioFile.delete()
            if (!tempAudioFile.renameTo(finalAudioFile)) {
                tempAudioFile.copyTo(finalAudioFile, overwrite = true)
                tempAudioFile.delete()
            }

            // Save metadata
            val metaJson = JSONObject().apply {
                put("id", track.id)
                put("uri", track.uri)
                put("name", track.name)
                put("artist", track.artist)
                put("album", track.album)
                put("coverUrl", track.coverUrl ?: "")
                put("durationMs", track.durationMs)
                put("downloadedAt", System.currentTimeMillis())
            }
            metaFile.writeText(metaJson.toString())

            // Optionally cache cover image locally
            if (!track.coverUrl.isNullOrEmpty()) {
                try {
                    val coverReq = Request.Builder().url(track.coverUrl).build()
                    val coverResp = okHttpClient.newCall(coverReq).execute()
                    if (coverResp.isSuccessful) {
                        val coverFile = File(trackDir, "cover.jpg")
                        coverResp.body?.byteStream()?.use { cin ->
                            FileOutputStream(coverFile).use { cout -> cin.copyTo(cout) }
                        }
                    }
                    coverResp.close()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed caching cover image locally", e)
                }
            }

            updateProgress(track.id, 1.0f)
            onProgress?.invoke(1.0f)
            loadDownloadedTracks()
            Log.d(TAG, "Track '${track.name}' downloaded successfully!")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading track ${track.name}", e)
            cleanup(track.id, tempAudioFile)
            Result.failure(e)
        } finally {
            activeDownloads.remove(track.id)
            val currentMap = _downloadProgress.value.toMutableMap()
            currentMap.remove(track.id)
            _downloadProgress.value = currentMap
        }
    }

    /** Audio saja. Diambil per potongan karena YouTube melambatkan unduhan sekali tarik. */
    private suspend fun fetchFromYouTube(track: SpotifyTrack, client: SpotifyWebClient, out: File, onPart: (Float) -> Unit): YtAudio.Found {
        val saved = YtDownload.linkFor(appContext, track)
        val found = saved?.let { YtAudio.find(track, client, it) }
            ?: YtAudio.find(track, client)
            ?: throw Exception("Audio tidak ketemu di YouTube")
        val chunk = 1_000_000L
        var done = 0L
        var total = -1L
        FileOutputStream(out).use { output ->
            while (total < 0 || done < total) {
                val request = Request.Builder().url(found.url)
                    .header("User-Agent", SpotifyWebClient.USER_AGENT)
                    .header("Range", "bytes=$done-${done + chunk - 1}")
                    .build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw Exception("HTTP ${response.code} dari YouTube")
                    val body = response.body ?: throw Exception("Jawaban YouTube kosong")
                    total = if (response.code == 206) {
                        response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                            ?: throw Exception("Ukuran file tidak diketahui")
                    } else body.contentLength() // server mengirim seluruh file sekaligus
                    val got = body.byteStream().copyTo(output)
                    if (got <= 0L) throw Exception("Koneksi putus")
                    done += got
                    if (response.code != 206) total = done
                }
                if (total > 0) onPart((done.toFloat() / total).coerceIn(0f, 1f))
            }
        }
        return found
    }

    private suspend fun downloadFromYouTube(
        track: SpotifyTrack, client: SpotifyWebClient, onProgress: ((Float) -> Unit)?
    ): Result<Unit> {
        val temp = File(appContext.cacheDir, "yt_${track.id}.tmp")
        return try {
            val found = fetchFromYouTube(track, client, temp) { part ->
                updateProgress(track.id, 0.05f + part * 0.9f)
                onProgress?.invoke(0.05f + part * 0.9f)
            }
            if (found.suffix == "m4a" && !Mp4Tags.write(temp, track.name, track.artist, track.album, coverBytes(track.coverUrl))) {
                Log.w(TAG, "Tag tidak bisa ditulis untuk ${track.name}")
            }
            val old = YtFiles.uriFor(appContext, track.id)
            YtFiles.publish(appContext, track, temp, found.suffix, found.mime)
            // Download ulang: file lama baru dibuang setelah yang baru tersimpan.
            if (old != null && old != YtFiles.uriFor(appContext, track.id)) YtFiles.delete(appContext, old)
            if (isDownloaded(track.id)) deleteDownload(track.id) // salinan lama di dalam aplikasi
            updateProgress(track.id, 1.0f)
            Result.success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading ${track.name} from YouTube", e)
            Result.failure(e)
        } finally {
            temp.delete()
            activeDownloads.remove(track.id)
            _downloadProgress.value = _downloadProgress.value - track.id
        }
    }


    private fun coverBytes(url: String?): ByteArray? = if (url.isNullOrEmpty()) null else runCatching {
        okHttpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body?.bytes() else null
        }
    }.getOrNull()

    private fun toast(text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(appContext, text, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateProgress(trackId: String, progress: Float) {
        _jobs.value.firstOrNull { it.track.id == trackId }?.let { notifier.progress(it.track, it.again, progress) }
        val currentMap = _downloadProgress.value.toMutableMap()
        currentMap[trackId] = progress.coerceIn(0f, 1f)
        _downloadProgress.value = currentMap
        synchronized(_jobs) {
            _jobs.value = _jobs.value.map { if (it.track.id == trackId) it.copy(progress = progress.coerceIn(0f, 1f), state = DownloadState.DOWNLOADING) else it }
        }
    }

    private fun cleanup(trackId: String, tempFile: File) {
        if (tempFile.exists()) tempFile.delete()
        activeDownloads.remove(trackId)
        val currentMap = _downloadProgress.value.toMutableMap()
        currentMap.remove(trackId)
        _downloadProgress.value = currentMap
    }

    fun deleteDownload(trackId: String): Boolean {
        try {
            val trackDir = File(downloadsDir, trackId)
            if (trackDir.exists()) {
                trackDir.deleteRecursively()
            }
            loadDownloadedTracks()
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting downloaded track $trackId", e)
            return false
        }
    }
}
