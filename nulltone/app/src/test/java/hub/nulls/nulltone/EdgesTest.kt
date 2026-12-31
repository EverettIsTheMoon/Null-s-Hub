package hub.nulls.nulltone

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import hub.nulls.nulltone.player.SilentEdges
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
class EdgesTest {
    private val played = ArrayList<Int>(); private val times = ArrayList<Long>(); private var calls = 0; private var asked: Format? = null
    /** Takes a buffer only on every third try, the way a full speaker buffer does. */
    private val speaker = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, m, a ->
        when (m.name) {
            "handleBuffer" -> if (++calls % 3 != 0) false else true.also { val b = a[0] as ByteBuffer; times += a[1] as Long; while (b.hasRemaining()) { played += b.short.toInt(); b.short } }
            "configure" -> { asked = (a[0] as AudioSink.AudioSinkConfig).format; null }
            else -> null
        }
    } as AudioSink
    private val sink = SilentEdges(speaker)

    private fun configure(delay: Int = 0, padding: Int = 0) = sink.configure(AudioSink.AudioSinkConfig.Builder(Format.Builder().setSampleMimeType("audio/raw")
        .setPcmEncoding(C.ENCODING_PCM_16BIT).setChannelCount(2).setSampleRate(1000).setEncoderDelay(delay).setEncoderPadding(padding).build()).build())

    /** At 1000 samples a second a sample is a millisecond, so times are easy to read. */
    private fun play(song: List<Int>, offset: Long = 0, known: Boolean = true, from: Int = 0) {
        sink.handleDiscontinuity()
        song.withIndex().drop(from).chunked(700).forEach { part ->
            val b = ByteBuffer.allocateDirect(part.size * 4).order(ByteOrder.nativeOrder()); part.forEach { b.putShort(it.value.toShort()).putShort(it.value.toShort()) }; b.flip()
            val at = part[0].index * 1000L; sink.place(at, if (known) song.size * 1000L else C.TIME_UNSET)
            var tries = 0; while (!sink.handleBuffer(b, at + offset, 1)) assertTrue(++tries < 100)
            assertFalse(b.hasRemaining())
        }
    }
    private fun tone(n: Int, base: Int = 1000) = List(n) { base + it % 500 }
    private fun hush(n: Int) = List(n) { it % 30 }

    @Test fun leavesOutSilenceAtTheEdgesOnly() {
        configure(); val a = tone(9000) + hush(1500) + tone(9000) + hush(2500) + tone(900) + hush(1950); val b = tone(12_345, 3000)
        play(hush(1230) + a); play(b, offset = 90_000_000); sink.playToEndOfStream()
        assertEquals(a.dropLast(1950) + b, played); assertEquals(1_230_000L, times.first()); assertTrue(90_000_000L in times)
    }

    @Test fun cutsPaddingAsWell() {
        configure(delay = 1100, padding = 900); assertEquals(0, asked!!.encoderDelay); assertEquals(0, asked!!.encoderPadding)
        val a = tone(20_000); val b = tone(15_000, 5000)
        play(List(1100) { 9999 } + a + List(900) { 8888 }); play(List(1100) { 9999 } + hush(800) + b + hush(777) + List(900) { 8888 }); sink.playToEndOfStream()
        assertEquals(a + b, played)
        played.clear(); play(List(1100) { 9999 } + a + List(900) { 8888 }, known = false); sink.playToEndOfStream(); assertEquals("length unknown", a, played)
    }

    @Test fun startsAnywhere() {
        configure(delay = 100); val a = tone(5000) + hush(4000) + tone(6000)
        play(a, from = 6000); assertEquals(a.drop(6000), played)
        played.clear(); sink.flush(); play(a, known = false); assertEquals(a.drop(100), played)
    }
}
