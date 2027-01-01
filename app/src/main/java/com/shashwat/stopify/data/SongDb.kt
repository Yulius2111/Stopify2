package com.shashwat.stopify.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Database pusat peta artis: kunci SHA-256 isi file; berisi artis, judul, dan nama asli. */
object SongDb {
    private class Found(val uri: Uri, val name: String, val size: Long, val modified: Long, val excluded: Boolean)

    private fun file(context: Context) = File(context.filesDir, "peta_db.json")

    fun read(context: Context): JSONObject =
        runCatching { JSONObject(file(context).readText()) }.getOrElse { JSONObject() }

    @Volatile
    private var held: Pair<String, JSONObject>? = null

    private fun fileStamp(context: Context) = "${file(context).lastModified()}|${file(context).length()}"

    /** Database untuk dibaca saja (jangan diubah); diurai ulang hanya kalau filenya berubah. */
    @Synchronized
    fun snapshot(context: Context): JSONObject {
        val now = fileStamp(context)
        held?.let { if (it.first == now) return it.second }
        return read(context).also { held = now to it }
    }

    /** Menyiapkan indeks di latar belakang saat app dibuka. */
    fun warmUp(context: Context) {
        Thread { runCatching { index(context) } }.start()
    }

    /** Naik tiap database ditulis, supaya pemutar dan daftar lagu memakai data terbaru. */
    var revision by mutableIntStateOf(0)
        private set

    private fun write(context: Context, db: JSONObject) {
        file(context).writeText(db.toString(2))
        revision++
    }

    private class Info(val artist: String, val title: String, val cover: String?)

    @Volatile
    private var index: Pair<String, Map<String, Info>>? = null

    /** uri lagu -> data database. Disusun ulang hanya kalau file database berubah. */
    @Synchronized
    private fun index(context: Context): Map<String, Info> {
        val stamp = fileStamp(context)
        index?.let { if (it.first == stamp) return it.second }
        val db = read(context)
        val songs = db.keys().asSequence().map { it to db.getJSONObject(it) }.toList()
        fun artistKey(e: JSONObject) = e.optString("artist").lowercase()
        fun own(sha: String) = cover(context, sha).takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }
        val byArtist = mutableMapOf<String, String>()
        songs.forEach { (sha, e) ->
            if (artistKey(e) !in setOf("tanpa artis", "unknown", "artis tidak dikenal", "<unknown>", "")) own(sha)?.let { byArtist.putIfAbsent(artistKey(e), it) }
        }
        val map = mutableMapOf<String, Info>()
        songs.forEach { (sha, e) ->
            // Tanpa cover sendiri (dan tanpa gambar di filenya): pinjam cover artisnya, seperti di peta.
            val art = own(sha) ?: if (e.optBoolean("art")) null else byArtist[artistKey(e)]
            val info = Info(e.optString("artist"), e.optString("title"), art)
            map[e.optString("uri")] = info
            // Salinan file yang isinya sama (SHA sama) ikut mendapat data yang sama.
            e.optJSONArray("uris")?.let { all -> for (i in 0 until all.length()) map[all.getString(i)] = info }
        }
        index = stamp to map
        return map
    }

    /** Benar kalau file dengan uri ini tercatat di database (kunci SHA-256 isinya). */
    fun has(context: Context, uri: String) = index(context).containsKey(uri)

    /** Judul dan artis menurut database: cocok lewat file-nya, atau kalau tidak, lewat nama judul + artis. */
    fun find(context: Context, track: SpotifyTrack): Pair<String, String>? {
        val all = index(context)
        all[track.uri]?.let { return it.title to it.artist }
        fun key(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val title = key(track.name)
        val artist = key(track.artist)
        if (title.isEmpty() || artist.isEmpty()) return null
        return all.values.firstOrNull { key(it.title) == title && key(it.artist) == artist }?.let { it.title to it.artist }
    }

    /** Melengkapi judul, artis, dan cover sebuah lagu lokal dari database, dari mana pun asalnya. */
    fun dress(context: Context, track: SpotifyTrack): SpotifyTrack {
        if (!LocalMusic.isLocal(track.uri)) return track
        val info = index(context)[track.uri] ?: return track
        return track.copy(
            name = info.title.ifBlank { track.name },
            artist = info.artist.takeIf { it.isNotBlank() && it != "Tanpa artis" } ?: track.artist,
            coverUrl = info.cover ?: track.coverUrl
        )
    }

    /** Link video yang sudah terbukti benar (ditonton lebih dari separuh); null = dihapus lagi. */
    @Synchronized
    fun markVideo(context: Context, track: SpotifyTrack, videoId: String?) {
        fun key(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val db = read(context)
        var changed = false
        db.keys().forEach { sha ->
            val e = db.getJSONObject(sha)
            val copies = e.optJSONArray("uris")
            val same = e.optString("uri") == track.uri ||
                (copies != null && (0 until copies.length()).any { copies.getString(it) == track.uri }) ||
                (key(track.name).isNotEmpty() && key(e.optString("title")) == key(track.name) &&
                    key(e.optString("artist")) == key(track.artist))
            if (!same) return@forEach
            if (videoId == null) e.remove("video")
            else e.put("video", "https://www.youtube.com/watch?v=$videoId").put("videoValid", true)
            if (videoId == null) e.remove("videoValid")
            changed = true
        }
        if (changed) write(context, db)
    }

    /** Link video terbukti yang tersimpan di database untuk lagu ini, atau null. */
    fun video(context: Context, track: SpotifyTrack): String? {
        fun key(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val db = snapshot(context)
        val title = key(track.name)
        val artist = key(track.artist)
        val entry = db.keys().asSequence().map { db.getJSONObject(it) }.firstOrNull { e ->
            e.optBoolean("videoValid") && (e.optString("uri") == track.uri ||
                (title.isNotEmpty() && key(e.optString("title")) == title && key(e.optString("artist")) == artist))
        } ?: return null
        return entry.optString("video").substringAfter("v=", "").ifEmpty { null }
    }

    fun songs(context: Context): List<Pair<String, JSONObject>> {
        val db = read(context)
        return db.keys().asSequence().map { it to db.getJSONObject(it) }.filter { it.second.optBoolean("here") }.toList()
    }

    /** Unduhan Spotify dihapus: buang juga dari database. */
    fun forget(context: Context, uri: String) {
        val db = read(context)
        val gone = db.keys().asSequence().toList().filter { db.getJSONObject(it).optString("uri") == uri }
        if (gone.isEmpty()) return
        gone.forEach { db.remove(it); cover(context, it).delete() }
        write(context, db)
    }

    fun pending(context: Context) = songs(context).filter { !it.second.optBoolean("parsed") }

    private fun norm(text: String) = text.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Semua lagu di HP menurut MediaStore, tanpa batas jumlah. Gagal baca = error, bukan daftar kosong. */
    private fun list(context: Context): List<Found> {
        val out = mutableListOf<Found>()
        val media = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DURATION
        )
        val excluded = LocalMusic.excluded(context)
        val shortest = LocalMusic.minSeconds(context) * 1000L
        context.contentResolver.query(media, columns, null, null, null)!!.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                // Lebih pendek dari batas di Pengaturan > Local: dilewati (0 = durasi tidak diketahui).
                if (shortest > 0 && c.getLong(5) in 1..shortest) continue
                val path = c.getString(4)
                val folder = path?.substringBeforeLast('/')
                out.add(Found(ContentUris.withAppendedId(media, c.getLong(0)), name, c.getLong(2), c.getLong(3), folder in excluded))
            }
        }
        return out
    }

    fun cover(context: Context, sha: String) = File(File(context.filesDir, "covers"), "$sha.jpg")

    /** Cover disimpan kecil sekali saja, supaya peta artis cepat dibuka. */
    private fun cacheCover(context: Context, sha: String, uri: Uri) {
        val target = cover(context, sha)
        if (target.exists()) return
        runCatching {
            val tags = MediaMetadataRetriever()
            val bytes = try { tags.setDataSource(context, uri); tags.embeddedPicture } finally { tags.release() }
            if (bytes == null) return
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })!!
            target.parentFile!!.mkdirs()
            target.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            image.recycle()
        }
    }

    /** Lagu yang belum punya gambar cover. */
    fun withoutCover(context: Context) = songs(context).filter { !cover(context, it.first).exists() }

    /**
     * Cover dari internet, disimpan di database aplikasi saja; file musik tidak disentuh.
     * Urutannya: satu pencarian iTunes per artis, lalu Deezer untuk artis yang belum dapat, lalu per lagu.
     * [onArtists] dipanggil begitu tahap artis selesai. Mengembalikan jumlah cover yang masuk.
     */
    suspend fun fillCovers(context: Context, targets: List<Pair<String, JSONObject>>, onArtists: suspend (Int) -> Unit): Int {
        fun name(e: JSONObject) = e.optString("artist").lowercase()
        // Artis yang belum punya gambar sama sekali, diwakili satu lagunya.
        val covered = songs(context).filter { cover(context, it.first).exists() }.map { name(it.second) }.toSet()
        var waiting = targets.filter { name(it.second) !in covered && name(it.second) != "tanpa artis" }
            .distinctBy { name(it.second) }
        val done = mutableSetOf<String>()

        // 1. iTunes satu per satu; begitu ditolak, sisanya langsung ke Deezer tanpa menunggu.
        for (song in waiting) {
            if (!AlbumCover.itunesReady) break
            done += store(context, listOf(song), AlbumCover::itunes)
        }
        // 2. Artis sisanya lewat Deezer.
        waiting = waiting.filter { it.first !in done }
        done += store(context, waiting, AlbumCover::deezer)
        onArtists(done.size)
        // 3. Lagu-lagu selebihnya.
        done += store(context, targets.filter { it.first !in done }, AlbumCover::deezer)
        return done.size
    }

    /** Empat sekaligus; disimpan per kelompok supaya tidak hilang kalau aplikasi ditutup. */
    private suspend fun store(
        context: Context,
        songs: List<Pair<String, JSONObject>>,
        find: suspend (String, String) -> String?
    ): List<String> {
        val stored = mutableListOf<String>()
        for (group in songs.chunked(4)) {
            val done = coroutineScope {
                group.map { (sha, e) ->
                    async(Dispatchers.IO) {
                        val url = find(e.optString("artist"), e.optString("title"))
                        if (url != null && download(url, cover(context, sha))) sha to url else null
                    }
                }.awaitAll().filterNotNull()
            }
            if (done.isEmpty()) continue
            val db = read(context)
            done.forEach { (sha, url) -> db.optJSONObject(sha)?.put("art", true)?.put("coverUrl", url) }
            write(context, db)
            stored += done.map { it.first }
        }
        return stored
    }

    private fun download(url: String, target: File): Boolean {
        val temp = File(target.path + ".tmp")
        return runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            try {
                check(connection.responseCode in 200..299)
                target.parentFile!!.mkdirs()
                connection.inputStream.use { input -> temp.outputStream().use { input.copyTo(it) } }
                temp.length() > 0 && temp.renameTo(target)
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false).also { if (!it) temp.delete() }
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

    /**
     * Scan penuh. Lagu yang sudah ada di database tidak dibaca ulang; yang filenya sudah tidak ada dihapus.
     * Lagu di folder dikecualikan disembunyikan saja. Mengembalikan jumlah lagu baru.
     */
    fun scan(context: Context): Int {
        val db = read(context)
        val known = db.keys().asSequence().associateBy { db.getJSONObject(it).let { e -> "${e.optString("uri")}|${e.optLong("size")}|${e.optLong("modified")}" } }
        val seed = context.assets.open("peta-seed.txt").bufferedReader().readLines()
            .map { it.split("|") }.filter { it.size == 3 }.associateBy { norm(it[2]) }
        val found = list(context)
        val present = mutableSetOf<String>()
        db.keys().forEach { db.getJSONObject(it).apply { put("here", false); remove("asked") } }
        // Nama file yang sudah dikenal tiap lagu, untuk mengetahui file yang diganti namanya.
        val before = db.keys().asSequence().associateWith { key ->
            val e = db.getJSONObject(key)
            val all = e.optJSONArray("names")
            if (all == null) setOf(e.optString("file")) else List(all.length()) { all.getString(it) }.toSet()
        }
        val names = mutableMapOf<String, MutableSet<String>>()
        val renamed = mutableSetOf<String>()
        var added = 0

        val copies = mutableMapOf<String, MutableList<String>>()
        for (f in found) {
            var key = known["${f.uri}|${f.size}|${f.modified}"]
            // File di folder dikecualikan hanya dibaca kalau mungkin sama dengan lagu yang sudah tersimpan.
            if (key == null && f.excluded && db.keys().asSequence().none { db.getJSONObject(it).optLong("size") == f.size }) continue
            if (key == null) key = runCatching { sha(context, f.uri) }.getOrNull() ?: continue
            present.add(key)
            if (f.excluded) continue
            copies.getOrPut(key) { mutableListOf() }.add(f.uri.toString())
            names.getOrPut(key) { mutableSetOf() }.add(f.name)
            if (before[key]?.contains(f.name) == false) renamed.add(key)
            val old = db.optJSONObject(key)
            // Lagu baru atau namanya diganti: dibaca ulang. Link video yang tersimpan dipertahankan.
            val entry = if (old != null && (before[key]?.contains(f.name) != false)) old else (old ?: JSONObject()).also { e ->
                if (old == null) added++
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
                val hit = seed[norm(base)] ?: YtFiles.namesFor(context, f.name)
                e.put("artist", hit?.get(0) ?: artist?.takeIf { it.isNotBlank() } ?: "Tanpa artis")
                e.put("title", hit?.get(1) ?: title?.takeIf { it.isNotBlank() } ?: base)
                e.put("file", f.name).put("art", art).put("parsed", hit != null)
            }
            entry.put("names", JSONArray(names.getValue(key).toList()))
            entry.put("uri", f.uri.toString()).put("size", f.size).put("modified", f.modified).put("here", true).put("uris", JSONArray(copies.getValue(key)))
            db.put(key, entry)
            if (entry.optBoolean("art")) cacheCover(context, key, f.uri)
        }
        // Folder Download Spotify ikut discan, tanpa prioritas atas lagu dari HP.
        val downloads = StopifyDownloadManager.getInstance(context)
        downloads.loadDownloadedTracks()
        for (track in downloads.downloadedTracks.value) {
            val audio = downloads.getDownloadedAudioFile(track.id) ?: continue
            val size = audio.length()
            val modified = audio.lastModified() / 1000
            val key = known["${track.uri}|$size|$modified"]
                ?: runCatching { sha(context, Uri.fromFile(audio)) }.getOrNull() ?: continue
            present.add(key)
            val entry = db.optJSONObject(key) ?: JSONObject().also {
                added++
                it.put("artist", track.artist).put("title", track.name)
                    .put("file", "${track.artist} - ${track.name}").put("parsed", true)
            }
            val saved = File(audio.parentFile, "cover.jpg")
            val target = cover(context, key)
            if (!target.exists() && saved.exists()) runCatching {
                target.parentFile!!.mkdirs()
                saved.copyTo(target)
            }
            entry.put("uri", track.uri).put("size", size).put("modified", modified).put("here", true)
                .put("art", target.exists()).put("uris", JSONArray().put(track.uri))
            db.put(key, entry)
        }
        db.keys().asSequence().toList().filter { it !in present }.forEach {
            db.remove(it)
            cover(context, it).delete()
        }
        // Hasil "Rapikan (AI)" yang masuk selama scan tidak boleh tertimpa.
        val latest = read(context)
        db.keys().forEach { key ->
            val now = latest.optJSONObject(key)
            // Link video yang dicatat selama scan juga tidak boleh tertimpa.
            if (now != null && now.has("video")) db.getJSONObject(key).put("video", now.getString("video")).put("videoValid", true)
            if (now != null && now.optBoolean("parsed") && key !in renamed) {
                db.getJSONObject(key).put("artist", now.getString("artist")).put("title", now.getString("title")).put("parsed", true)
            }
        }
        write(context, db)
        return added
    }

    private val DOWNLOADER = Regex("""^YTDown(?:\.com)?_YouTube_(?:(.*?)_)?Media_([\w-]{11})_\d+_\d+k""", RegexOption.IGNORE_CASE)
    private val NOT_A_NAME = setOf("", "-", "?", "unknown", "tanpa artis", "tidak diketahui", "artis tidak dikenal", "n/a")

    /** Nama file pengunduh dibersihkan: (kata-kata judulnya, id video). Kata kosong = hanya ada id. */
    fun cleanFileName(file: String): Pair<String, String?> {
        val hit = DOWNLOADER.find(file) ?: return file.substringBeforeLast('.').replace('_', ' ').trim() to null
        val words = hit.groupValues[1].replace('-', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        return words to hit.groupValues[2]
    }

    /** Lagu yang masih perlu ditanyakan ke AI pada scan ini. */
    fun unnamed(context: Context) = pending(context).filter { it.second.optInt("asked") < 1 }

    /** Dicatat supaya lagu yang dilewati AI tidak diulang tanpa henti. */
    @Synchronized
    fun markAsked(context: Context, shas: List<String>) {
        val db = read(context)
        shas.forEach { sha ->
            val e = db.optJSONObject(sha) ?: return@forEach
            if (!e.optBoolean("parsed")) e.put("asked", e.optInt("asked") + 1)
        }
        write(context, db)
    }

    /**
     * Lapis kedua untuk lagu yang AI-nya menjawab tanpa artis: nama file "Artis - Judul",
     * lalu tag di dalam file. Yang tetap tidak punya artis menunggu scan berikutnya.
     */
    @Synchronized
    fun fallback(context: Context, shas: List<String>) {
        val db = read(context)
        shas.forEach { sha ->
            val e = db.optJSONObject(sha) ?: return@forEach
            if (e.optBoolean("parsed")) return@forEach
            val parts = cleanFileName(e.optString("file")).first.split(" - ", limit = 2).map { it.trim() }
            if (parts.size == 2 && parts.all { it.lowercase() !in NOT_A_NAME } && !parts[0].all { it.isDigit() }) {
                e.put("artist", parts[0]).put("title", parts[1]).put("parsed", true)
            } else if (e.optString("artist").trim().lowercase() !in NOT_A_NAME) {
                e.put("parsed", true) // artis dan judul dari tag file
            }
        }
        write(context, db)
    }

    /** Membaca baris KODE|Artis|Judul dari teks apa pun. Mengembalikan jumlah lagu yang dijawab. */
    fun apply(context: Context, text: String): Int {
        val db = read(context)
        val waiting = pending(context).associate { it.first.take(10) to it.first }
        val line = Regex("""([0-9a-f]{10})\s*[|\t]\s*([^|\t\n]+?)\s*[|\t]\s*([^|\t\n]+)""")
        var count = 0
        for (match in line.findAll(text)) {
            val (code, artist, title) = match.destructured
            val key = waiting[code] ?: continue
            count++
            if (artist.trim().lowercase() in NOT_A_NAME || title.trim().lowercase() in NOT_A_NAME) continue
            db.getJSONObject(key).put("artist", artist.trim()).put("title", title.trim()).put("parsed", true)
        }
        if (count > 0) write(context, db)
        return count
    }
}
