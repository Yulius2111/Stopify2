package com.shashwat.stopify.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Database pusat peta artis: kunci SHA-256 isi file; berisi artis, judul, dan nama asli. */
object SongDb {
    const val LIMIT = 30
    private class Found(val uri: Uri, val name: String, val size: Long, val modified: Long)

    private fun file(context: Context) = File(context.filesDir, "peta_db.json")

    fun read(context: Context): JSONObject =
        runCatching { JSONObject(file(context).readText()) }.getOrElse { JSONObject() }

    private fun write(context: Context, db: JSONObject) = file(context).writeText(db.toString(2))

    fun songs(context: Context): List<Pair<String, JSONObject>> {
        val db = read(context)
        return db.keys().asSequence().map { it to db.getJSONObject(it) }.filter { it.second.optBoolean("here") }.toList()
    }

    fun pending(context: Context) = songs(context).filter { !it.second.optBoolean("parsed") }

    private fun norm(text: String) = text.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun list(context: Context, tree: Uri): List<Found> {
        val out = mutableListOf<Found>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val audio = Regex(".*\\.(mp3|m4a|aac|ogg|opus|flac|wav)", RegexOption.IGNORE_CASE)
        while (folders.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst())
            context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) folders.add(c.getString(0))
                    else if (audio.matches(name)) out.add(
                        Found(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), name, c.getLong(3), c.getLong(4))
                    )
                }
            }
        }
        return out.sortedByDescending { it.modified }.take(LIMIT)
    }

    private fun sha(context: Context, uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)!!.use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** File yang sudah ada di database dilewati. Mengembalikan jumlah lagu baru. */
    fun scan(context: Context, tree: Uri): Int {
        val db = read(context)
        val known = db.keys().asSequence().associateBy { db.getJSONObject(it).let { e -> "${e.optString("uri")}|${e.optLong("size")}|${e.optLong("modified")}" } }
        val seed = context.assets.open("peta-seed.txt").bufferedReader().readLines()
            .map { it.split("|") }.filter { it.size == 3 }.associateBy { norm(it[2]) }
        val found = list(context, tree)
        db.keys().forEach { db.getJSONObject(it).put("here", false) }
        var added = 0
        for (f in found) {
            var key = known["${f.uri}|${f.size}|${f.modified}"]
            if (key == null) key = runCatching { sha(context, f.uri) }.getOrNull() ?: continue
            val old = db.optJSONObject(key)
            val entry = old ?: JSONObject().also { e ->
                added++
                val base = f.name.substringBeforeLast('.')
                val tags = MediaMetadataRetriever()
                var artist: String? = null
                var title: String? = null
                var art = false
                try {
                    tags.setDataSource(context, f.uri)
                    artist = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    title = tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    art = tags.embeddedPicture != null
                } catch (_: Exception) {
                } finally {
                    tags.release()
                }
                val hit = seed[norm(base)]
                e.put("artist", hit?.get(0) ?: artist?.takeIf { it.isNotBlank() } ?: "Tanpa artis")
                e.put("title", hit?.get(1) ?: title?.takeIf { it.isNotBlank() } ?: base)
                e.put("file", f.name).put("art", art).put("parsed", hit != null)
            }
            entry.put("uri", f.uri.toString()).put("size", f.size).put("modified", f.modified).put("here", true)
            db.put(key, entry)
        }
        write(context, db)
        return added
    }

    fun prompt(context: Context): String =
        "Rapikan nama file lagu berikut menjadi nama artis dan judul asli. Balas HANYA di dalam satu blok kode, " +
            "satu lagu per baris, format KODE|Artis|Judul. Kode jangan diubah.\n" +
            pending(context).joinToString("\n") { (sha, e) -> "${sha.take(10)} = ${e.optString("file").replace('|', ' ')}" }

    /** Membaca baris KODE|Artis|Judul dari teks apa pun. Mengembalikan jumlah lagu yang masuk. */
    fun apply(context: Context, text: String): Int {
        val db = read(context)
        val waiting = pending(context).associate { it.first.take(10) to it.first }
        val line = Regex("""([0-9a-f]{10})\s*[|\t]\s*([^|\t\n]+?)\s*[|\t]\s*([^|\t\n]+)""")
        var count = 0
        for (match in line.findAll(text)) {
            val (code, artist, title) = match.destructured
            val key = waiting[code] ?: continue
            db.getJSONObject(key).put("artist", artist.trim()).put("title", title.trim()).put("parsed", true)
            count++
        }
        if (count > 0) write(context, db)
        return count
    }
}
