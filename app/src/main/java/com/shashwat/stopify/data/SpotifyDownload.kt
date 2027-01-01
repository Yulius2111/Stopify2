package com.shashwat.stopify.data

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** "Download Spotify": audio dari Spotify ke folder Download Spotify. Tidak ada hubungannya dengan Download YT. */
object SpotifyDownload {
    private val scope = MainScope()

    fun start(context: Context, track: SpotifyTrack) {
        val app = context.applicationContext
        fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        scope.launch {
            val manager = StopifyDownloadManager.getInstance(app)
            // Lagu dari YouTube atau dari HP: cari dulu lagu yang sama di Spotify.
            val target = if (track.uri.startsWith("spotify:")) track else {
                toast("Mencari di Spotify: ${track.name}")
                try {
                    find(app, manager.client, track)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            if (target == null) {
                toast("Tidak ketemu di Spotify: ${track.name}")
                return@launch
            }
            val job = manager.jobs.value.firstOrNull { it.track.id == target.id && it.state != DownloadState.FAILED }
            when {
                manager.isDownloaded(target.id) -> toast("Sudah ada di Download Spotify")
                job?.youtube == true -> toast("Lagu ini sedang diunduh dari YouTube, tunggu selesai dulu")
                job != null -> toast("Sedang diunduh")
                manager.client == null -> toast("Spotify belum siap, coba lagi")
                else -> {
                    // Sisa unduhan gagal (mungkin dari YT) dibuang, supaya sumbernya tidak terbawa.
                    manager.dismissJob(target.id)
                    toast("Mengunduh dari Spotify: ${target.name}")
                    manager.enqueue(target)
                    val end = manager.jobs.first { list ->
                        list.none { it.track.id == target.id && it.state != DownloadState.FAILED }
                    }
                    val failed = end.firstOrNull { it.track.id == target.id }
                    if (failed != null) toast("Download Spotify gagal: ${failed.error}")
                    else if (manager.isDownloaded(target.id)) toast("Tersimpan di Download Spotify: ${target.name}")
                }
            }
        }
    }

    private suspend fun find(context: Context, client: SpotifyWebClient?, track: SpotifyTrack): SpotifyTrack? {
        if (client == null) return null
        val wanted = SongKey.tidy(SongDb.dress(context, track))
        fun keyOf(t: SpotifyTrack) = SongKey.tidy(t).let { ListenBrainz.key(it.name, it.artist) }
        return withTimeoutOrNull(10_000L) {
            client.searchTracks("${wanted.name} ${wanted.artist}").getOrNull()?.firstOrNull {
                it.uri.startsWith("spotify:") && keyOf(it) == keyOf(wanted) &&
                    (wanted.durationMs <= 0 || abs(it.durationMs - wanted.durationMs) <= 7_000)
            }
        }
    }
}
