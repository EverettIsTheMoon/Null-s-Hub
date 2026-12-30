package hub.nulls.nulltone

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.*
import hub.nulls.nulltone.data.Trim
import hub.nulls.nulltone.player.Gapless
import hub.nulls.nulltone.player.Tail
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class GaplessTest {
    private class Read(val format: Format, val times: List<Long>, val data: ByteArray)

    /** Everything the player would be told about a file. */
    private fun read(bytes: ByteArray, all: ExtractorsFactory = Gapless.extractors): Read {
        var format: Format? = null; val times = mutableListOf<Long>(); val data = java.io.ByteArrayOutputStream()
        val output = object : ExtractorOutput {
            override fun track(id: Int, type: Int) = object : TrackOutput {
                override fun format(f: Format) { format = f }
                override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int { val b = ByteArray(length); val n = input.read(b, 0, length); if (n > 0) data.write(b, 0, n); if (n == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw java.io.EOFException(); return n }
                override fun sampleData(buffer: ParsableByteArray, length: Int, part: Int) { val b = ByteArray(length); buffer.readBytes(b, 0, length); data.write(b) }
                override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) { times += timeUs }
            }
            override fun endTracks() {}
            override fun seekMap(map: SeekMap) {}
        }
        fun input(from: Int): ExtractorInput { var at = from; return DefaultExtractorInput({ b, o, l -> if (at >= bytes.size) C.RESULT_END_OF_INPUT else minOf(l, bytes.size - at).also { bytes.copyInto(b, o, at, at + it); at += it } }, from.toLong(), bytes.size.toLong()) }
        val e = all.createExtractors().first { val i = input(0); try { it.sniff(i) } catch (_: java.io.EOFException) { false } }
        e.init(output); var from = input(0); val seek = PositionHolder()
        while (true) when (e.read(from, seek)) { Extractor.RESULT_SEEK -> from = input(seek.position.toInt()); Extractor.RESULT_END_OF_INPUT -> break; else -> {} }
        return Read(format!!, times, data.toByteArray())
    }

    private fun tone(name: String) = javaClass.getResource("/$name")!!.readBytes()
    private val Read.tail get() = format.metadata!!.let { m -> (0 until m.length()).firstNotNullOf { m[it] as? Tail } }

    // The tone is exactly 30,000 samples long.
    @Test fun knowsWhereAnOpusSongEnds() {
        val r = read(tone("tone.webm")); assertEquals(r.times.last(), r.tail.lastPacketUs)
        val spare = r.tail.spareNs * 48 / 1_000_000; assertEquals(30_000f, r.times.size * 960 - 312f - spare, 2f) // Milliseconds are rounded in the file.
        val f = File.createTempFile("tone", ".webm"); f.writeBytes(tone("tone.webm")); assertEquals("found from the end of the file as well", r.tail.spareNs, Trim.spareNs(f))
        f.writeBytes(tone("tone.webm").copyOf(3000)); assertEquals("cut short, so nothing is known", 0L, Trim.spareNs(f)); f.writeBytes(ByteArray(0)); assertEquals(0L, Trim.spareNs(f)); f.delete()
    }

    @Test fun marksConvertedSongs() {
        // An ordinary file, with its index at the end and then at the front. Players read the mark, and the audio stays where the index says.
        for (name in listOf("plain-end.m4a", "plain-front.m4a")) {
            val f = File.createTempFile("plain", ".m4a"); f.writeBytes(tone(name)); val before = read(f.readBytes(), DefaultExtractorsFactory())
            Trim.mark(f, 2048, 700, 28_000); val r = read(f.readBytes())
            assertEquals(name, 2048, r.format.encoderDelay); assertEquals(name, 700, r.format.encoderPadding); assertEquals(before.times.size, r.times.size)
            assertArrayEquals(name, before.data, r.data); f.delete()
        }
    }
}
