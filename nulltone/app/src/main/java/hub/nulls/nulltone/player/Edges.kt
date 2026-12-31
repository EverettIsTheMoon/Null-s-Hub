package hub.nulls.nulltone.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Leaves out the silence recorded at the very start and end of a song, which is often a second or two, so
 * the next one follows straight on. Quiet stretches inside a song are played as they are.
 *
 * Near the end, anything silent is held back until there's sound again. If the song finishes first, it's dropped.
 */
@UnstableApi
class SilentEdges(sink: AudioSink) : ForwardingAudioSink(sink) {
    private class Piece(val data: ByteBuffer, val timeUs: Long)

    private var frameBytes = 0; private var rate = 0
    private var delay = 0; private var padding = 0
    private var songUs = C.TIME_UNSET; private var lengthUs = C.TIME_UNSET
    private var leading = false; private var toDrop = 0
    private var current: ByteBuffer? = null
    /** Ready to be played, in order. */
    private val ready = ArrayDeque<Piece>()
    /** Silent so far, and close to the end. */
    private val quiet = ArrayDeque<Piece>()
    /** The latest samples of a song with padding, kept until it's clear they aren't the padding. */
    private var last = ByteArray(0)

    /** Where in its song the next buffer sits, and how long that song is, if known. */
    fun place(songUs: Long, lengthUs: Long) { this.songUs = songUs; this.lengthUs = lengthUs }

    override fun configure(config: AudioSink.AudioSinkConfig) {
        forget()
        val f = config.format
        frameBytes = if (f.sampleMimeType == "audio/raw" && f.pcmEncoding == C.ENCODING_PCM_16BIT && f.channelCount > 0) f.channelCount * 2 else 0
        rate = f.sampleRate
        if (frameBytes == 0) return super.configure(config)
        // The player cuts padding by counting samples, which goes wrong once silence is gone. So that's done here too.
        delay = maxOf(f.encoderDelay, 0); padding = maxOf(f.encoderPadding, 0)
        if (delay == 0 && padding == 0) return super.configure(config)
        super.configure(AudioSink.AudioSinkConfig.Builder(f.buildUpon().setEncoderDelay(0).setEncoderPadding(0).build())
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride).setOutputChannelMapping(config.outputChannelMapping)
            .setTimeline(config.timeline).setMediaPeriodId(config.mediaPeriodId).build())
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (frameBytes == 0 || songUs == C.TIME_UNSET) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        // A buffer comes back until all of it has been taken, but is only looked at once.
        if (buffer !== current) { current = buffer; sort(buffer, presentationTimeUs) }
        while (ready.isNotEmpty()) { if (!super.handleBuffer(ready.first().data, ready.first().timeUs, 1)) return false; ready.removeFirst() }
        buffer.position(buffer.limit()); current = null
        return true
    }

    private fun sort(buffer: ByteBuffer, atUs: Long) {
        if (songUs < 1_000) { leading = true; toDrop = delay * frameBytes; last = ByteArray(0) }
        var b = buffer.duplicate().order(ByteOrder.nativeOrder()); var timeUs = atUs
        fun skip(bytes: Int) { b.position(b.position() + bytes); timeUs += lasts(bytes) }

        if (toDrop > 0) { val n = minOf(toDrop, b.remaining()); toDrop -= n; skip(n) }
        if (padding > 0) {
            val all = ByteBuffer.allocateDirect(last.size + b.remaining()).order(ByteOrder.nativeOrder())
            timeUs -= lasts(last.size); all.put(last).put(b).flip()
            val out = maxOf(all.remaining() - padding * frameBytes, 0)
            last = ByteArray(all.remaining() - out).also { all.duplicate().apply { position(out) }.get(it) }
            all.limit(out); b = all
        }
        if (!b.hasRemaining()) return
        if (leading && lengthUs != C.TIME_UNSET) {
            val sound = firstSound(b)
            if (sound < 0 && songUs < LEAD_US) return
            leading = false
            if (sound > 0) skip(sound - b.position())
        }
        val end = if (lengthUs != C.TIME_UNSET && songUs >= lengthUs - TAIL_US) lastSound(b) else b.limit()
        if (end > b.position()) { ready += quiet; quiet.clear(); ready += Piece(part(b, b.position(), end), timeUs) }
        // This has to outlive the buffer it came in.
        if (end < b.limit()) quiet += Piece(ByteBuffer.allocateDirect(b.limit() - end).order(ByteOrder.nativeOrder()).apply { put(part(b, end, b.limit())); flip() }, timeUs + lasts(end - b.position()))
    }

    private fun lasts(bytes: Int) = bytes / frameBytes * 1_000_000L / rate
    private fun part(b: ByteBuffer, from: Int, to: Int): ByteBuffer = b.duplicate().order(ByteOrder.nativeOrder()).apply { limit(to); position(from) }

    override fun handleDiscontinuity() { forget(); super.handleDiscontinuity() }
    override fun playToEndOfStream() { forget(); super.playToEndOfStream() }
    override fun flush() { forget(); super.flush() }
    override fun reset() { forget(); super.reset() }

    private fun forget() { ready.clear(); quiet.clear(); last = ByteArray(0); current = null; leading = false; toDrop = 0 }

    private fun firstSound(b: ByteBuffer): Int {
        val s = b.duplicate().order(ByteOrder.nativeOrder())
        for (i in b.position()..b.limit() - 2 step 2) if (abs(s.getShort(i).toInt()) > SILENT) return i - (i - b.position()) % frameBytes
        return -1
    }

    /** Just past the last frame with sound in it, or the buffer's position when it has none. */
    private fun lastSound(b: ByteBuffer): Int {
        val s = b.duplicate().order(ByteOrder.nativeOrder())
        var i = b.limit() - 2
        while (i >= b.position()) { if (abs(s.getShort(i).toInt()) > SILENT) return i - (i - b.position()) % frameBytes + frameBytes; i -= 2 }
        return b.position()
    }

    private companion object {
        /** About -56 dB: below what can be heard over music. */
        const val SILENT = 50
        const val LEAD_US = 5_000_000L; const val TAIL_US = 10_000_000L
    }
}
