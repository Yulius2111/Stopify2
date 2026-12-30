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
 * Liked = "love" di ListenBrainz. Most played = jumlah listen yang dikirim aplikasi ini.
 */
object ListenBrainz {
    private const val TAG = "ListenBrainz"
    private const val API = "https://api.listenbrainz.org"
    private const val APP = "Stopify"
    private const val TOKEN = "lb_token"
    private const val USER = "lb_user"
    private const val PENDING = "lb_pending" // kiriman yang belum berhasil
    private const val SYNCED = "lb_synced" // key lagu -> msid love yang sudah sama di cloud
    private const val REMOVED = "lb_removed" // key lagu -> kapan di-unlike (detik)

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
            if (user(context) != name) edit.remove(PENDING).remove(SYNCED).remove(REMOVED)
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
        enqueue(app, item(if (liked) "love" else "unlove", named))
        val removed = json(app, REMOVED)
        val k = key(named.name, named.artist)
        if (liked) removed.remove(k) else removed.put(k, System.currentTimeMillis() / 1000)
        save(app, REMOVED, removed)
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
        item.optString("cover").takeIf { it.startsWith("http") }?.let { info.put("cover", it) }
        item.optLong("duration").takeIf { it > 0 }?.let { info.put("duration_ms", it) }
        val meta = JSONObject()
            .put("artist_name", item.optString("artist").ifBlank { "Unknown" })
            .put("track_name", item.optString("name").ifBlank { "Unknown" })
            .put("additional_info", info)
        item.optString("album").takeIf { it.isNotBlank() }?.let { meta.put("release_name", it) }
        return meta
    }

    /** MSID lagu tanpa menambah riwayat (dikirim sebagai "playing now"). */
    private suspend fun msid(item: JSONObject, token: String): String {
        val body = JSONObject().put("listen_type", "playing_now")
            .put("payload", JSONArray().put(JSONObject().put("track_metadata", metadata(item))))
        return call("/1/submit-listens?return_msid=true", token, body).getString("recording_msid")
    }

    private suspend fun score(msid: String, value: Int, token: String) {
        call("/1/feedback/recording-feedback", token, JSONObject().put("recording_msid", msid).put("score", value))
        delay(300)
    }

    private suspend fun flush(context: Context) {
        val token = token(context) ?: return
        val queue = pending(context)
        for (i in 0 until queue.length()) {
            val op = queue.getJSONObject(i)
            val k = key(op.optString("name"), op.optString("artist"))
            try {
                when (op.optString("type")) {
                    "listen" -> call(
                        "/1/submit-listens", token, JSONObject().put("listen_type", "single").put(
                            "payload", JSONArray().put(JSONObject().put("listened_at", op.getLong("at")).put("track_metadata", metadata(op)))
                        )
                    )
                    "love" -> {
                        val id = msid(op, token)
                        score(id, 1, token)
                        save(context, SYNCED, json(context, SYNCED).put(k, id))
                    }
                    "unlove" -> {
                        val synced = json(context, SYNCED)
                        score(synced.optString(k).ifEmpty { msid(op, token) }, 0, token)
                        synced.remove(k)
                        save(context, SYNCED, synced)
                    }
                }
            } catch (e: java.io.IOException) {
                // Ditolak permanen (data tidak valid): dibuang supaya antrean tidak macet.
                if (e.message != "ListenBrainz 400") throw e
            }
            dequeue(context, op.optString("id"))
        }
    }

    // ---- Sinkron dua arah ----

    private data class Loved(val msid: String, val name: String, val artist: String, val created: Long)
    private data class Played(val name: String, val artist: String, val album: String, val info: JSONObject, var count: Int)

    private suspend fun loved(name: String, token: String): List<Loved> {
        val out = mutableListOf<Loved>()
        var offset = 0
        while (offset < 5000) {
            val answer = call("/1/feedback/user/$name/get-feedback?score=1&metadata=true&count=100&offset=$offset", token)
            val list = answer.getJSONArray("feedback")
            for (i in 0 until list.length()) {
                val f = list.getJSONObject(i)
                val meta = f.optJSONObject("track_metadata")
                val id = f.optString("recording_msid").takeIf { it.isNotEmpty() && it != "null" } ?: continue
                out += Loved(id, meta?.optString("track_name").orEmpty(), meta?.optString("artist_name").orEmpty(), f.optLong("created"))
            }
            offset += list.length()
            if (list.length() == 0 || offset >= answer.optInt("total_count")) break
        }
        return out
    }

    private suspend fun played(name: String, token: String): Map<String, Played> {
        val out = mutableMapOf<String, Played>()
        var maxTs = 0L
        repeat(20) {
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
                out.getOrPut(key(title, artist)) { Played(title, artist, meta.optString("release_name"), info, 0) }.count++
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
                val history = played(path, token)
                val cloud = loved(path, token)
                val store = prefs(app)

                val local = runCatching { LocalMusic.load(app) }.getOrDefault(emptyList())
                    .associateBy { t -> SongDb.dress(app, t).let { key(it.name, it.artist) } }
                val liked = client.fetchLikedSongs(store).getOrDefault(emptyList())
                    .map { SongDb.dress(app, it) }
                    .filter { it.id in store.getStringSet("favorite_tracks_set", emptySet()).orEmpty() }
                    .associateBy { key(it.name, it.artist) }

                val synced = json(app, SYNCED)
                val removed = json(app, REMOVED)
                val cloudIds = cloud.map { it.msid }.toSet()

                // Di-unlike di HP lain.
                for (k in synced.keys().asSequence().toList()) {
                    if (synced.getString(k) in cloudIds) continue
                    liked[k]?.let { t -> Liked.variants(app, t).forEach { client.setTrackFavorite(it, false, store) } }
                    removed.put(k, System.currentTimeMillis() / 1000)
                    synced.remove(k)
                }
                // Di-like di HP lain.
                var missed = 0
                for (f in cloud) {
                    if (f.name.isEmpty()) continue
                    val k = key(f.name, f.artist)
                    if (removed.has(k) && f.created <= removed.getLong(k)) {
                        score(f.msid, 0, token)
                        continue
                    }
                    removed.remove(k)
                    if (k !in liked) {
                        val track = resolve(app, client, local, f.name, f.artist, history[k])
                        if (track == null) { missed++; continue }
                        client.setTrackFavorite(track, true, store)
                    }
                    synced.put(k, f.msid)
                }
                // Liked di HP ini yang belum ada di cloud.
                val cloudKeys = cloud.map { key(it.name, it.artist) }.toSet()
                for ((k, track) in liked) {
                    if (k in cloudKeys || synced.has(k) || removed.has(k)) continue
                    val id = msid(item("love", track), token)
                    score(id, 1, token)
                    synced.put(k, id)
                    save(app, SYNCED, synced)
                }
                save(app, SYNCED, synced)
                save(app, REMOVED, removed)

                // Most played: poin = yang terbesar antara HP ini dan jumlah listen di cloud.
                val known = MostPlayed.top(app, Int.MAX_VALUE).associateBy { t -> SongDb.dress(app, t).let { key(it.name, it.artist) } }
                for ((k, p) in history) {
                    val track = known[k] ?: resolve(app, client, local, p.name, p.artist, p) ?: continue
                    MostPlayed.raise(app, track, p.count)
                }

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
