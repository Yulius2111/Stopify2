package com.shashwat.stopify.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** File musik yang dibuka dari aplikasi lain lewat "Buka dengan". */
object ExternalOpen {
    class Opened(val track: SpotifyTrack, val inLibrary: Boolean)

    /** Alamat yang menunggu diputar oleh layar utama. */
    var pending by mutableStateOf<Uri?>(null)

    fun capture(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "content") pending = uri
    }

    suspend fun resolve(context: Context, uri: Uri): Opened = withContext(Dispatchers.IO) {
        var file = ""
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    file = it.getString(0).orEmpty()
                    if (!it.isNull(1)) size = it.getLong(1)
                }
            }
        }
        // Kalau file ini sudah ada di pustaka, pakai itu (lengkap dengan cover, dan alamatnya tetap berlaku).
        libraryCopy(context, file, size)?.let { return@withContext Opened(it, true) }

        val tags = MediaMetadataRetriever()
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var duration = 0L
        try {
            tags.setDataSource(context, uri)
            title = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            artist = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            album = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            duration = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            android.util.Log.w("ExternalOpen", "Tag tidak terbaca", e)
        } finally {
            runCatching { tags.release() }
        }
        // Tanpa tag: nama file unduhan berbentuk "Artis - Judul".
        val plain = file.substringBeforeLast('.')
        val split = plain.indexOf(" - ")
        Opened(
            SpotifyTrack(
                id = "local_open_" + uri.toString().hashCode(),
                uri = uri.toString(),
                name = title?.takeIf { it.isNotBlank() }
                    ?: (if (split > 0) plain.substring(split + 3) else plain).ifBlank { "Lagu" },
                artist = artist?.takeIf { it.isNotBlank() }
                    ?: if (split > 0) plain.substring(0, split) else "Artis tidak dikenal",
                album = album.orEmpty(),
                coverUrl = null,
                durationMs = duration
            ),
            false
        )
    }

    /** Lagu di pustaka dengan nama file dan ukuran yang sama persis. */
    private suspend fun libraryCopy(context: Context, file: String, size: Long): SpotifyTrack? {
        if (file.isEmpty() || size <= 0) return null
        return runCatching {
            val media = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val id = context.contentResolver.query(
                media, arrayOf(android.provider.MediaStore.Audio.Media._ID),
                "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${android.provider.MediaStore.Audio.Media.SIZE} = ?",
                arrayOf(file, size.toString()), null
            )?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return@runCatching null
            val wanted = android.content.ContentUris.withAppendedId(media, id).toString()
            LocalMusic.recent(context, listOf(wanted)).firstOrNull { it.uri == wanted }
        }.getOrNull()
    }
}
