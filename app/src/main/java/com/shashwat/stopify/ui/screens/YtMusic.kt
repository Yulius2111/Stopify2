package com.shashwat.stopify.ui.screens

import androidx.compose.runtime.*
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.YtDefault

/** Sambungan YT Music ke pemutar aplikasi. */
object YtMusicLink {
    const val OWNER = "YT Music"
    var onPlay: (List<SpotifyTrack>, Int) -> Unit = { _, _ -> }
    var onPlayNext: (SpotifyTrack) -> Unit = {}
    var onAddQueue: (SpotifyTrack) -> Unit = {}
    var isLiked: (SpotifyTrack) -> Boolean = { false }
    var onLike: (SpotifyTrack) -> Unit = {}

    /** Playlist yang diminta dibuka oleh Home aplikasi. */
    var wanted by mutableStateOf<String?>(null)
    fun open(playlist: String) { wanted = playlist }

    /** Lagu dari YouTube Music memakai video itu sendiri sebagai suaranya. */
    fun videoOf(track: SpotifyTrack): YtDefault.Saved? =
        if (track.uri.startsWith("youtube:track:")) YtDefault.Saved(track.uri.substringAfterLast(':'), track.name, track.artist)
        else null
}
