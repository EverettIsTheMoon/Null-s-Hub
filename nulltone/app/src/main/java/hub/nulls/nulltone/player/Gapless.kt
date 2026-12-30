package hub.nulls.nulltone.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.nio.ByteBuffer

// Audio is stored in fixed-size packets, so a song's file is always a little longer than the song. The
// file says how much to leave out, but for Opus, YouTube's best, the player doesn't act on it, which puts
// up to 20 ms of silence between songs that should run together. This does the trimming.

/** What to leave off the end of an Opus song. Only known once its last packet has been read, which is well before it's played. */
class Tail : Metadata.Entry {
    @Volatile var lastPacketUs = C.TIME_UNSET
    @Volatile var spareNs = 0L
    override fun toString() = "Tail($lastPacketUs, $spareNs)"
}

@UnstableApi
object Gapless {
    val extractors = ExtractorsFactory {
        DefaultExtractorsFactory().createExtractors().map {
            when (it) {
                is MatroskaExtractor -> WebmSong()
                else -> it
            }
        }.toTypedArray()
    }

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

/** The usual players, with an audio one that stops each Opus song exactly where it ends. */
@UnstableApi
open class GaplessRenderers(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: Handler, eventListener: AudioRendererEventListener, out: ArrayList<Renderer>) {
        out += Song(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink)
    }

    private class Song(context: Context, codecs: MediaCodecAdapter.Factory, selector: MediaCodecSelector, fallback: Boolean, handler: Handler, listener: AudioRendererEventListener, sink: AudioSink) :
        MediaCodecAudioRenderer(context, codecs, selector, fallback, handler, listener, sink) {
        private var trimmed: ByteBuffer? = null

        override fun processOutputBuffer(positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?, bufferIndex: Int, bufferFlags: Int, sampleCount: Int, bufferPresentationTimeUs: Long, isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format): Boolean {
            var skip = isDecodeOnlyBuffer
            // The same buffer comes back until all of it has been taken, but it must only be cut once.
            if (buffer != null && buffer !== trimmed && !skip) {
                val spare = spareBytes(format, bufferPresentationTimeUs - outputStreamOffsetUs)
                if (spare > 0) { trimmed = buffer; if (spare >= buffer.remaining()) skip = true else buffer.limit(buffer.limit() - spare) }
            }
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
