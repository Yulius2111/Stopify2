package com.shashwat.stopify.ui.player

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.shashwat.stopify.data.SpotifyTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Pencarian link lewat AI Mode untuk Download YT, bisa diminta dari mana saja. Satu lagu per satu. */
internal object AiLinks {
    class Request(val song: SpotifyTrack) {
        val answer = CompletableDeferred<String?>()
    }

    var current by mutableStateOf<Request?>(null)
        private set
    /** Layar aplikasi yang menjalankan pencariannya; 0 = aplikasi tidak tampil, pakai pencarian biasa. */
    var hosts = 0
    private val turn = Mutex()
    private val found = HashMap<String, String>()

    /** Id video, atau null kalau AI Mode tidak bisa dipakai / tidak ketemu. */
    suspend fun find(song: SpotifyTrack): String? = withContext(Dispatchers.Main) {
        found[song.id] ?: turn.withLock {
            if (hosts == 0) return@withLock null
            val request = Request(song)
            current = request
            try {
                // Batas waktu: kalau aplikasi di latar belakang, unduhan tidak menunggu selamanya.
                kotlinx.coroutines.withTimeoutOrNull(90_000L) { request.answer.await() }?.also { found[song.id] = it }
            } finally {
                if (current === request) current = null
            }
        }
    }
}

/** Dipasang sekali di layar utama: tempat WebView AI Mode yang tersembunyi berjalan. */
@Composable
internal fun AiLinkHost() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        AiLinks.hosts++
        onDispose {
            AiLinks.hosts--
            AiLinks.current?.answer?.complete(null)
        }
    }
    val request = AiLinks.current ?: return
    key(request) {
        var peek by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            Toast.makeText(context, "Mencari link lewat AI Mode…", Toast.LENGTH_SHORT).show()
        }
        AiVideoSeek(
            request.song, peek = peek, onPeek = { peek = it },
            onDismissPeek = { request.answer.complete(null) }, // captcha ditutup: pakai pencarian biasa
            onDone = { request.answer.complete(it) }
        )
    }
}
