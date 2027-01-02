package com.shashwat.stopify.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Pilihan video klip manual: cari di YouTube (tanpa video lirik) lalu ingat pilihannya per lagu. */
object VideoPick {
    data class Clip(val id: String, val title: String, val channel: String, val score: Int, val seconds: Int) {
        val thumbnail get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    }

    private const val UNKNOWN = "Artis tidak dikenal"
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val NOISE = Regex(
        """\(.*?\)|\[.*?]|\{.*?\}|\.(mp3|m4a|flac|wav|ogg|aac|opus)\b|\b\d{2,3}\s?kbps\b|\bwww\.\S+|\b\S+\.(com|net|org|id)\b|\bofficial\s+(music\s+video|video|audio|mv)\b|\b(lyrics?|lirik|mp3)\b""",
        RegexOption.IGNORE_CASE
    )
    private val BANNED = listOf(
        "lyric", "lyrics", "lirik", "karaoke", "cover", "instrumental", "reaction", "chord", "kunci gitar",
        "tutorial", "remix", "nightcore", "slowed", "reverb", "sped up", "live"
    )
    private val CLIP_WORDS = listOf("official music video", "official video", "video clip", "video klip", "official mv", "music video")

    /** "judika-yang_tersakiti.mp3" menjadi "judika yang tersakiti". */
    fun clean(text: String): String {
        val spaced = text.replace('_', ' ')
        return spaced.replace(NOISE, " ")
            .replace(Regex("""^\s*\d{1,3}\s*[.\-]\s+"""), "")
            .replace(Regex("""[\-|~+]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifEmpty { spaced.trim() }
    }

    /** Buang embel-embel versi: "Tamu Undangan - Hiphop Dangdut Version" jadi "Tamu Undangan". */
    private val VERSION_TAIL = Regex(
        """\s*(-\s*)?\b((hip\s?hop|dangdut|koplo|akustik|acoustic)\s+)+(version|versi)\b.*$|\s+-\s+[^-]*\b(version|versi|remaster(ed)?)\b.*$""",
        RegexOption.IGNORE_CASE
    )

    private fun core(name: String) = clean(name.replace(VERSION_TAIL, "").ifBlank { name })

    private fun artistOf(track: SpotifyTrack) = if (track.artist == UNKNOWN) "" else clean(track.artist)

    private fun key(track: SpotifyTrack) = YtMatcher.normalize("${artistOf(track)} ${clean(track.name)}")

    private fun prefs(context: Context) = context.getSharedPreferences("video_pick", Context.MODE_PRIVATE)

    fun saved(context: Context, track: SpotifyTrack): String? = prefs(context).getString("pick:" + key(track), null)

    /** Link yang sudah terbukti benar (ditonton lebih dari separuh): dipakai lagi tanpa membuka AI Mode. */
    fun proven(context: Context, track: SpotifyTrack): String? =
        prefs(context).getString("valid:" + key(track), null) ?: SongDb.video(context, track)

    fun prove(context: Context, track: SpotifyTrack, videoId: String) {
        prefs(context).edit().putString("valid:" + key(track), videoId).apply()
    }

    fun save(context: Context, track: SpotifyTrack, videoId: String) {
        prefs(context).edit().putString("pick:" + key(track), videoId).remove("valid:" + key(track)).apply()
        setLast(context, track, videoId)
    }

    /** Hapus pilihan manual: kembali ke video otomatis. */
    fun clear(context: Context, track: SpotifyTrack) {
        prefs(context).edit().remove("pick:" + key(track)).remove("last:" + key(track)).remove("valid:" + key(track)).apply()
    }

    /** Link dari AI Mode untuk lagu ini, urutannya persis dari AI. */
    fun setAi(context: Context, track: SpotifyTrack, ids: List<String>) {
        prefs(context).edit().putString("ai:" + track.uri, ids.joinToString(",")).apply()
    }

    fun ai(context: Context, track: SpotifyTrack): List<String> =
        prefs(context).getString("ai:" + track.uri, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    /** Link karaoke dari AI Mode, disimpan supaya tidak ditanyakan lagi. */
    fun setKaraoke(context: Context, track: SpotifyTrack, ids: List<String>) {
        prefs(context).edit().putString("karaoke:" + track.uri, ids.joinToString(",")).apply()
    }

    fun karaoke(context: Context, track: SpotifyTrack): List<String> =
        prefs(context).getString("karaoke:" + track.uri, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    /** Video terakhir yang dipakai untuk lagu ini (diputar atau dipilih), dipakai juga untuk unduhan. */
    fun lastUsed(context: Context, track: SpotifyTrack): String? =
        prefs(context).getString("last:" + key(track), null) ?: saved(context, track)

    fun setLast(context: Context, track: SpotifyTrack, videoId: String) {
        prefs(context).edit().putString("last:" + key(track), videoId).apply()
    }

    /**
     * Sampai 9 video yang judulnya memuat judul lagu. Yang "official" (dan artisnya cocok) di depan,
     * sisanya tetap ditampilkan. [track] sebaiknya sudah memakai judul / artis dari database.
     */
    suspend fun search(track: SpotifyTrack): List<Clip> = withContext(Dispatchers.IO) {
        val name = core(track.name)
        val artist = artistOf(track)
        val base = if (artist.isEmpty() || YtMatcher.normalize(name).contains(YtMatcher.normalize(artist))) name
        else "$artist $name"
        var failure: Exception? = null
        val found = listOf("$base official music video", "$base official", base, "$name official", name)
            .distinct().flatMap { query ->
                try {
                    request(query, name, artist)
                } catch (e: Exception) {
                    failure = e
                    emptyList()
                }
            }
        if (found.isEmpty()) failure?.let { throw it }
        val length = (track.durationMs / 1000).toInt()
        fun near(clip: Clip): Int {
            if (length <= 0) return 0
            val gap = kotlin.math.abs(clip.seconds - length)
            return if (gap <= 3) 40 else if (gap <= 10) 25 else if (gap <= 30) 10 else 0
        }
        val who = YtMatcher.normalize(artist)
        fun rank(clip: Clip): Int {
            val title = " ${YtMatcher.normalize(clip.title)} "
            val official = title.contains(" official ") || CLIP_WORDS.any { title.contains(" $it ") }
            val sameArtist = who.isNotEmpty() && YtMatcher.normalize("${clip.title} ${clip.channel}").contains(who)
            return (if (official) 2 else 0) + (if (sameArtist) 1 else 0)
        }
        found.distinctBy { it.id }
            .sortedWith(compareByDescending<Clip> { rank(it) }.thenByDescending { it.score + near(it) })
            .take(9)
    }

    /** Video yang judulnya sama dengan [title] (judul kartu link dari AI Mode). */
    suspend fun byTitle(title: String): String? = withContext(Dispatchers.IO) {
        val want = YtMatcher.normalize(title.removeSuffix("YouTube"))
        request(title, title, "", strict = false).firstOrNull {
            val found = YtMatcher.normalize(it.title)
            found.isNotBlank() && (found.contains(want) || want.contains(found))
        }?.id
    }

    /** Video official untuk diputar otomatis: judulnya cocok, bertanda official, dan artisnya sama. */
    suspend fun official(track: SpotifyTrack): String? {
        val who = YtMatcher.normalize(artistOf(track))
        return search(track).firstOrNull { clip ->
            val title = " ${YtMatcher.normalize(clip.title)} "
            (title.contains(" official ") || CLIP_WORDS.any { title.contains(" $it ") }) &&
                (who.isEmpty() || YtMatcher.normalize("${clip.title} ${clip.channel}").contains(who))
        }?.id
    }

    /** Hasil untuk pilihan suara: tidak harus video resmi, urut dari durasi yang paling dekat. */
    suspend fun searchAudio(track: SpotifyTrack): List<Clip> = withContext(Dispatchers.IO) {
        val name = clean(track.name)
        val artist = artistOf(track)
        val length = (track.durationMs / 1000).toInt()
        request("$artist $name".trim(), name, artist, strict = false)
            .distinctBy { it.id }
            .sortedBy { if (length <= 0) 0 else kotlin.math.abs(it.seconds - length) / 10 }
    }

    private fun request(query: String, name: String, artist: String, strict: Boolean = true): List<Clip> {
        val client = JSONObject().put("clientName", "WEB").put("clientVersion", "2.20240101.00.00")
            .put("hl", "id").put("gl", "ID")
        // params: hanya hasil berjenis video
        val body = JSONObject().put("context", JSONObject().put("client", client))
            .put("query", query).put("params", "EgIQAQ%3D%3D")
        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("User-Agent", SpotifyWebClient.USER_AGENT)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw Exception("YouTube HTTP ${response.code}")
            val out = mutableListOf<Clip>()
            walk(JSONObject(response.body?.string().orEmpty())) { video -> clip(video, name, artist, strict)?.let(out::add) }
            out
        }
    }

    private fun walk(node: Any?, found: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> node.keys().forEach { key ->
                val child = node.opt(key)
                if (key == "videoRenderer" && child is JSONObject) found(child) else walk(child, found)
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), found)
        }
    }

    private fun text(video: JSONObject, key: String): String {
        val node = video.optJSONObject(key) ?: return ""
        val runs = node.optJSONArray("runs") ?: return node.optString("simpleText")
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun clip(video: JSONObject, name: String, artist: String, strict: Boolean): Clip? {
        val id = video.optString("videoId").ifEmpty { return null }
        val title = text(video, "title")
        val channel = text(video, "ownerText")
        val seconds = text(video, "lengthText").split(":", ".").fold(0) { total, part -> total * 60 + (part.toIntOrNull() ?: 0) }
        if (seconds !in 60..720) return null

        val t = " ${YtMatcher.normalize(title)} "
        val original = " ${YtMatcher.normalize(name)} "
        if (BANNED.any { t.contains(" $it ") && !original.contains(" $it ") }) return null

        val words = original.trim().split(" ")
        val matched = words.count { t.contains(" $it ") }
        // Judul pendek (sampai 3 kata) harus lengkap, supaya lagu lain tidak ikut muncul.
        if (strict && matched < if (words.size <= 3) words.size else (words.size * 3 + 3) / 4) return null

        val verified = video.optJSONArray("ownerBadges")?.toString()?.contains("VERIFIED") == true
        val clipWord = CLIP_WORDS.any { t.contains(" $it ") }
        val official = t.contains(" official ")
        val topic = channel.endsWith(" - Topic") // audio resmi bergambar diam

        val who = YtMatcher.normalize(artist)
        var score = matched * 40 / words.size
        if (clipWord) score += 50
        if (official) score += 20
        if (verified) score += 30
        if (who.isNotEmpty() && YtMatcher.normalize("$title $channel").contains(who)) score += 40
        if (t.contains(" official audio ") || topic) score -= 20
        return Clip(id, title, channel, score, seconds)
    }
}
