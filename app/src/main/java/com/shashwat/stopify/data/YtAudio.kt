package com.shashwat.stopify.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

/** Cadangan saat loading kelamaan: ambil stream AUDIO SAJA dari YouTube (video tidak pernah diunduh). */
object YtAudio {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val init by lazy {
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response {
                val builder = okhttp3.Request.Builder()
                    .url(request.url())
                    .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
                request.headers().forEach { (name, values) ->
                    builder.removeHeader(name)
                    values.forEach { builder.addHeader(name, it) }
                }
                http.newCall(builder.build()).execute().use { r ->
                    if (r.code == 429) throw ReCaptchaException("YouTube meminta captcha", request.url())
                    return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
                }
            }
        })
    }

    /** Dipakai juga oleh RandomMix untuk membaca playlist. */
    fun ready() { init }

    data class Found(val url: String, val video: YtDefault.Saved, val suffix: String, val mime: String)

    /**
     * Alamat audio untuk lagu ini, atau null kalau tidak ketemu / YouTube menolak.
     * [only] diisi kalau video tertentu yang diminta; kalau kosong, dicari sendiri.
     */
    suspend fun find(track: SpotifyTrack, client: SpotifyWebClient?, only: String? = null, blood: Boolean = true): Found? {
        val ids = if (only != null) listOf(only) else buildList {
            runCatching { YtDownload.findId(track, client) }.getOrNull()?.let { add(it) }
            addAll(YtDownload.videoIds(track))
        }.distinct().take(3)
        for (id in ids) {
            // Blood dulu; NewPipe hanya kalau Blood gagal.
            if (blood) YtBlood.find(id)?.let {
                return Found(
                    it.url, YtDefault.Saved(id, track.name, track.artist),
                    if (it.mime == "audio/mp4") "m4a" else "webm", it.mime
                )
            }
            try {
                val found = runInterruptible(Dispatchers.IO) {
                    init
                    val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$id")
                    info.audioStreams
                        .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                        // m4a didahulukan karena paling aman di semua HP, lalu bitrate tertinggi
                        .maxByOrNull { (if (it.format?.suffix == "m4a") 1_000_000 else 0) + it.averageBitrate }
                        ?.let { stream ->
                            Found(
                                stream.content, YtDefault.Saved(id, info.name.orEmpty(), info.uploaderName.orEmpty()),
                                stream.format?.suffix ?: "m4a", stream.format?.mimeType ?: "audio/mp4"
                            )
                        }
                }
                if (found != null) return found
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("YtAudio", "Audio $id gagal", e)
            }
        }
        return null
    }
}
