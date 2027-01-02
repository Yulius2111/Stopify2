package com.shashwat.stopify.data

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import app.bloodytube.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Alamat audio dari mesin Blood. Gagal = null tanpa pesan apa pun, pemanggil lanjut ke NewPipe. */
object YtBlood {
    class Sound(val url: String, val mime: String)
    private class Held(val videoId: String, val agent: String)

    private val held = ConcurrentHashMap<String, Held>()
    private val refused: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build()
    @Volatile private var guest = ""

    fun agent(url: String): String? = held[url]?.agent

    /** Alamat ditolak saat diputar: permintaan berikutnya untuk video ini memakai NewPipe. */
    fun refuse(url: String) { held[url]?.let { refused.add(it.videoId) } }

    // Mesin native tidak bisa dibatalkan, jadi dijalankan terpisah dan hanya ditunggu 6 detik.
    suspend fun find(videoId: String): Sound? {
        if (videoId in refused) return null
        val job = scope.async {
            try {
                val got = Engine.askNow("sound", mapOf("id" to videoId, "guest" to guest, "params" to "")) as JSONObject
                guest = got.optString("guest")
                val stream = got.getJSONObject("stream")
                val url = stream.optString("url")
                val agent = stream.optString("user_agent")
                if (!url.startsWith("https://") || !serves(url, agent)) null
                else {
                    held[url] = Held(videoId, agent)
                    Sound(url, stream.optString("mime").substringBefore(';'))
                }
            } catch (e: Throwable) {
                Log.w("YtBlood", "Blood gagal untuk $videoId", e)
                null
            }
        }
        return withTimeoutOrNull(6_000L) { job.await() }
    }

    private fun serves(url: String, agent: String): Boolean = http.newCall(
        okhttp3.Request.Builder().url(url).header("User-Agent", agent).header("Range", "bytes=0-1").build()
    ).execute().use { it.isSuccessful }

    /** Audio dari Blood dibaca per potongan 1 MB supaya tidak diperlambat YouTube. Alamat lain lewat apa adanya. */
    class Pipe(private val up: DataSource) : DataSource {
        private var spec: DataSpec? = null
        private var at = 0L
        private var end = 0L
        private var open = false

        override fun addTransferListener(listener: TransferListener) = up.addTransferListener(listener)
        override fun getUri(): Uri? = spec?.uri ?: up.uri
        override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders

        override fun open(dataSpec: DataSpec): Long {
            val whole = if (agent(dataSpec.uri.toString()) == null) null
            else dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
            if (whole == null) {
                spec = null
                return up.open(dataSpec)
            }
            spec = dataSpec
            at = dataSpec.position
            end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) at + dataSpec.length else whole
            if (at < end) piece()
            return end - at
        }

        private fun piece() {
            val s = spec ?: return
            try {
                up.open(s.buildUpon().setPosition(at).setLength(minOf(1L shl 20, end - at)).build())
                open = true
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                refuse(s.uri.toString())
                throw e
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (spec == null) return up.read(buffer, offset, length)
            if (length == 0) return 0
            var empty = 0
            while (at < end) {
                if (!open) piece()
                val n = up.read(buffer, offset, length)
                if (n > 0) { at += n; return n }
                up.close()
                open = false
                if (++empty > 1) throw IOException("Audio terputus")
            }
            return C.RESULT_END_OF_INPUT
        }

        override fun close() {
            open = false
            spec = null
            up.close()
        }
    }
}
