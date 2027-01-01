package com.shashwat.stopify.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Audio hasil "Download YT": file biasa, semuanya dalam satu folder (bawaan Download/Stopify). */
object YtFiles {
    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)

    private const val FOLDER_KEY = "pref_dl_folder"

    /** Nama folder tujuan untuk ditampilkan di Pengaturan. */
    fun folderName(context: Context): String {
        val tree = prefs(context).getString(FOLDER_KEY, null) ?: return "Download/Stopify"
        val id = android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(tree))
        return id.replace("primary:", "").ifEmpty { "Penyimpanan internal" }
    }

    /** Folder pilihan dari pemilih folder Android; null = kembali ke Download/Stopify. */
    fun setFolder(context: Context, tree: Uri?) {
        if (tree == null) prefs(context).edit().remove(FOLDER_KEY).apply()
        else {
            // Izinnya disimpan supaya tetap berlaku setelah aplikasi ditutup.
            context.contentResolver.takePersistableUriPermission(
                tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs(context).edit().putString(FOLDER_KEY, tree.toString()).apply()
        }
    }

    private fun writeToTree(context: Context, tree: Uri, name: String, mime: String, temp: File): Pair<Uri, String> {
        val resolver = context.contentResolver
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            tree, android.provider.DocumentsContract.getTreeDocumentId(tree)
        )
        val uri = runCatching { android.provider.DocumentsContract.createDocument(resolver, parent, mime, name) }.getOrNull()
            ?: throw Exception("Folder unduhan tidak bisa ditulisi, pilih ulang di Pengaturan")
        try {
            resolver.openOutputStream(uri)!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
        var real = name
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) real = it.getString(0) ?: name
        }
        return uri to real
    }

    /** Alamat file untuk lagu ini, atau null kalau belum diunduh atau filenya sudah dihapus. */
    fun uriFor(context: Context, trackId: String): Uri? {
        val uri = Uri.parse(prefs(context).getString("yt_file_$trackId", null) ?: return null)
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")!!.close()
            uri
        }.getOrNull()
    }

    /** Nama file unduhan lagu ini, tanpa akhiran. */
    private fun baseName(track: SpotifyTrack) = "${track.artist} - ${track.name}"
        .replace(Regex("""[\\/:*?"<>|\r\n\t]"""), " ").replace(Regex("\\s+"), " ").trim().take(120)

    /** Sudah ada file unduhannya, atau file dengan nama yang sama persis di folder unduhan. */
    fun exists(context: Context, track: SpotifyTrack): Boolean {
        if (uriFor(context, track.id) != null) return true
        val prefix = baseName(track) + "."
        fun same(name: String?) = name != null && name.startsWith(prefix, ignoreCase = true) &&
            name.substring(prefix.length).lowercase() in setOf("m4a", "mp4", "mp3", "webm", "opus", "ogg")
        return runCatching {
            val tree = prefs(context).getString(FOLDER_KEY, null)
            val column = MediaStore.MediaColumns.DISPLAY_NAME
            if (tree != null) {
                val uri = Uri.parse(tree)
                val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                    uri, android.provider.DocumentsContract.getTreeDocumentId(uri))
                context.contentResolver.query(children, arrayOf(column.let {
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME }), null, null, null)?.use {
                    var found = false
                    while (!found && it.moveToNext()) found = same(it.getString(0))
                    found
                } == true
            } else if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(column),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("${Environment.DIRECTORY_DOWNLOADS}/Stopify%"), null)?.use {
                    var found = false
                    while (!found && it.moveToNext()) found = same(it.getString(0))
                    found
                } == true
            } else {
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Stopify")
                    .list().orEmpty().any { same(it) }
            }
        }.getOrDefault(false)
    }

    fun wasSaved(context: Context, trackId: String): Boolean = prefs(context).contains("yt_file_$trackId")

    /** Membuang file unduhan lama. Gagal (mis. bukan milik aplikasi lagi) = dibiarkan. */
    fun delete(context: Context, uri: Uri) {
        runCatching {
            when {
                uri.scheme == "file" -> File(uri.path!!).delete()
                android.provider.DocumentsContract.isDocumentUri(context, uri) && uri.authority != MediaStore.AUTHORITY ->
                    android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)
                else -> context.contentResolver.delete(uri, null, null) > 0
            }
        }
    }

    /** (artis, judul) dari nama file unduhan, supaya peta artis tidak perlu menamainya lagi. */
    fun namesFor(context: Context, fileName: String): List<String>? =
        prefs(context).getString("yt_name_$fileName", null)?.split("\n")?.takeIf { it.size == 2 }

    /** Memindahkan [temp] ke folder unduhan. Mengembalikan nama filenya. */
    fun publish(context: Context, track: SpotifyTrack, temp: File, suffix: String, mime: String): String {
        val wanted = baseName(track) + "." + suffix
        var name = wanted
        val uri: Uri
        val tree = prefs(context).getString(FOLDER_KEY, null)
        if (tree != null) {
            val made = writeToTree(context, Uri.parse(tree), wanted, mime, temp)
            uri = made.first
            name = made.second
        } else if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, wanted)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Stopify")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Tidak bisa membuat file di Download")
            try {
                resolver.openOutputStream(uri)!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            // Nama bisa diubah sistem kalau sudah ada file yang sama.
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: wanted
            }
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Stopify")
            folder.mkdirs()
            val target = File(folder, wanted)
            temp.copyTo(target, overwrite = true) // gagal di sini = izin penyimpanan belum diberikan
            android.media.MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
            uri = Uri.fromFile(target)
        }
        prefs(context).edit()
            .putString("yt_file_${track.id}", uri.toString())
            .putString("yt_name_$name", track.artist.replace('\n', ' ') + "\n" + track.name.replace('\n', ' '))
            .apply()
        return name
    }
}
