package com.shashwat.stopify.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Tombol "Acak" di Queue: satu sumber saja (lokal, Spotify, atau YouTube), tersebar ke semua album. */
object RandomMix {
    private enum class Source { LOCAL, SPOTIFY, YOUTUBE }

    private val spotify = LinkedHashMap<String, SpotifyTrack>()
    private val youtube = LinkedHashMap<String, SpotifyTrack>()
    private val opened = HashSet<String>() // album / playlist yang sudah diambil isinya
    private val seen = HashSet<String>() // lagu yang sudah pernah keluar dari Acak

    suspend fun pick(
        context: Context, client: SpotifyWebClient, prefs: SharedPreferences?,
        current: SpotifyTrack?, history: List<SpotifyTrack>
    ): List<SpotifyTrack> {
        val source = when {
            current == null || Offline.active || LocalMusic.isLocal(current.uri) -> Source.LOCAL
            current.uri.startsWith("youtube:") -> Source.YOUTUBE
            else -> Source.SPOTIFY
        }
        val known = history + MostPlayed.top(context) + Liked.songs(context) + listOfNotNull(current)
        val pool = when (source) {
            Source.LOCAL -> LocalMusic.cached.ifEmpty {
                runCatching { LocalMusic.load(context) }.getOrDefault(emptyList())
            } + StopifyDownloadManager.getInstance(context).downloadedTracks.value
                .filter { Offline.hasFile(context, it) }
            Source.SPOTIFY -> {
                loadSpotify(client, prefs)
                (spotify.values + known).filter { it.uri.startsWith("spotify:track:") }
            }
            Source.YOUTUBE -> {
                loadYouTube(prefs, current)
                (youtube.values + known).filter { it.uri.startsWith("youtube:") }
            }
        }
        fun key(t: SpotifyTrack) = Liked.key(context, t) ?: t.uri
        val currentKey = current?.let { key(it) }
        val all = pool.filter { it.isPlayable }.distinctBy { key(it) }.filter { key(it) != currentKey }
        // Yang belum pernah keluar didahulukan; kalau habis, mulai putaran baru.
        var fresh = all.filter { key(it) !in seen }
        if (fresh.size < 20) {
            all.forEach { seen.remove(key(it)) }
            fresh = fresh + (all - fresh.toSet()).shuffled()
        }
        val result = spread(fresh, current)
        result.forEach { seen.add(key(it)) }
        return result
    }

    /** Bergiliran satu lagu per album, lalu artis yang sama tidak dibuat berurutan. */
    private fun spread(list: List<SpotifyTrack>, current: SpotifyTrack?): List<SpotifyTrack> {
        val albums = list.groupBy { it.album.ifBlank { it.artist }.lowercase() }
            .values.map { it.shuffled().toMutableList() }.shuffled()
        val picked = mutableListOf<SpotifyTrack>()
        var round = albums
        while (picked.size < 40 && round.isNotEmpty()) {
            round.forEach { picked.add(it.removeAt(0)) }
            round = round.filter { it.isNotEmpty() }.shuffled()
        }
        val out = mutableListOf<SpotifyTrack>()
        var last = current?.artist
        while (out.size < 20 && picked.isNotEmpty()) {
            val at = picked.indexOfFirst { !it.artist.equals(last, ignoreCase = true) }.coerceAtLeast(0)
            val next = picked.removeAt(at)
            out.add(next)
            last = next.artist
        }
        return out
    }

    /** Tiap ketukan membuka beberapa album / playlist lain, sampai seluruh pustaka kebagian. */
    private suspend fun loadSpotify(client: SpotifyWebClient, prefs: SharedPreferences?) {
        val online = withTimeoutOrNull(10_000L) {
            client.fetchFullLibrary(prefs).getOrNull()?.takeIf { it.isNotEmpty() }
                ?: client.fetchUserPlaylists(prefs).getOrNull()
        }.orEmpty()
        val library = (if (prefs != null) PlaylistStore.merge(prefs, online) else online)
            .filter { !it.isFolder && it.uri.startsWith("spotify:") }
        var waiting = library.filter { it.uri !in opened }
        if (waiting.isEmpty()) {
            opened.clear()
            waiting = library
        }
        val gate = Semaphore(4)
        val loaded = coroutineScope {
            waiting.shuffled().take(12).map { item ->
                async {
                    gate.withPermit {
                        item.uri to withTimeoutOrNull(8_000L) {
                            if (item.uri.contains(":album:")) client.fetchAlbumDetails(item.uri).getOrNull()?.tracks
                            else client.fetchPlaylistDetails(item.uri, prefs).getOrNull()?.tracks
                        }
                    }
                }
            }.awaitAll()
        }
        loaded.forEach { (uri, tracks) ->
            if (!tracks.isNullOrEmpty()) {
                opened.add(uri)
                tracks.forEach { spotify[it.uri] = it }
            }
        }
        if (spotify.isEmpty()) withTimeoutOrNull(8_000L) { client.fetchLikedSongs(prefs).getOrNull() }
            ?.forEach { spotify[it.uri] = it }
    }

    /** Playlist YouTube yang tersimpan; kalau isinya masih sedikit, ditambah radio YouTube. */
    private suspend fun loadYouTube(prefs: SharedPreferences?, current: SpotifyTrack?) {
        val saved = prefs?.let { PlaylistStore.saved(it) }.orEmpty()
            .filter { it.uri.startsWith("youtube:playlist:") }
        var waiting = saved.filter { it.uri !in opened }
        if (waiting.isEmpty()) {
            opened.removeAll { it.startsWith("youtube:") }
            waiting = saved
        }
        for (item in waiting.shuffled().take(4)) {
            val id = item.uri.substringAfterLast(':')
            if (read("https://www.youtube.com/playlist?list=$id", item.name, pages = 3)) opened.add(item.uri)
        }
        if (youtube.size < 40 && current != null) {
            val id = current.uri.substringAfterLast(':')
            read("https://www.youtube.com/watch?v=$id&list=RD$id", "", pages = 2)
        }
    }

    private suspend fun read(url: String, album: String, pages: Int): Boolean = withTimeoutOrNull(12_000L) {
        runCatching {
            runInterruptible(Dispatchers.IO) {
                YtAudio.ready()
                val info = PlaylistInfo.getInfo(url)
                add(info.relatedItems, album)
                var page = info.nextPage
                var left = pages - 1
                while (left-- > 0 && page != null) {
                    val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, page)
                    add(more.items, album)
                    page = more.nextPage
                }
            }
        }.isSuccess
    } == true

    private fun add(items: List<StreamInfoItem>, album: String) {
        val found = items.mapNotNull { item ->
            val id = item.url.substringAfter("v=", "").substringBefore('&')
            if (id.isEmpty()) null else SpotifyTrack(
                id = "yt_$id", uri = "youtube:track:$id", name = item.name,
                artist = item.uploaderName.orEmpty().removeSuffix(" - Topic"), album = album,
                coverUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
                durationMs = item.duration.coerceAtLeast(0L) * 1000L
            )
        }
        synchronized(youtube) { found.forEach { youtube[it.uri] = it } }
    }
}
