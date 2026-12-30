package hub.nulls.nulltone.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Reads and writes the notes in a file that say which samples at its ends aren't part of the song. */
object Trim {
    private val CUES = byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)

    /** How much of the last packet to ignore, for a WebM file whose final block says so. */
    fun spareNs(webm: File): Long = RandomAccessFile(webm, "r").use { f ->
        val b = ByteArray(minOf(f.length(), 8192L).toInt()); f.seek(f.length() - b.size); f.readFully(b)
        // The last block group ends where the file does, or where a list of seek points starts.
        for (i in b.indices.reversed()) {
            if (b[i].toInt() and 0xFF != 0xA0) continue
            val (size, from) = number(b, i + 1) ?: continue
            val end = from + size
            if (end != b.size.toLong() && !(end + 4 <= b.size && CUES.indices.all { b[end.toInt() + it] == CUES[it] })) continue
            var at = from; var spare = 0L; var block = false
            while (at < end) {
                val idLength = b[at].toInt().and(0xFF).countLeadingZeroBits() - 23; if (idLength > 4 || at + idLength > b.size) break
                val id = (0 until idLength).fold(0) { a, k -> (a shl 8) or (b[at + k].toInt() and 0xFF) }
                val (n, data) = number(b, at + idLength) ?: break
                if (n > end - data) break
                if (id == 0xA1) block = true
                if (id == 0x75A2 && n in 1..8) spare = (1 until n.toInt()).fold(b[data].toLong()) { a, k -> (a shl 8) or (b[data + k].toLong() and 0xFF) }
                at = data + n.toInt()
            }
            if (block && at.toLong() == end) return spare.takeIf { it in 1..120_000_000 } ?: 0
        }
        0
    }

    /** A length as Matroska writes it, and where it ends. */
    private fun number(b: ByteArray, at: Int): Pair<Long, Int>? {
        if (at >= b.size) return null
        val first = b[at].toInt() and 0xFF; val n = first.countLeadingZeroBits() - 23
        if (n > 8 || at + n > b.size) return null
        return (1 until n).fold((first and (0xFF shr n)).toLong()) { a, k -> (a shl 8) or (b[at + k].toLong() and 0xFF) } to at + n
    }

    /** Marks an .m4a the way iTunes does, which players look for: [delay] samples to skip, then [length] of song, then [padding]. Leaves a file it doesn't understand alone. */
    @Throws(IOException::class)
    fun mark(m4a: File, delay: Int, padding: Int, length: Long): Boolean = RandomAccessFile(m4a, "rw").use { f ->
        var at = 0L; var moovAt = -1L; var moovSize = 0L
        while (at + 8 <= f.length()) {
            f.seek(at); val short = f.readInt().toLong() and 0xFFFFFFFFL; val type = ByteArray(4).also(f::readFully).decodeToString()
            val size = when (short) { 0L -> f.length() - at; 1L -> f.readLong(); else -> short }
            if (size < 8 || at + size > f.length()) return false
            if (type == "moov") { if (short < 8) return false; moovAt = at; moovSize = size }
            at += size
        }
        if (moovAt < 0) return false
        val old = ByteArray(moovSize.toInt()); f.seek(moovAt); f.readFully(old)
        val note = " 00000000 %08X %08X %016X".format(java.util.Locale.ROOT, delay, padding, length) + " 00000000".repeat(8)
        val tag = box("----", box("mean", ByteArray(4) + "com.apple.iTunes".toByteArray()), box("name", ByteArray(4) + "iTunSMPB".toByteArray()), box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + note.toByteArray()))
        val meta = box("meta", ByteArray(4), box("hdlr", ByteArray(8) + "mdirappl".toByteArray() + ByteArray(9)), box("ilst", tag))
        // Only the first set of notes is read, so any that are there make way. An edit list would be used instead of them, so it goes too.
        val kept = ByteArrayOutputStream(); var i = 8; val sizes = ByteBuffer.wrap(old)
        while (i + 8 <= old.size) {
            val n = sizes.getInt(i); if (n < 8 || n > old.size - i) return false
            when (String(old, i + 4, 4, Charsets.ISO_8859_1)) {
                "udta" -> {}
                "trak" -> {
                    var k = i + 8
                    while (k + 8 <= i + n) { val m = sizes.getInt(k); if (m < 8) break; if (String(old, k + 4, 4, Charsets.ISO_8859_1) == "edts") "free".toByteArray().copyInto(old, k + 4); k += m }
                    kept.write(old, i, n)
                }
                else -> kept.write(old, i, n)
            }
            i += n
        }
        val moov = box("moov", kept.toByteArray(), box("udta", meta))
        // The audio mustn't move, or the index would point at the wrong places.
        if (moovAt + moovSize == f.length()) { f.seek(moovAt); f.write(moov) }
        else { f.seek(f.length()); f.write(moov); f.seek(moovAt + 4); f.write("free".toByteArray()) }
        true
    }

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(); out.write(ByteBuffer.allocate(4).putInt(8 + parts.sumOf { it.size }).array()); out.write(type.toByteArray()); parts.forEach(out::write)
        return out.toByteArray()
    }
}
