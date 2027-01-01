package com.shashwat.stopify.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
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

    private const val EXCLUDED = "excluded_folders"

    /** Semua folder berisi musik (termasuk yang dikecualikan) beserta jumlah lagunya. */
    var allFolders: Map<String, Int> = emptyMap()
        private set

    /** Naik tiap daftar pengecualian berubah, supaya layar yang terbuka memuat ulang. */
    var revision by mutableIntStateOf(0)
        private set

    fun excluded(context: Context): Set<String> =
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)
            .getStringSet(EXCLUDED, emptySet())?.toSet() ?: emptySet()

    fun setExcluded(context: Context, folder: String, hide: Boolean) {
        val next = if (hide) excluded(context) + folder else excluded(context) - folder
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)
            .edit().putStringSet(EXCLUDED, next).apply()
        cached = cached.filter { folders[it.uri] !in next }
        revision++
    }

    private val MUSIC_FILES = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "webm")

    /** Folder hasil rekaman: perekam suara, rekaman panggilan/layar, dan pesan suara. */
    private val RECORDING_FOLDER = Regex(
        "^record$|recording|recorder|phone_?record|call_?rec|rekaman|perekam|voice[ _]?(notes?|memos?)",
        RegexOption.IGNORE_CASE
    )

    /** Hanya file berformat musik yang bukan rekaman. Nama folder yang diperiksa, bukan judul lagunya. */
    fun isMusicFile(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in MUSIC_FILES &&
            path.split('/').dropLast(1).none { RECORDING_FOLDER.containsMatchIn(it) }

    private const val MIN_SECONDS = "local_min_seconds"

    /** File audio yang durasinya tidak lebih dari ini dilewati saat scan. 0 = semua masuk. */
    fun minSeconds(context: Context): Int =
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE).getInt(MIN_SECONDS, 120)

    fun setMinSeconds(context: Context, seconds: Int) {
        context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)
            .edit().putInt(MIN_SECONDS, seconds).apply()
        cachedRevision = -1
        revision++
    }

    /** Semua uri hasil scan terakhir, termasuk yang terlalu pendek, supaya tidak discan berulang. */
    private var scanned: Set<String> = emptySet()

    fun isLocal(uri: String) = uri.startsWith("content://")

    /** Dipasang MainActivity: membersihkan antrean dan pemutar setelah file dihapus. */
    var onDeleted: ((String) -> Unit)? = null

    fun forget(uri: String) {
        cached = cached.filter { it.uri != uri }
        revision++
        onDeleted?.invoke(uri)
    }

    /** Versi database saat daftar di [cached] disusun. */
    private var cachedRevision = -1

    /** Daftar tersimpan; dipindai ulang hanya kalau database berubah atau ada lagu di [need] yang belum ada. */
    suspend fun recent(context: Context, need: Collection<String>): List<SpotifyTrack> {
        val list = cached
        if (list.isNotEmpty() && cachedRevision == SongDb.revision &&
            scanned.containsAll(need)
        ) return list
        return load(context)
    }

    suspend fun load(context: Context): List<SpotifyTrack> = withContext(Dispatchers.IO) {
        val scanRevision = SongDb.revision
        val found = mutableListOf<SpotifyTrack>()
        val places = mutableMapOf<String, String>()
        val rejected = mutableSetOf<String>()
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
                media, columns, null, null, // semua jenis audio, bukan hanya yang ditandai "musik"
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
                    c.getString(6)?.let { path ->
                        places[found.last().uri] = path.substringBeforeLast('/')
                        if (!isMusicFile(path)) rejected += found.last().uri
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("LocalMusic", "Could not read local music", e)
        }
        scanned = found.mapTo(HashSet()) { it.uri }
        found.removeAll { it.uri in rejected }
        val shortest = minSeconds(context) * 1000L
        if (shortest > 0) found.removeAll { it.durationMs <= shortest }
        folders = places
        allFolders = found.mapNotNull { places[it.uri] }.groupingBy { it }.eachCount()
        val hidden = excluded(context)
        // Judul, artis, dan cover diambil dari database bila lagunya sudah tercatat.
        cached = found.filter { places[it.uri] !in hidden }.map { SongDb.dress(context, it) }
            .sortedBy { it.name.lowercase() }
        cachedRevision = scanRevision
        cached
    }
}
