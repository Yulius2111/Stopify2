package com.shashwat.stopify.data

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sinkron Liked dan Most played antar HP lewat akun ListenBrainz (cukup User Token).
 * Tiap lagu disimpan sebagai "catatan" (status liked + poin Most played + link lagunya) berupa listen
 * bertanda stopify_record, supaya semua HP membaca data yang sama persis.
 */
object ListenBrainz {
    private const val TAG = "ListenBrainz"
    private const val API = "https://api.listenbrainz.org"
    private const val APP = "Stopify"
    private const val TOKEN = "lb_token"
    private const val USER = "lb_user"
    private const val PENDING = "lb_pending" // kiriman yang belum berhasil
    private const val LIKES = "lb_likes" // key lagu -> {l: liked, at: kapan berubah (ms)}
    private const val RECORD = "stopify_record"

    /** Naik tiap selesai sinkron, supaya layar membaca ulang. */
    var revision by mutableIntStateOf(0)
        private set
    var status by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val queueLock = Any()
    private var lastSync = 0L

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
            if (user(context) != name) edit.remove(PENDING).remove(LIKES)
            edit.putString(TOKEN, value).putString(USER, name).apply()
            lastSync = 0L
            name
        }
    }

    fun disconnect(context: Context) {
        prefs(context).edit().remove(TOKEN).apply()
        status = ""
    }

    // ---- Antrean kiriman ----

    private fun pending(context: Context) =
        runCatching { JSONArray(prefs(context).getString(PENDING, "[]").orEmpty()) }.getOrDefault(JSONArray())

    private fun enqueue(context: Context, item: JSONObject) = synchronized(queueLock) {
        save(context, PENDING, pending(context).put(item))
    }

    private fun dequeue(context: Context, id: String) = synchronized(queueLock) {
        val old = pending(context)
        val rest = JSONArray()
        for (i in 0 until old.length()) old.getJSONObject(i).let { if (it.optString("id") != id) rest.put(it) }
        save(context, PENDING, rest)
    }

    private fun item(type: String, track: SpotifyTrack) = JSONObject()
        .put("id", java.util.UUID.randomUUID().toString())
        .put("type", type)
        .put("at", System.currentTimeMillis() / 1000)
        .put("name", track.name).put("artist", track.artist).put("album", track.album)
        .put("uri", track.uri).put("trackId", track.id)
        .put("cover", track.coverUrl.orEmpty()).put("duration", track.durationMs)

    /** Love ditekan di HP ini. */
    fun onFavorite(context: Context, track: SpotifyTrack, liked: Boolean) {
        val app = context.applicationContext
        if (token(app) == null) return
        val named = SongDb.dress(app, track)
        val k = key(named.name, named.artist)
        val now = System.currentTimeMillis()
        save(app, LIKES, json(app, LIKES).put(k, JSONObject().put("l", liked).put("at", now)))
        enqueue(app, item("record", named).put(RECORD, JSONObject().put("l", liked).put("at", now)))
        scope.launch { mutex.withLock { runCatching { flush(app) }.onFailure { Log.w(TAG, "kirim love gagal", it) } } }
    }

    /** Lagu dapat 1 poin Most played: dikirim sebagai 1 listen. */
    fun onListen(context: Context, track: SpotifyTrack) {
        val app = context.applicationContext
        if (token(app) == null) return
        scope.launch {
            enqueue(app, item("listen", SongDb.dress(app, track)))
            mutex.withLock { runCatching { flush(app) }.onFailure { Log.w(TAG, "kirim listen gagal", it) } }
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

    private fun metadata(item: JSONObject): JSONObject {
        val info = JSONObject()
            .put("media_player", APP).put("submission_client", APP)
            .put("stopify_uri", item.optString("uri")).put("stopify_id", item.optString("trackId"))
        item.optJSONObject(RECORD)?.let { info.put(RECORD, it) }
        item.optString("cover").takeIf { it.startsWith("http") }?.let { info.put("cover", it) }
        item.optLong("duration").takeIf { it > 0 }?.let { info.put("duration_ms", it) }
        val meta = JSONObject()
            .put("artist_name", item.optString("artist").ifBlank { "Unknown" })
            .put("track_name", item.optString("name").ifBlank { "Unknown" })
            .put("additional_info", info)
        item.optString("album").takeIf { it.isNotBlank() }?.let { meta.put("release_name", it) }
        return meta
    }

    private suspend fun submit(token: String, type: String, items: List<JSONObject>) {
        val payload = JSONArray()
        items.forEach { payload.put(JSONObject().put("listened_at", it.getLong("at")).put("track_metadata", metadata(it))) }
        call("/1/submit-listens", token, JSONObject().put("listen_type", type).put("payload", payload))
    }

    private suspend fun flush(context: Context) {
        val token = token(context) ?: return
        val queue = pending(context)
        for (i in 0 until queue.length()) {
            val op = queue.getJSONObject(i)
            try {
                // "love"/"unlove" sisa versi lama tinggal dibuang.
                when (op.optString("type")) {
                    "listen" -> submit(token, "single", listOf(op))
                    "record" -> submit(token, "import", listOf(op))
                }
            } catch (e: java.io.IOException) {
                // Ditolak permanen (data tidak valid): dibuang supaya antrean tidak macet.
                if (e.message != "ListenBrainz 400") throw e
            }
            dequeue(context, op.optString("id"))
        }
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

    /** Cari lagu dari cloud di HP ini: file lokal dulu, lalu link Spotify yang tercatat, lalu pencarian. */
    private suspend fun resolve(
        context: Context, client: SpotifyWebClient, local: Map<String, SpotifyTrack>,
        name: String, artist: String, played: Played?
    ): SpotifyTrack? {
        val k = key(name, artist)
        local[k]?.let { return it }
        val uri = played?.info?.optString("stopify_uri").orEmpty()
        if (played != null && uri.startsWith("spotify:")) {
            return SpotifyTrack(
                id = played.info.optString("stopify_id"), uri = uri, name = name, artist = artist, album = played.album,
                coverUrl = played.info.optString("cover").ifEmpty { null }, durationMs = played.info.optLong("duration_ms")
            )
        }
        return client.searchTracks("$name $artist").getOrNull()?.firstOrNull { key(it.name, it.artist) == k }
    }

    suspend fun sync(context: Context, client: SpotifyWebClient, force: Boolean = false) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val token = token(app) ?: return@withContext
        val name = user(app) ?: return@withContext
        if (!force && System.currentTimeMillis() - lastSync < 60_000L) return@withContext
        mutex.withLock<Unit> {
            status = "Menyinkronkan..."
            try {
                flush(app)
                val path = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                // Semua diambil dulu; kalau ada yang gagal, data di HP tidak disentuh.
                val cloud = played(path, token)
                val oldLoves = loved(path, token)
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

                val upload = mutableListOf<JSONObject>()
                var missed = 0
                val now = System.currentTimeMillis()

                for (k in liked.keys + old.keys + cloud.keys + mostKeys.keys) {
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

                    // ---- Kirim kalau cloud belum sama. ----
                    val likeChanged = wanted != null && (p?.liked != wanted)
                    val pointsChanged = points > 0 && (points > (p?.recPoints ?: 0) || last > (p?.recLast ?: 0L))
                    val t = track
                    if (t != null && (likeChanged || pointsChanged)) {
                        val record = JSONObject().put("points", points).put("last", last)
                        if (wanted != null) record.put("l", wanted).put("at", wantedAt)
                        upload += item("record", SongDb.dress(app, t)).put(RECORD, record)
                    }
                }
                save(app, LIKES, states)

                // Waktu dibuat berbeda-beda supaya tidak ada yang terlewat saat dibaca per halaman.
                val stamp = now / 1000
                upload.forEachIndexed { i, record -> record.put("at", stamp - i) }
                upload.chunked(100).forEach { submit(token, "import", it); delay(300) }

                lastSync = System.currentTimeMillis()
                val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                status = "Tersinkron $time" + if (missed > 0) " ($missed lagu tidak ketemu di HP ini)" else ""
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
