package com.shashwat.stopify.data

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Menulis judul, artis, album, dan cover ke file m4a, supaya terbaca di pemutar mana pun. */
object Mp4Tags {
    private class Box(val type: String, val start: Long, val size: Long)

    /** false = bentuk file tidak dikenali; [file] dibiarkan apa adanya. */
    fun write(file: File, title: String, artist: String, album: String, cover: ByteArray?): Boolean {
        val out = File(file.path + ".tag")
        try {
            RandomAccessFile(file, "r").use { input ->
                val boxes = topBoxes(input) ?: return false
                val moov = boxes.singleOrNull { it.type == "moov" } ?: return false
                if (moov.size > 8_000_000L) return false
                val old = ByteArray(moov.size.toInt())
                input.seek(moov.start)
                input.readFully(old)

                val body = ByteArrayOutputStream()
                var at = 8
                while (at + 8 <= old.size) {
                    val size = ByteBuffer.wrap(old, at, 4).int
                    if (size < 8 || size > old.size - at) return false
                    if (String(old, at + 4, 4, Charsets.ISO_8859_1) != "udta") body.write(old, at, size)
                    at += size
                }
                body.write(udta(title, artist, album, cover))
                val new = box("moov", body.toByteArray())
                // Data yang berada di belakang moov bergeser, jadi alamatnya ikut digeser.
                shift(new, 8, new.size, moov.start + moov.size, (new.size - old.size).toLong())

                out.outputStream().buffered().use { output ->
                    for (b in boxes) {
                        when (b.type) {
                            "moov" -> output.write(new)
                            "mfra" -> Unit // indeks opsional berisi alamat lama
                            else -> copy(input, b, output)
                        }
                    }
                }
            }
            return out.renameTo(file)
        } catch (e: Exception) {
            return false
        } finally {
            out.delete()
        }
    }

    private fun topBoxes(input: RandomAccessFile): List<Box>? {
        val list = mutableListOf<Box>()
        var at = 0L
        val length = input.length()
        while (at < length) {
            if (length - at < 8) return null
            input.seek(at)
            var size = input.readInt().toLong() and 0xffffffffL
            val name = ByteArray(4).also { input.readFully(it) }
            if (size == 1L) size = input.readLong() else if (size == 0L) size = length - at
            if (size < 8 || size > length - at) return null
            list += Box(String(name, Charsets.ISO_8859_1), at, size)
            at += size
        }
        return if (list.firstOrNull()?.type == "ftyp") list else null
    }

    private fun copy(input: RandomAccessFile, box: Box, output: java.io.OutputStream) {
        input.seek(box.start)
        val buffer = ByteArray(64 * 1024)
        var left = box.size
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (n <= 0) throw java.io.EOFException()
            output.write(buffer, 0, n)
            left -= n
        }
    }

    private fun shift(data: ByteArray, from: Int, to: Int, after: Long, delta: Long) {
        val buf = ByteBuffer.wrap(data)
        var at = from
        while (at + 8 <= to) {
            val size = buf.getInt(at)
            if (size < 8 || size > to - at) return
            when (val type = String(data, at + 4, 4, Charsets.ISO_8859_1)) {
                "trak", "mdia", "minf", "stbl" -> shift(data, at + 8, at + size, after, delta)
                "stco", "co64" -> {
                    val wide = type == "co64"
                    repeat(buf.getInt(at + 12)) { i ->
                        val p = at + 16 + i * if (wide) 8 else 4
                        val offset = if (wide) buf.getLong(p) else buf.getInt(p).toLong() and 0xffffffffL
                        if (offset >= after) {
                            if (wide) buf.putLong(p, offset + delta) else buf.putInt(p, (offset + delta).toInt())
                        }
                    }
                }
            }
            at += size
        }
    }

    private fun box(type: String, body: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(body.size + 8)
            write(type.toByteArray(Charsets.ISO_8859_1))
            write(body)
        }
        return bytes.toByteArray()
    }

    /** [kind]: 1 = teks, 13 = JPEG, 14 = PNG. */
    private fun item(type: String, kind: Int, value: ByteArray) =
        box(type, box("data", ByteBuffer.allocate(8 + value.size).putInt(kind).putInt(0).put(value).array()))

    private fun udta(title: String, artist: String, album: String, cover: ByteArray?): ByteArray {
        val list = ByteArrayOutputStream()
        fun text(type: String, value: String) {
            if (value.isNotBlank()) list.write(item(type, 1, value.toByteArray()))
        }
        text("\u00a9nam", title)
        text("\u00a9ART", artist)
        text("\u00a9alb", album)
        if (cover != null && cover.size > 4) {
            list.write(item("covr", if (cover[0] == 0x89.toByte()) 14 else 13, cover))
        }
        val handler = ByteBuffer.allocate(25).putInt(0).putInt(0)
            .put("mdirappl".toByteArray()).array()
        return box("udta", box("meta", ByteArray(4) + box("hdlr", handler) + box("ilst", list.toByteArray())))
    }
}
