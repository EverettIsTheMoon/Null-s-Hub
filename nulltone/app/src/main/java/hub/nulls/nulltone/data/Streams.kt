package hub.nulls.nulltone.data

import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

const val WEB_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

enum class Quality(val label: String, val detail: String) {
    /** For downloads only: YouTube's best, re-encoded. */
    Kbps320("320 kbps", "Converted from YouTube's best. Bigger files, but no extra detail"),
    High("High", "YouTube's best, up to 160 kbps"), Balanced("Balanced", "Around 128 kbps"), Saver("Data saver", "Around 50 kbps");

    companion object { val streaming = entries - Kbps320 }
}

data class VideoSource(val url: String, val height: Int, val codec: String)

data class AudioSource(val url: String, val itag: Int, val kbps: Int, val codec: String, val expiresAt: Long)

/** YouTube is refusing this whole network for now, so trying other songs would only make it worse. */
class NetworkRefused : IOException("YouTube wants this network to prove it isn't a bot. Try another connection, or wait a while.")

/** Turns a track id into a playable audio URL. URLs last a few hours, so they are cached until they near expiry. */
class Streams(private val http: OkHttpClient) {
    private class Found(val audio: List<AudioSource>, val video: List<VideoSource>)
    private val cache = ConcurrentHashMap<String, Found>()
    private val locks = ConcurrentHashMap<String, Any>()

    init { NewPipe.init(Bridge()) }

    /** Blocking; call off the main thread. [pinnedItag] keeps a partly cached song on the format it started with. */
    @Throws(IOException::class)
    fun resolve(id: String, quality: Quality, pinnedItag: Int? = null): AudioSource {
        val sources = find(id).audio
        return sources.firstOrNull { it.itag == pinnedItag } ?: pick(sources, quality)
    }

    private fun find(id: String): Found = synchronized(locks.getOrPut(id) { Any() }) {
        cache[id]?.takeIf { it.audio.first().expiresAt > System.currentTimeMillis() + 5 * 60_000 } ?: load(id).also { cache[id] = it }
    }

    /** The picture alone, no taller than [maxHeight]. Blocking, like [resolve]. */
    @Throws(IOException::class)
    fun video(id: String, maxHeight: Int): VideoSource = pickVideo(find(id).video, maxHeight) ?: throw IOException("This song has no video")

    /** For tests: links that didn't come from YouTube. */
    internal fun put(id: String, sources: List<AudioSource>, video: List<VideoSource> = emptyList()) { cache[id] = Found(sources, video) }

    fun forget(id: String) { cache.remove(id) }

    private fun load(id: String): Found {
        val (streams, pictures) = try {
            ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id").run { fetchPage(); audioStreams to videoOnlyStreams.orEmpty() }
        } catch (e: CancellationException) { throw e
        } catch (e: IOException) { throw e
        } catch (e: Exception) {
            val why = e.message.orEmpty()
            if (e is ReCaptchaException || "not a bot" in why || "LOGIN_REQUIRED" in why) throw NetworkRefused()
            throw IOException(why.ifEmpty { "This song isn't available" }, e)
        }
        val video = pictures.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.map { VideoSource(it.content, it.height, it.codec.orEmpty()) }
        val audio = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            // Prefer original audio over dubbed tracks when a video carries several languages.
            .let { all -> all.filter { it.audioTrackType == null || it.audioTrackType?.name == "ORIGINAL" }.ifEmpty { all } }
            .map(::toSource).ifEmpty { throw IOException("YouTube didn't return any audio for this song") }
        return Found(audio, video)
    }

    private fun toSource(s: AudioStream): AudioSource {
        val expire = Regex("[?&]expire=(\\d+)").find(s.content)?.groupValues?.get(1)?.toLongOrNull()
        return AudioSource(
            url = s.content, itag = s.itag, kbps = s.averageBitrate,
            codec = if (s.format == MediaFormat.M4A) "AAC" else "Opus",
            expiresAt = expire?.times(1000) ?: (System.currentTimeMillis() + 3_600_000),
        )
    }

    private inner class Bridge : Downloader() {
        override fun execute(request: Request): Response {
            val builder = okhttp3.Request.Builder().url(request.url())
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .header("User-Agent", WEB_AGENT)
            request.headers().forEach { (k, values) -> builder.removeHeader(k); values.forEach { builder.addHeader(k, it) } }
            http.newCall(builder.build()).execute().use { r ->
                if (r.code == 429) throw ReCaptchaException("YouTube is limiting requests from this network", request.url())
                return Response(r.code, r.message, r.headers.toMultimap(), r.body.string(), r.request.url.toString())
            }
        }
    }

    companion object {
        /** H.264 first, since every phone can decode it in hardware. */
        fun pickVideo(all: List<VideoSource>, maxHeight: Int): VideoSource? {
            val best = all.filter { it.codec.startsWith("avc1") }.ifEmpty { all.filter { it.codec.startsWith("vp") } }.ifEmpty { all }
            return best.filter { it.height <= maxHeight }.maxByOrNull { it.height } ?: best.minByOrNull { it.height }
        }

        fun pick(all: List<AudioSource>, quality: Quality): AudioSource = when (quality) {
            Quality.High, Quality.Kbps320 -> all.maxBy { it.kbps }
            Quality.Balanced -> all.filter { it.kbps <= 135 }.maxByOrNull { it.kbps } ?: all.minBy { it.kbps }
            Quality.Saver -> all.minBy { it.kbps }
        }
    }
}
