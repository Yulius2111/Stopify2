package com.shashwat.stopify.data

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Migrasi sekali jalan: judul-judul ini dicari di lagu HP lalu dimasukkan ke Liked Songs. */
object LoveMigration {
    private const val DONE = "migrasi_love_v2"

    // Judul yang berakhir "..." memang terpotong, jadi dicocokkan dari awalnya.
    private val wanted = listOf(
        "YTDown_YouTube_Somewhere-Only-...",
        "YTDown.com_YouTube_Backstreet-B...",
        "Khalid - Young Dumb & Broke (Lyrics)...",
        "Lady Gaga - Always Remember Us Thi...",
        "NothingsGonnaChangeMyLoveForYo...",
        "YTDown.com_YouTube_LUNGITING-A...",
        "LEONA ZHEN - DALAN GRONJAL | Fe...",
        "Aku Ikhlas",
        "Kau Segalanya Bagiku",
        "Northsle feat. Agiff - Tresno Liyane",
        "YTDown_YouTube_Jalaraning-Tresna...",
        "꽃",
        "YTDown_YouTube_Rebellion-Rose-Ak...",
        "Tresno liyane",
        "Angin Dalu",
        "YTDown.com_YouTube_Take-Me-Ho...",
        "Bukan Aku Tak Cinta",
        "Yowes Modaro",
        "Saktenane",
        "Eminem - Love The Way You Lie ft. Ri...",
        "twenty one pilots_ Heathens (from Su...",
        "CINTA – VINA PANDUWINATA",
        "Sheila Majid - Sinaran",
        "TOMBO KANGEN - Sepi Rasane Wekt...",
        "Calvin Harris, Rihanna - This Is What...",
        "Shawn Mendes - Treat You Better",
        "Ed Sheeran - Perfect (Official Music V...",
        "calm down with",
        "Ed Sheeran - Photograph",
        "Can't Help Falling in Love",
        "Imagine Dragons - Thu..."
    )

    /** Huruf dan angka saja. Awalan YTDown diabaikan di kedua sisi, jadi file asli maupun yang sudah dirapikan cocok. */
    private fun plain(text: String) = text.lowercase()
        .replace(Regex("^ytdown(\\.com)?[_ -]+youtube[_ -]+"), "")
        .filter { it.isLetterOrDigit() }

    /** Nama apa adanya, dan tanpa tambahan "(...)", "[...]", atau "| ...". */
    private fun forms(text: String) =
        listOf(text, text.replace(Regex("\\([^)]*\\)|\\[[^]]*]|\\|.*"), "")).map(::plain).filter { it.isNotEmpty() }

    /** Mengembalikan jumlah yang ketemu, atau null kalau tidak dijalankan. */
    suspend fun run(context: Context, prefs: SharedPreferences): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        if (prefs.getBoolean(DONE, false) ||
            context.checkSelfPermission(LocalMusic.permission) != PackageManager.PERMISSION_GRANTED
        ) return@withContext null
        val songs = LocalMusic.load(context)
        if (songs.isEmpty()) return@withContext null

        // Nama file asli ikut dicocokkan, karena judul di daftar berasal dari nama file.
        val files = mutableMapOf<String, String>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) files["local_${c.getLong(0)}"] = c.getString(1).orEmpty().substringBeforeLast('.')
            }
        }
        val names = songs.associateWith { s ->
            listOfNotNull(files[s.id], s.name, "${s.artist} ${s.name}").flatMap(::forms).distinct()
        }

        val found = mutableListOf<SpotifyTrack>()
        for (title in wanted) {
            val key = plain(title)
            val prefix = title.endsWith("...") || key.length >= 10
            val free = songs.filter { it !in found }
            val match = free.firstOrNull { key in names.getValue(it) }
                ?: free.firstOrNull { song -> prefix && names.getValue(song).any { it.startsWith(key) } }
            if (match != null) found += match
        }

        val ids = prefs.getStringSet("favorite_tracks_set", emptySet()).orEmpty().toMutableSet()
        val meta = runCatching { JSONObject(prefs.getString("favorite_tracks_meta", "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        found.forEach { t ->
            ids.add(t.id)
            meta.put(
                t.id, JSONObject().put("id", t.id).put("uri", t.uri).put("name", t.name)
                    .put("artist", t.artist).put("album", t.album).put("coverUrl", t.coverUrl ?: "")
                    .put("durationMs", t.durationMs).put("albumUri", "").put("artistUri", "")
            )
        }
        prefs.edit().putStringSet("favorite_tracks_set", ids)
            .putString("favorite_tracks_meta", meta.toString())
            .putBoolean(DONE, true).apply()
        found.size to wanted.size
    }
}
