package com.shashwat.stopify.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Songs stored on the phone, shaped like any other track so the player can handle them. */
object LocalMusic {
    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    /** Last scan, so switching tabs does not blank the list. */
    var cached: List<SpotifyTrack> = emptyList()
        private set

    /** Folder (path lengkap) tiap lagu, diisi saat scan. Kuncinya uri lagu. */
    var folders: Map<String, String> = emptyMap()
        private set

    fun isLocal(uri: String) = uri.startsWith("content://")

    suspend fun load(context: Context): List<SpotifyTrack> = withContext(Dispatchers.IO) {
        val found = mutableListOf<SpotifyTrack>()
        val places = mutableMapOf<String, String>()
        try {
            val media = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val columns = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA
            )
            context.contentResolver.query(
                media, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), c.getLong(4))
                    found += SpotifyTrack(
                        id = "local_$id",
                        uri = ContentUris.withAppendedId(media, id).toString(),
                        name = c.getString(1).orEmpty(),
                        artist = c.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING } ?: "Artis tidak dikenal",
                        album = c.getString(3).orEmpty(),
                        coverUrl = art.toString(),
                        durationMs = c.getLong(5)
                    )
                    c.getString(6)?.let { path -> places[found.last().uri] = path.substringBeforeLast('/') }
                }
            }
        } catch (e: Exception) {
            Log.w("LocalMusic", "Could not read local music", e)
        }
        folders = places
        cached = found
        found
    }
}
