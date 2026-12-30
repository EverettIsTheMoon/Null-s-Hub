package hub.nulls.nulltone.data

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Re-encodes a song as 320 kbps AAC. It can't add detail that YouTube left out; it only makes the file that bitrate. */
object Convert {
    const val BITRATE = 320_000
    private const val WAIT_US = 5_000L
    /** Android's own encoder, which nearly every phone has, and how many samples of silence it puts before the song. */
    private val KNOWN = setOf("c2.android.aac.encoder", "OMX.google.aac.encoder")
    private const val KNOWN_DELAY = 2048
    private const val PACKET = 1024
    /** It keeps the last couple of packets to itself unless something follows them, so silence does. */
    private const val PUSH = 3 * PACKET

    private fun encoder(): MediaCodec = KNOWN.firstNotNullOfOrNull { runCatching { MediaCodec.createByCodecName(it) }.getOrNull() } ?: MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)

    @Throws(IOException::class)
    suspend fun to320(from: File, to: File): Unit = withContext(Dispatchers.Default) {
        val source = MediaExtractor(); var decoder: MediaCodec? = null; var encoder: MediaCodec? = null; var muxer: MediaMuxer? = null
        try {
            source.setDataSource(from.path)
            val index = (0 until source.trackCount).firstOrNull { source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("No audio in the file")
            source.selectTrack(index); val format = source.getTrackFormat(index)
            val dec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { decoder = it }
            dec.configure(format, null, null, 0); dec.start()
            val out = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }

            val info = MediaCodec.BufferInfo(); var rate = 0; var channels = 0; var track = -1
            var fed = false; var decoded = false; var closing = false; var finished = false
            var pcm: ByteBuffer? = null; var held = -1; var frames = 0L; var pushed = 0; var packets = 0L; var idle = 0
            while (!finished) {
                ensureActive(); var moved = false
                if (!fed) dec.dequeueInputBuffer(0).takeIf { it >= 0 }?.let { i ->
                    val n = source.readSampleData(dec.getInputBuffer(i)!!, 0)
                    if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { dec.queueInputBuffer(i, 0, n, source.sampleTime, 0); source.advance() }
                    moved = true
                }
                if (pcm == null && !decoded) when (val i = dec.dequeueOutputBuffer(info, if (moved) 0 else WAIT_US)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = dec.outputFormat; moved = true
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) throw IOException("Unexpected sample format")
                        val r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); val c = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (c !in 1..2 || (encoder != null && (r != rate || c != channels))) throw IOException("Unexpected channels")
                        if (encoder == null) {
                            rate = r; channels = c
                            // Always stereo: AAC can't fit 320 kbps into a single channel.
                            val want = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, r, 2).apply {
                                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024) }
                            encoder = encoder().also { it.configure(want, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start() }
                        }
                    }
                    else -> if (i >= 0) {
                        moved = true
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoded = true
                        if (info.size > 0) { held = i; pcm = dec.getOutputBuffer(i)!!.apply { position(info.offset); limit(info.offset + info.size) }.slice().order(ByteOrder.nativeOrder()) } else dec.releaseOutputBuffer(i, false)
                    }
                }
                val enc = encoder
                if (enc == null) { if (decoded) throw IOException("Nothing to convert") }
                else {
                    if (pcm != null || (decoded && !closing)) enc.dequeueInputBuffer(0).takeIf { it >= 0 }?.let { i ->
                        moved = true; val at = (frames + pushed) * 1_000_000 / rate; val chunk = pcm
                        if (chunk == null && pushed < PUSH) {
                            val room = enc.getInputBuffer(i)!!; room.clear(); val n = minOf(room.remaining() / 4, PUSH - pushed)
                            room.put(ByteArray(n * 4)); pushed += n; enc.queueInputBuffer(i, 0, n * 4, at, 0); return@let
                        }
                        if (chunk == null) { enc.queueInputBuffer(i, 0, 0, at, MediaCodec.BUFFER_FLAG_END_OF_STREAM); closing = true; return@let }
                        val room = enc.getInputBuffer(i)!!.order(ByteOrder.nativeOrder()); room.clear()
                        if (channels == 2) { val n = minOf(chunk.remaining(), room.remaining()) / 4 * 4; val end = chunk.limit(); chunk.limit(chunk.position() + n); room.put(chunk); chunk.limit(end) }
                        else {
                            val one = ShortArray(minOf(chunk.remaining() / 2, room.remaining() / 4)); chunk.asShortBuffer().get(one); chunk.position(chunk.position() + one.size * 2)
                            val two = ShortArray(one.size * 2) { one[it / 2] }; room.asShortBuffer().put(two); room.position(two.size * 2)
                        }
                        frames += room.position() / 4; enc.queueInputBuffer(i, 0, room.position(), at, 0)
                        if (chunk.remaining() < channels * 2) { dec.releaseOutputBuffer(held, false); pcm = null }
                    }
                    while (true) {
                        val i = enc.dequeueOutputBuffer(info, 0)
                        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = out.addTrack(enc.outputFormat); out.start(); moved = true; continue }
                        if (i < 0) break
                        moved = true
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { out.writeSampleData(track, enc.getOutputBuffer(i)!!, info); packets++ }
                        enc.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { finished = true; break }
                    }
                }
                // Codecs normally answer within milliseconds; a silent one would otherwise hang the download.
                if (moved) idle = 0 else { if (++idle > 3000) throw IOException("The converter stopped responding"); Thread.sleep(2) }
            }
            out.stop()
            val length = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
            if (length > 0 && frames * 1_000_000 / rate < length - 2_000_000) throw IOException("The end of the song is missing")
            // With the exact ends noted, players can run this song straight into the next.
            val song = frames - runCatching { Trim.spareNs(from) }.getOrDefault(0) * rate / 1_000_000_000; val spare = packets * PACKET - KNOWN_DELAY - song
            if (encoder?.name in KNOWN && song > 0 && spare in 0..8 * PACKET) { muxer?.release(); muxer = null; Trim.mark(to, KNOWN_DELAY, spare.toInt(), song) }
        } catch (e: RuntimeException) { if (e is kotlinx.coroutines.CancellationException) throw e; throw IOException("Couldn't convert: ${e.message}", e) // Codecs report trouble as unchecked exceptions.
        } finally {
            runCatching { decoder?.release() }; runCatching { encoder?.release() }; runCatching { muxer?.release() }; source.release()
        }
    }
}
