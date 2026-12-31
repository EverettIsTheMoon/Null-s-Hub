package hub.nulls.nulltone.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.Timeline
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import java.nio.ByteBuffer

// Audio is stored in fixed-size packets, so a song's file is always a little longer than the song. The
// file says how much to leave out, but for the two kinds that YouTube sends the player doesn't act on
// it, which puts up to 60 ms of silence between songs that should run together. This does the trimming.

/** What to leave off the end of an Opus song. Only known once its last packet has been read, which is well before it's played. */
class Tail : Metadata.Entry {
    @Volatile var lastPacketUs = C.TIME_UNSET
    @Volatile var spareNs = 0L
    override fun toString() = "Tail($lastPacketUs, $spareNs)"
}

/** Samples to leave off the start and end of an AAC song. */
data class Edges(val start: Int, val end: Int)

@UnstableApi
object Gapless {
    val extractors = ExtractorsFactory {
        DefaultExtractorsFactory().createExtractors().map {
            when (it) {
                is MatroskaExtractor -> WebmSong()
                is FragmentedMp4Extractor -> Mp4Song(it)
                else -> it
            }
        }.toTypedArray()
    }

    /**
     * Reads the edit list at the front of a YouTube AAC file: how many samples to skip, and how many are
     * real. [head] is the start of the file. Null when there's nothing to trim, or it's laid out in some other way.
     */
    fun edges(head: ByteArray): Edges? {
        val b = ByteBuffer.wrap(head)
        fun box(from: Int, to: Int, type: String): IntRange? {
            var i = from
            while (i + 8 <= to) {
                val size = b.getInt(i); if (size < 8) return null
                if (String(head, i + 4, 4, Charsets.ISO_8859_1) == type) return if (i + size <= head.size) i + 8..<i + size else null
                if (size > to - i) return null
                i += size
            }
            return null
        }
        fun inside(r: IntRange?, type: String) = r?.let { box(it.first, it.last + 1, type) }
        val moov = box(0, head.size, "moov") ?: return null
        val trak = inside(moov, "trak") ?: return null
        val list = inside(inside(trak, "edts"), "elst") ?: return null
        val media = inside(inside(trak, "mdia"), "mdhd") ?: return null
        val movie = inside(moov, "mvhd") ?: return null
        // Version 0 everywhere, with a single edit, is what YouTube writes.
        if (head[list.first].toInt() != 0 || head[media.first].toInt() != 0 || head[movie.first].toInt() != 0 || b.getInt(list.first + 4) != 1) return null
        val rate = b.getInt(media.first + 12); if (rate <= 0 || rate != b.getInt(movie.first + 12)) return null
        val length = b.getInt(list.first + 8); val start = b.getInt(list.first + 12)
        if (length <= 0 || start !in 0..8192) return null
        return Edges(start, ((FRAME - (length.toLong() + start) % FRAME) % FRAME).toInt())
    }

    private const val FRAME = 1024L
}

/** Passes everything through, letting a subclass change the song's format and see each packet's time. */
@UnstableApi
private abstract class Watched(private val inner: TrackOutput) : TrackOutput by inner {
    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) { inner.sampleMetadata(moved(timeUs), flags, size, offset, cryptoData) }
    // Java defaults aren't forwarded by delegation.
    override fun durationUs(durationUs: Long) = inner.durationUs(durationUs)
    override fun sampleData(data: androidx.media3.common.DataReader, length: Int, allowEndOfInput: Boolean) = inner.sampleData(data, length, allowEndOfInput)
    override fun sampleData(data: ParsableByteArray, length: Int) = inner.sampleData(data, length)
    override fun format(format: Format) = inner.format(change(format))
    abstract fun change(format: Format): Format
    abstract fun moved(timeUs: Long): Long
}

@UnstableApi
private class WebmSong private constructor(private val inner: Reader) : Extractor by inner {
    constructor() : this(Reader())
    private class Reader : MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, FLAG_EMIT_RAW_SUBTITLE_DATA) {
        val tail = Tail(); var packetUs = C.TIME_UNSET; private var spare = 0L
        override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) { if (id == BLOCK_GROUP) spare = 0; super.startMasterElement(id, contentPosition, contentSize) }
        override fun integerElement(id: Int, value: Long) { if (id == DISCARD) spare = value; super.integerElement(id, value) }
        override fun endMasterElement(id: Int) {
            super.endMasterElement(id)
            if (id == BLOCK_GROUP && spare > 0) { tail.spareNs = spare; tail.lastPacketUs = packetUs }
        }
    }
    override fun getUnderlyingImplementation(): Extractor = inner
    override fun getSniffFailureDetails() = inner.sniffFailureDetails
    override fun init(output: ExtractorOutput) = inner.init(object : ForwardingExtractorOutput(output) {
        override fun track(id: Int, type: Int): TrackOutput = super.track(id, type).let { if (type != C.TRACK_TYPE_AUDIO) it else object : Watched(it) {
            override fun change(format: Format) = if (format.sampleMimeType != "audio/opus") format else
                format.buildUpon().setMetadata(format.metadata?.copyWithAppendedEntries(inner.tail) ?: Metadata(inner.tail)).build()
            override fun moved(timeUs: Long) = timeUs.also { inner.packetUs = it }
        } }
    })
    private companion object { const val BLOCK_GROUP = 0xA0; const val DISCARD = 0x75A2 }
}

@UnstableApi
private class Mp4Song(private val inner: Extractor) : Extractor by inner {
    private var edges: Edges? = null; private var looked = false
    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
    override fun getSniffFailureDetails() = inner.sniffFailureDetails
    override fun init(output: ExtractorOutput) = inner.init(object : ForwardingExtractorOutput(output) {
        override fun track(id: Int, type: Int): TrackOutput = super.track(id, type).let { if (type != C.TRACK_TYPE_AUDIO) it else object : Watched(it) {
            private var shiftUs = 0L
            override fun change(format: Format): Format {
                val e = edges ?: return format
                if (format.sampleMimeType != "audio/mp4a-latm" || format.encoderDelay > 0 || format.encoderPadding > 0 || format.sampleRate <= 0) return format
                shiftUs = e.start * 1_000_000L / format.sampleRate
                return format.buildUpon().setEncoderDelay(e.start).setEncoderPadding(e.end).build()
            }
            // The skipped part is given times before zero, and anything before zero is dropped. Left like that, the start would be cut twice.
            override fun moved(timeUs: Long) = timeUs + shiftUs
        } }
    })
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (!looked && input.position == 0L) {
            looked = true
            val head = ByteArray(HEAD); var n = 0
            input.resetPeekPosition()
            while (n < HEAD) { val got = input.peek(head, n, HEAD - n); if (got == C.RESULT_END_OF_INPUT) break; n += got }
            input.resetPeekPosition()
            edges = Gapless.edges(head.copyOf(n))
        }
        return inner.read(input, seekPosition)
    }
    private companion object { const val HEAD = 4096 }
}

/** The usual players, with an audio one that starts and stops each song where its sound does. */
@UnstableApi
open class GaplessRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: Handler, eventListener: AudioRendererEventListener, out: ArrayList<Renderer>) {
        out += Song(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, SilentEdges(audioSink))
    }

    private class Song(context: Context, codecs: MediaCodecAdapter.Factory, selector: MediaCodecSelector, fallback: Boolean, handler: Handler, listener: AudioRendererEventListener, private val sink: SilentEdges) :
        MediaCodecAudioRenderer(context, codecs, selector, fallback, handler, listener, sink) {
        private var trimmed: ByteBuffer? = null
        /** Which song starts at which offset. */
        private val songs = LinkedHashMap<Long, MediaSource.MediaPeriodId>()

        override fun onStreamChanged(formats: Array<Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
            songs[offsetUs] = mediaPeriodId; while (songs.size > 8) songs.remove(songs.keys.first())
            super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
        }

        private fun lengthUs(): Long {
            val id = songs[outputStreamOffsetUs]?.periodUid ?: return C.TIME_UNSET
            return if (timeline.getIndexOfPeriod(id) == C.INDEX_UNSET) C.TIME_UNSET else timeline.getPeriodByUid(id, period).durationUs
        }
        private val period = Timeline.Period()

        override fun processOutputBuffer(positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?, bufferIndex: Int, bufferFlags: Int, sampleCount: Int, bufferPresentationTimeUs: Long, isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format): Boolean {
            var skip = isDecodeOnlyBuffer
            // The same buffer comes back until all of it has been taken, but it must only be cut once.
            if (buffer != null && buffer !== trimmed && !skip) {
                val spare = spareBytes(format, bufferPresentationTimeUs - outputStreamOffsetUs)
                if (spare > 0) { trimmed = buffer; if (spare >= buffer.remaining()) skip = true else buffer.limit(buffer.limit() - spare) }
            }
            sink.place(bufferPresentationTimeUs - outputStreamOffsetUs, lengthUs())
            val done = super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, sampleCount, bufferPresentationTimeUs, skip, isLastBuffer, format)
            if (done) trimmed = null
            return done
        }

        private fun spareBytes(format: Format, atUs: Long): Int {
            val tail = format.metadata?.let { m -> (0 until m.length()).firstNotNullOfOrNull { m[it] as? Tail } } ?: return 0
            if (tail.lastPacketUs == C.TIME_UNSET || atUs < tail.lastPacketUs - 1_000) return 0
            // Opus always decodes at 48 kHz, two bytes a sample.
            return (tail.spareNs * 48_000 / 1_000_000_000).toInt() * format.channelCount * 2
        }
    }
}
