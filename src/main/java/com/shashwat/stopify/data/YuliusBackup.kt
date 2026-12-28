package com.shashwat.stopify.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup semua data aplikasi ke satu file .yulius (isinya zip).
 *
 * Peta data:
 *  - prefs "stopify_prefs": pengaturan, tema, playlist lokal, favorit, riwayat, folder dikecualikan, sesi login
 *  - prefs "lyrics_offset": geseran waktu lirik (sync manual)
 *  - prefs "video_pick" & "video_sync": pilihan video dan setelan sinkronnya
 *  - files/: database lagu (peta_db.json), covers/, lyrics/, manual_tracks.json, downloads/
 */
object YuliusBackup {
    private val PREFS = listOf("stopify_prefs", "lyrics_offset", "video_pick", "video_sync")

    /** songs.json: id MediaStore -> "nama file|ukuran", untuk mencocokkan lagu di HP lain. */
    private const val SONGS = "songs.json"

    fun fileName(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) + ".stopitfy.yulius"

    private fun songs(context: Context): Map<String, String> = runCatching {
        val out = mutableMapOf<String, String>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.SIZE),
            null, null, null
        )?.use { c -> while (c.moveToNext()) out[c.getString(0)] = "${c.getString(1)}|${c.getLong(2)}" }
        out
    }.getOrDefault(emptyMap<String, String>())

    fun backup(context: Context, target: Uri) {
        val output = context.contentResolver.openOutputStream(target, "wt") ?: error("File tidak bisa ditulis")
        ZipOutputStream(output.buffered()).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put(SONGS, JSONObject(songs(context)).toString())
            PREFS.forEach { name ->
                val json = JSONObject()
                context.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (key, value) ->
                    val type = when (value) {
                        is Boolean -> "b"
                        is Int -> "i"
                        is Long -> "l"
                        is Float -> "f"
                        is Set<*> -> "set"
                        else -> "s"
                    }
                    val stored: Any? = if (value is Set<*>) JSONArray(value.toList()) else value
                    json.put(key, JSONObject().put("t", type).put("v", stored))
                }
                put("prefs/$name.json", json.toString())
            }
            val root = context.filesDir
            root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { file ->
                zip.putNextEntry(ZipEntry("files/" + file.relativeTo(root).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Dibongkar dulu ke folder sementara; data lama baru ditimpa kalau file backup-nya utuh. */
    fun restore(context: Context, source: Uri) {
        val temp = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(source) ?: error("File tidak bisa dibaca")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val out = File(temp, entry.name)
                    require(out.canonicalPath.startsWith(temp.canonicalPath + File.separator)) { "File backup rusak" }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
            require(File(temp, SONGS).exists()) { "Ini bukan file backup Stopitfy" }
            apply(context, temp)
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun apply(context: Context, temp: File) {
        // id lagu lokal bisa berubah (pasang ulang / ganti HP): cocokkan lewat nama file dan ukuran
        val old = JSONObject(File(temp, SONGS).readText())
        val now = songs(context).entries.associate { it.value to it.key }
        val ids = old.keys().asSequence().mapNotNull { id -> now[old.getString(id)]?.let { id to it } }.toMap()
        // JSON bisa menulis "/" sebagai "\/"
        val pattern = Regex("""(local_|audio\\?/media\\?/)(\d+)""")
        fun remap(text: String) = pattern.replace(text) { it.groupValues[1] + (ids[it.groupValues[2]] ?: it.groupValues[2]) }

        val files = File(temp, "files")
        files.walkTopDown().filter { it.isFile }.forEach { file ->
            val target = File(context.filesDir, remap(file.relativeTo(files).invariantSeparatorsPath))
            target.parentFile?.mkdirs()
            if (file.extension == "json") target.writeText(remap(file.readText()))
            else file.copyTo(target, overwrite = true)
        }

        PREFS.forEach { name ->
            val saved = File(temp, "prefs/$name.json")
            if (!saved.exists()) return@forEach
            val json = JSONObject(saved.readText())
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            json.keys().forEach { oldKey ->
                val item = json.getJSONObject(oldKey)
                val key = remap(oldKey)
                when (item.getString("t")) {
                    "b" -> editor.putBoolean(key, item.getBoolean("v"))
                    "i" -> editor.putInt(key, item.getInt("v"))
                    "l" -> editor.putLong(key, item.getLong("v"))
                    "f" -> editor.putFloat(key, item.getDouble("v").toFloat())
                    "set" -> item.getJSONArray("v").let { a ->
                        editor.putStringSet(key, (0 until a.length()).map { remap(a.getString(it)) }.toSet())
                    }
                    else -> editor.putString(key, remap(item.getString("v")))
                }
            }
            editor.commit()
        }
    }
}
