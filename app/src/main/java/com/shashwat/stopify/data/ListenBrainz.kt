package com.shashwat.stopify.data

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Sinkron Liked dan Most played antar HP lewat dua playlist privat di ListenBrainz (cukup User Token).
 * Data lengkap semua lagu disimpan terkompres di deskripsi playlist; lagu yang dikenal MusicBrainz
 * juga ditampilkan sebagai isi playlist. Aplikasi tidak mengirim riwayat "listens" sama sekali.
 */
object ListenBrainz {
    private const val TAG = "ListenBrainz"
    private const val API = "https://api.listenbrainz.org"
    private const val APP = "Stopify"
    private const val TOKEN = "lb_token"
    private const val USER = "lb_user"
    private const val LIKES = "lb_likes" // key lagu -> {l: liked, at: kapan berubah (ms)}
    private const val RECORD = "stopify_record" // penanda catatan sinkron versi lama
    private const val MBIDS = "lb_mbid" // key lagu -> MBID ("" = tidak dikenal MusicBrainz)
    private const val READY = "lb_playlist_ok" // playlist sudah terbukti tersimpan
    private const val LIKED_TITLE = "Stopify · Liked"
    private const val MOST_TITLE = "Stopify · Most played"
    private const val MARK = "STOPIFY1:"
    private const val JSPF = "https://musicbrainz.org/doc/jspf#playlist"
    private const val RECORDING = "https://musicbrainz.org/recording/"

    /** Naik tiap selesai sinkron, supaya layar membaca ulang. */
    var revision by mutableIntStateOf(0)
        private set
    var status by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var lastSync = 0L
    private var lastClient: SpotifyWebClient? = null
    private var pushJob: Job? = null
    private var cleaning = false

    private fun prefs(context: Context) = context.getSharedPreferences("stopify_prefs", Context.MODE_PRIVATE)
    private fun token(context: Context) = prefs(context).getString(TOKEN, null)
    fun user(context: Context): String? = prefs(context).getString(USER, null)

    private fun json(context: Context, key: String) =
        runCatching { JSONObject(prefs(context).getString(key, "{}").orEmpty()) }.getOrDefault(JSONObject())

    private fun save(context: Context, key: String, value: Any) =
        prefs(context).edit().putString(key, value.toString()).apply()

    /** Penanda lagu yang sama di HP mana pun: judul + artis pertama, huruf dan angka saja. */
    fun key(name: String, artist: String): String {
        fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
        return plain(name) + "|" + plain(artist.substringBefore(','))
    }

    suspend fun connect(context: Context, input: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val value = input.trim()
            require(value.isNotEmpty()) { "Token kosong" }
            val answer = call("/1/validate-token", value)
            require(answer.optBoolean("valid")) { "Token tidak valid" }
            val name = answer.getString("user_name")
            val edit = prefs(context).edit()
            // Ganti akun: catatan sinkron akun lama tidak boleh dipakai.
            if (user(context) != name) edit.remove(LIKES).remove(READY)
            edit.putString(TOKEN, value).putString(USER, name).apply()
            lastSync = 0L
            name
        }
    }

    fun disconnect(context: Context) {
        prefs(context).edit().remove(TOKEN).apply()
        status = ""
    }

    /** Love ditekan di HP ini: dicatat, lalu playlist diperbarui. */
    fun onFavorite(context: Context, track: SpotifyTrack, liked: Boolean) {
        val app = context.applicationContext
        if (token(app) == null) return
        val named = SongDb.dress(app, track)
        val k = key(named.name, named.artist)
        save(app, LIKES, json(app, LIKES).put(k, JSONObject().put("l", liked).put("at", System.currentTimeMillis())))
        pushLater(app, 5_000L)
    }

    /** Poin Most played bertambah: playlist diperbarui, tanpa mengirim riwayat "listens". */
    fun onListen(context: Context) {
        val app = context.applicationContext
        if (token(app) != null) pushLater(app, 30_000L)
    }

    /** Beberapa perubahan beruntun cukup satu kali sinkron. */
    @Synchronized
    private fun pushLater(app: Context, wait: Long) {
        val client = lastClient ?: return // app belum dibuka: tersinkron saat dibuka
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(wait)
            // Di scope terpisah supaya perubahan berikutnya tidak memutus sinkron yang sedang menulis.
            scope.launch { sync(app, client, force = true) }
        }
    }

    // ---- HTTP ----

    private suspend fun call(path: String, token: String, body: JSONObject? = null, retry: Boolean = true): JSONObject {
        val conn = URL(API + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("Authorization", "Token $token")
        conn.setRequestProperty("User-Agent", "$APP (Android)")
        if (body != null) {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = conn.responseCode
        val wait = (conn.getHeaderField("X-RateLimit-Reset-In")?.toLongOrNull() ?: 5L).coerceIn(1L, 60L)
        val left = conn.getHeaderField("X-RateLimit-Remaining")?.toIntOrNull()
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        if (code == 429 && retry) {
            delay(wait * 1000)
            return call(path, token, body, false)
        }
        if (code !in 200..299) throw java.io.IOException("ListenBrainz $code")
        if (left == 0) delay(wait * 1000)
        return JSONObject(text.ifEmpty { "{}" })
    }

    // ---- Sinkron dua arah ----

    /** Lagu yang pernah di-love lewat versi lama. */
    private data class Loved(val name: String, val artist: String)
    private data class Played(
        val name: String, val artist: String, val album: String, var info: JSONObject,
        var count: Int = 0, var last: Long = 0L,
        var liked: Boolean? = null, var likedAt: Long = 0L,
        var recPoints: Int = 0, var recLast: Long = 0L
    ) {
        val points get() = maxOf(count, recPoints)
    }

    private suspend fun loved(name: String, token: String): List<Loved> {
        val out = mutableListOf<Loved>()
        var offset = 0
        while (offset < 5000) {
            val answer = call("/1/feedback/user/$name/get-feedback?score=1&metadata=true&count=100&offset=$offset", token)
            val list = answer.getJSONArray("feedback")
            for (i in 0 until list.length()) {
                val meta = list.getJSONObject(i).optJSONObject("track_metadata") ?: continue
                out += Loved(meta.optString("track_name"), meta.optString("artist_name"))
            }
            offset += list.length()
            if (list.length() == 0 || offset >= answer.optInt("total_count")) break
        }
        return out
    }

    private suspend fun played(name: String, token: String): Map<String, Played> {
        val out = mutableMapOf<String, Played>()
        var maxTs = 0L
        repeat(50) {
            val older = if (maxTs > 0) "&max_ts=$maxTs" else ""
            val list = call("/1/user/$name/listens?count=1000$older", token).getJSONObject("payload").getJSONArray("listens")
            if (list.length() == 0) return out
            for (i in 0 until list.length()) {
                val listen = list.getJSONObject(i)
                maxTs = listen.optLong("listened_at")
                val meta = listen.getJSONObject("track_metadata")
                val info = meta.optJSONObject("additional_info") ?: continue
                if (info.optString("media_player") != APP) continue
                val title = meta.optString("track_name")
                val artist = meta.optString("artist_name")
                val p = out.getOrPut(key(title, artist)) { Played(title, artist, meta.optString("release_name"), info) }
                // Link Spotify lebih berguna di HP lain daripada alamat file lokal.
                if (info.optString("stopify_uri").startsWith("spotify:")) p.info = info
                val record = info.optJSONObject(RECORD)
                if (record == null) {
                    p.count++
                    p.last = maxOf(p.last, maxTs * 1000)
                } else {
                    p.recPoints = maxOf(p.recPoints, record.optInt("points"))
                    p.recLast = maxOf(p.recLast, record.optLong("last"))
                    if (record.has("l") && record.optLong("at") >= p.likedAt) {
                        p.liked = record.optBoolean("l")
                        p.likedAt = record.optLong("at")
                    }
                }
            }
        }
        return out
    }

    // ---- Playlist ----

    private class Cloud(val id: String?, val data: String, val tracks: List<String>)

    private fun pack(text: String): String {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(text.toByteArray()) }
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun unpack(annotation: String): String? {
        val code = Regex("$MARK([A-Za-z0-9+/=]+)").find(annotation)?.groupValues?.get(1) ?: return null
        return GZIPInputStream(Base64.decode(code, Base64.NO_WRAP).inputStream()).bufferedReader().readText()
    }

    private suspend fun playlistIds(path: String, token: String): Map<String, List<String>> {
        val out = mutableMapOf<String, MutableList<String>>()
        var offset = 0
        while (offset < 1000) {
            val answer = call("/1/user/$path/playlists?count=100&offset=$offset", token)
            val list = answer.getJSONArray("playlists")
            for (i in 0 until list.length()) {
                val playlist = list.getJSONObject(i).getJSONObject("playlist")
                val id = playlist.getString("identifier").trimEnd('/').substringAfterLast('/')
                out.getOrPut(playlist.optString("title")) { mutableListOf() } += id
            }
            offset += list.length()
            if (list.length() == 0 || offset >= answer.optInt("playlist_count")) break
        }
        return out
    }

    private suspend fun readPlaylist(id: String, token: String): Cloud {
        val playlist = call("/1/playlist/$id?fetch_metadata=false", token).getJSONObject("playlist")
        val list = playlist.optJSONArray("track") ?: JSONArray()
        val tracks = (0 until list.length()).map { i ->
            val value = list.getJSONObject(i).opt("identifier")
            val url = if (value is JSONArray) value.optString(0) else value?.toString().orEmpty()
            url.trimEnd('/').substringAfterLast('/')
        }
        val note = playlist.optString("annotation")
        val data = unpack(note)
        // Ada data tapi tidak terbaca: berhenti, jangan sampai ditimpa.
        if (data == null && note.contains(MARK)) throw java.io.IOException("data playlist rusak")
        return Cloud(id, data ?: "{}", tracks)
    }

    /** Gabungkan isi satu playlist ke [out]: love terbaru menang, poin terbesar dipakai. */
    private fun absorb(out: MutableMap<String, Played>, data: String) {
        val all = JSONObject(data)
        all.keys().forEach { k ->
            val e = all.getJSONObject(k)
            val info = JSONObject().put("stopify_uri", e.optString("u")).put("stopify_id", e.optString("i"))
                .put("cover", e.optString("c")).put("duration_ms", e.optLong("d"))
            val p = out.getOrPut(k) { Played(e.optString("n"), e.optString("a"), e.optString("b"), info) }
            if (e.has("l") && (p.liked == null || e.optLong("t") >= p.likedAt)) {
                p.liked = e.optBoolean("l")
                p.likedAt = e.optLong("t")
            }
            p.recPoints = maxOf(p.recPoints, e.optInt("p"))
            p.recLast = maxOf(p.recLast, e.optLong("s"))
        }
    }

    private fun entry(track: SpotifyTrack?, p: Played?): JSONObject? {
        val name = p?.name ?: track?.name ?: return null
        // Link Spotify yang sudah ada di cloud tidak diganti alamat file HP ini.
        val old = p?.info?.takeIf { it.optString("stopify_uri").startsWith("spotify:") }
        return JSONObject()
            .put("n", name).put("a", p?.artist ?: track?.artist.orEmpty()).put("b", p?.album ?: track?.album.orEmpty())
            .put("u", old?.optString("stopify_uri") ?: track?.uri ?: p?.info?.optString("stopify_uri").orEmpty())
            .put("i", old?.optString("stopify_id") ?: track?.id ?: p?.info?.optString("stopify_id").orEmpty())
            .put("c", track?.coverUrl?.takeIf { it.startsWith("http") } ?: p?.info?.optString("cover").orEmpty())
            .put("d", track?.durationMs?.takeIf { it > 0 } ?: p?.info?.optLong("duration_ms") ?: 0L)
    }

    /** MBID untuk tampilan playlist; dicari sedikit-sedikit dan diingat. */
    private suspend fun mbids(context: Context, token: String, songs: List<Pair<String, JSONObject>>): List<String> {
        val cache = json(context, MBIDS)
        var lookups = 0
        for ((k, e) in songs) {
            if (cache.has(k) || lookups >= 40) continue
            lookups++
            val query = "artist_name=" + URLEncoder.encode(e.optString("a").substringBefore(','), "UTF-8") +
                "&recording_name=" + URLEncoder.encode(e.optString("n"), "UTF-8")
            try {
                cache.put(k, call("/1/metadata/lookup/?$query", token).optString("recording_mbid"))
            } catch (e: java.io.IOException) {
                Log.w(TAG, "cari MBID gagal", e)
            }
        }
        save(context, MBIDS, cache)
        return songs.map { cache.optString(it.first) }.filter { it.length == 36 }.distinct()
    }

    private suspend fun writePlaylist(
        context: Context, token: String, title: String, cloud: Cloud,
        data: JSONObject, order: List<Pair<String, JSONObject>>
    ) {
        val text = data.toString()
        val wanted = mbids(context, token, order)
        if (cloud.id != null && cloud.data == text && cloud.tracks == wanted) return

        fun head() = JSONObject().put("title", title)
            .put("extension", JSONObject().put(JSPF, JSONObject().put("public", false)))

        val id = cloud.id ?: call(
            "/1/playlist/create", token, JSONObject().put("playlist", head().put("track", JSONArray()))
        ).getString("playlist_mbid")

        if (cloud.id == null || cloud.data != text) {
            val note = "Data sinkron Stopify (${order.size} lagu). Jangan diedit.\n$MARK${pack(text)}"
            call("/1/playlist/edit/$id", token, JSONObject().put("playlist", head().put("annotation", note)))
            // Dibaca ulang: pastikan datanya benar-benar tersimpan.
            if (readPlaylist(id, token).data != text) throw java.io.IOException("deskripsi playlist tidak tersimpan")
        }
        if (cloud.tracks != wanted) {
            if (cloud.tracks.isNotEmpty()) {
                call("/1/playlist/$id/item/delete", token, JSONObject().put("index", 0).put("count", cloud.tracks.size))
            }
            wanted.chunked(100).forEach { part ->
                val list = JSONArray()
                part.forEach { list.put(JSONObject().put("identifier", RECORDING + it)) }
                call("/1/playlist/$id/item/add", token, JSONObject().put("playlist", JSONObject().put("track", list)))
            }
        }
    }

    /** Hapus semua riwayat kiriman Stopify. Kiriman aplikasi lain tidak disentuh. */
    fun clearHistory(context: Context) {
        val app = context.applicationContext
        val token = token(app) ?: return
        val name = user(app) ?: return
        if (!prefs(app).getBoolean(READY, false)) {
            status = "Tekan Sinkronkan dulu sampai berhasil"
            return
        }
        if (cleaning) return
        cleaning = true
        scope.launch {
            var removed = 0
            try {
                val path = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                var maxTs = 0L
                while (true) {
                    val older = if (maxTs > 0) "&max_ts=$maxTs" else ""
                    val list = call("/1/user/$path/listens?count=1000$older", token)
                        .getJSONObject("payload").getJSONArray("listens")
                    if (list.length() == 0) break
                    for (i in 0 until list.length()) {
                        val listen = list.getJSONObject(i)
                        maxTs = listen.getLong("listened_at")
                        val info = listen.getJSONObject("track_metadata").optJSONObject("additional_info") ?: continue
                        if (info.optString("media_player") != APP) continue
                        val msid = listen.optString("recording_msid").ifEmpty { info.optString("recording_msid") }
                        if (msid.isEmpty()) continue
                        call("/1/delete-listen", token, JSONObject().put("listened_at", maxTs).put("recording_msid", msid))
                        removed++
                        status = "Membersihkan... $removed"
                    }
                }
                status = "$removed riwayat dihapus. Angka di web berubah setelah diproses server."
            } catch (e: Exception) {
                Log.w(TAG, "bersihkan gagal", e)
                status = "Berhenti di $removed: ${e.message}. Bisa diulang."
            } finally {
                cleaning = false
            }
        }
    }

    /** Cari lagu dari cloud di HP ini: file lokal dulu, lalu link Spotify yang tercatat, lalu pencarian. */
    private suspend fun resolve(
        context: Context, client: SpotifyWebClient, local: Map<String, SpotifyTrack>,
        name: String, artist: String, played: Played?
    ): SpotifyTrack? {
        val k = key(name, artist)
        local[k]?.let { return it }
        val uri = played?.info?.optString("stopify_uri").orEmpty()
        if (played != null && (uri.startsWith("spotify:") || uri.startsWith("youtube:"))) {
            return SpotifyTrack(
                id = played.info.optString("stopify_id").ifEmpty { idFromUri(uri) }, uri = uri, name = name, artist = artist, album = played.album,
                coverUrl = played.info.optString("cover").ifEmpty { null }, durationMs = played.info.optLong("duration_ms")
            )
        }
        return client.searchTracks("$name $artist").getOrNull()?.firstOrNull { key(it.name, it.artist) == k }
    }

    suspend fun sync(context: Context, client: SpotifyWebClient, force: Boolean = false) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val token = token(app) ?: return@withContext
        val name = user(app) ?: return@withContext
        if (!force && System.currentTimeMillis() - lastSync < 15_000L) return@withContext
        lastClient = client
        if (cleaning) return@withContext
        mutex.withLock<Unit> {
            status = "Menyinkronkan..."
            try {
                val path = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                // Semua diambil dulu; kalau ada yang gagal, data di HP tidak disentuh.
                val ids = playlistIds(path, token)
                suspend fun load(title: String): Pair<Cloud, List<Cloud>> {
                    // Dua HP bisa membuat playlist kembar: semua dibaca, ditulis ke satu.
                    val all = ids[title].orEmpty().sorted().map { readPlaylist(it, token) }
                    return (all.firstOrNull() ?: Cloud(null, "{}", emptyList())) to all
                }
                val (likedCloud, likedAll) = load(LIKED_TITLE)
                val (mostCloud, mostAll) = load(MOST_TITLE)
                val cloud = mutableMapOf<String, Played>()
                (likedAll + mostAll).forEach { absorb(cloud, it.data) }
                // Pertama kali: ambil data dari cara lama.
                var oldLoves = emptyList<Loved>()
                if (likedAll.isEmpty() || mostAll.isEmpty()) {
                    played(path, token).forEach { (k, p) -> if (k !in cloud) cloud[k] = p }
                    oldLoves = loved(path, token)
                }
                val store = prefs(app)
                fun keyOf(t: SpotifyTrack) = SongDb.dress(app, t).let { key(it.name, it.artist) }

                val local = runCatching { LocalMusic.load(app) }.getOrDefault(emptyList()).associateBy { keyOf(it) }
                val fetched = client.fetchLikedSongs(store).getOrDefault(emptyList())
                val likedIds = store.getStringSet("favorite_tracks_set", emptySet()).orEmpty()
                val liked = fetched.filter { it.id in likedIds }.map { SongDb.dress(app, it) }
                    .associateBy { key(it.name, it.artist) }

                val states = json(app, LIKES)
                val old = oldLoves.filter { it.name.isNotEmpty() }.associateBy { key(it.name, it.artist) }
                val mostKeys = MostPlayed.all(app).let { all ->
                    all.keys().asSequence().toList()
                        .map { MostPlayed.track(it, all.getJSONObject(it)) }
                        .groupBy { keyOf(it) }
                }

                val likedData = JSONObject()
                val mostData = JSONObject()
                var missed = 0
                val now = System.currentTimeMillis()

                for (k in (liked.keys + old.keys + cloud.keys + mostKeys.keys).sorted()) {
                    val p = cloud[k]
                    var track: SpotifyTrack? = liked[k] ?: mostKeys[k]?.first() ?: local[k]
                    suspend fun find(): SpotifyTrack? {
                        if (track == null) {
                            val title = p?.name ?: old[k]?.name ?: return null
                            val artist = p?.artist ?: old[k]?.artist.orEmpty()
                            track = resolve(app, client, local, title, artist, p)
                        }
                        return track
                    }

                    // ---- Liked: perubahan paling baru yang menang; data lama digabung. ----
                    val isLikedHere = k in liked
                    val saved = states.optJSONObject(k)
                    // Lagu yang tidak muncul di daftar BUKAN berarti di-unlike; unlike hanya dari tombol love.
                    val localState: Boolean? = if (isLikedHere) true else saved?.optBoolean("l")
                    val localAt = when {
                        saved == null -> 1L
                        saved.optBoolean("l") == localState -> saved.optLong("at")
                        else -> now // di-love lagi lewat Spotify
                    }
                    val cloudState: Boolean? = p?.liked ?: if (k in old) true else null
                    val cloudAt = if (p?.liked != null) p.likedAt else 1L
                    val wanted: Boolean? = when {
                        localState == null -> cloudState
                        cloudState == null -> localState
                        cloudAt > localAt -> cloudState
                        localAt > cloudAt -> localState
                        else -> localState || cloudState
                    }
                    val wantedAt = maxOf(if (localState != null) localAt else 0L, if (cloudState != null) cloudAt else 0L)
                    var applied = true
                    if (wanted == true && !isLikedHere) {
                        val t = find()
                        if (t != null) client.setTrackFavorite(t, true, store) else applied = false
                    } else if (wanted == false && isLikedHere) {
                        liked[k]?.let { t -> Liked.variants(app, t).forEach { client.setTrackFavorite(it, false, store) } }
                    }
                    if (wanted != null && applied) states.put(k, JSONObject().put("l", wanted).put("at", wantedAt))

                    // ---- Most played: poin terbesar, sama di semua HP. ----
                    val rows = mostKeys[k].orEmpty()
                    val entries = MostPlayed.all(app)
                    val points = maxOf(p?.points ?: 0, rows.maxOfOrNull { entries.optJSONObject(it.uri)?.optInt("points") ?: 0 } ?: 0)
                    val last = maxOf(p?.last ?: 0L, p?.recLast ?: 0L, rows.maxOfOrNull { entries.optJSONObject(it.uri)?.optLong("last") ?: 0L } ?: 0L)
                    if (points > 0) {
                        val t = find()
                        if (t != null) MostPlayed.merge(app, t, points, last, rows.map { it.uri }) else applied = false
                    }
                    if (!applied) missed++

                    // ---- Data untuk playlist. ----
                    if (wanted != null) entry(track, p)?.let { likedData.put(k, it.put("l", wanted).put("t", wantedAt)) }
                    if (points > 0) entry(track, p)?.let { mostData.put(k, it.put("p", points).put("s", last)) }
                }
                save(app, LIKES, states)

                fun songs(data: JSONObject) = data.keys().asSequence().map { it to data.getJSONObject(it) }.toList()
                val likedOrder = songs(likedData).filter { it.second.optBoolean("l") }
                    .sortedByDescending { it.second.optLong("t") }
                val mostOrder = songs(mostData).sortedWith(
                    compareByDescending<Pair<String, JSONObject>> { it.second.optInt("p") }
                        .thenByDescending { it.second.optLong("s") }
                ).take(100)
                writePlaylist(app, token, LIKED_TITLE, likedCloud, likedData, likedOrder)
                writePlaylist(app, token, MOST_TITLE, mostCloud, mostData, mostOrder)
                store.edit().putBoolean(READY, true).apply()

                lastSync = System.currentTimeMillis()
                val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                status = "Tersinkron $time: ${likedOrder.size} liked, ${mostOrder.size} most played" +
                    if (missed > 0) " ($missed tidak ketemu di HP ini)" else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "sinkron gagal", e)
                status = "Gagal sinkron: ${e.message}"
            } finally {
                revision++
            }
            Unit
        }
    }
}
