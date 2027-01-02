package com.shashwat.stopify.data

/** Aturan cadangan AI Mode untuk pindah ke Spotify. Tanpa Android, supaya bisa dites. */
object AiMatchRules {
    data class Answer(val title: String, val artist: String)

    fun prompt(title: String, channel: String, seconds: Long): String =
        "Tulis judul lagu dan artis dari video YouTube berikut. " +
            "Gambar terlampir (kalau ada) adalah thumbnail videonya; baca tulisan di gambar, jangan menebak dari wajah. " +
            "Balas hanya JSON: [{\"no\":1,\"title\":\"\",\"artist\":\"\"}] " +
            "Artis utama saja, tanpa feat. Untuk cover, tulis artis yang menyanyikan di video itu. " +
            "Kalau tidak yakin, artist diisi \"\".\n" +
            "1. ${title.replace('\n', ' ')}" +
            (if (channel.isNotBlank()) " | kanal: $channel" else "") +
            (if (seconds > 0) " | durasi: $seconds detik" else "")

    private val OBJECT = Regex("\\{[^{}]*\\}")
    private val ESCAPE = Regex("\\\\(u[0-9a-fA-F]{4}|.)")

    private fun field(json: String, name: String): String =
        Regex("\"$name\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(json)?.groupValues?.get(1)
            ?.replace(ESCAPE) {
                val v = it.groupValues[1]
                if (v.length == 5) v.substring(1).toInt(16).toChar().toString() else v
            }?.trim().orEmpty()

    /** Jawaban terakhir di halaman. Contoh kosong di prompt yang ikut terbaca dilewati. */
    fun parse(page: String): Answer? = OBJECT.findAll(page)
        .map { Answer(field(it.value, "title"), field(it.value, "artist")) }
        .lastOrNull { it.title.isNotEmpty() }

    private val KARAOKE = Regex("(?i)\\b(karaoke|instrumental|minus one)\\b")
    fun isKaraoke(title: String) = KARAOKE.containsMatchIn(title)

    /** Lama Spotify harus terdengar sebelum jawaban disimpan: separuh lagu, atau sisa lagunya. */
    fun listenNeededMs(durationMs: Long, startAtMs: Long): Long =
        minOf(durationMs / 2, durationMs - startAtMs - 5_000L).coerceAtLeast(15_000L)

    interface Store {
        fun get(id: String): Answer?
        fun put(id: String, answer: Answer)
        fun remove(id: String)
    }

    /** Dipakai dulu; disimpan hanya kalau tidak dikembalikan ke YouTube. */
    class Verdict(private val store: Store) {
        private val pending = HashMap<String, Answer>()
        private val rejected = HashSet<String>()

        fun saved(id: String): Answer? = store.get(id)
        fun isRejected(id: String) = id in rejected
        fun isPending(id: String) = id in pending

        fun offer(id: String, answer: Answer) { pending[id] = answer }

        /** Ganti lagu atau pindah otomatis: tidak disimpan, tidak dianggap ditolak. */
        fun drop(id: String) { pending.remove(id) }

        fun accept(id: String): Boolean {
            val answer = pending.remove(id) ?: return false
            store.put(id, answer)
            return true
        }

        /** Dikembalikan ke YouTube. Penolakan hanya diingat selama aplikasi terbuka. */
        fun reject(id: String) {
            val waiting = pending.remove(id) != null
            if (!waiting && store.get(id) == null) return
            store.remove(id)
            rejected.add(id)
        }
    }
}
