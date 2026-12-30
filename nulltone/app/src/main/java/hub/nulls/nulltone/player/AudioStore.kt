package hub.nulls.nulltone.player

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import hub.nulls.nulltone.App
import hub.nulls.nulltone.data.DownloadState
import hub.nulls.nulltone.data.WEB_AGENT
import hub.nulls.nulltone.data.isOwn
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Where audio bytes come from. Downloads are read straight from disk; everything else goes
 * through a cache, and the network is only asked for a URL when bytes are actually missing.
 */
@UnstableApi
class AudioStore(private val app: App) {
    private val cache = SimpleCache(
        File(app.cacheDir, "audio"), LeastRecentlyUsedCacheEvictor(app.settings.now.cacheMb * 1024L * 1024L), StandaloneDatabaseProvider(app),
    )
    /** Which format each cached song started in, so one file never mixes two encodings. */
    private val formats = app.getSharedPreferences("formats", Context.MODE_PRIVATE)

    fun uri(trackId: String): Uri = Uri.parse("nulltone://track/$trackId")
    private fun clipUri(id: String): Uri = Uri.parse("nulltone://clip/$id")
    /** Where [item] plays from. Addresses don't survive the trip into the service, so this puts them back. */
    fun placed(item: MediaItem): MediaItem = item.buildUpon().setUri(item.clip?.let(::clipUri) ?: uri(item.mediaId)).build()

    val factory: DataSource.Factory = run {
        val http = OkHttpDataSource.Factory(app.http).setUserAgent(WEB_AGENT)
        val network = DataSource.Factory { PiecewiseSource(http.createDataSource(), ::link) }
        val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
            .setCacheKeyFactory { it.uri.lastPathSegment!! }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // Ordinary web servers don't need the piecewise treatment, and may not understand it.
        val plain = ResolvingDataSource.Factory(http) { it.withUri(Uri.parse(app.own.source(it.uri.lastPathSegment!!).audio)) }
        val own = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(plain).setCacheKeyFactory { it.uri.lastPathSegment!! }.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        DataSource.Factory { Switch(cached, own) }
    }

    /** Songs as always; a song shown with its video is that video's sound plus a picture. The picture is only ever streamed, never kept. */
    val sources: MediaSource.Factory = object : MediaSource.Factory {
        private val songs = DefaultMediaSourceFactory(factory, Gapless.extractors)
        private val pictures = ProgressiveMediaSource.Factory({
            PiecewiseSource(OkHttpDataSource.Factory(app.http).setUserAgent(WEB_AGENT).createDataSource()) { Uri.parse(app.streams.video(it.uri.lastPathSegment!!, if (app.onMeteredNetwork()) 480 else 720).url) }
        })
        override fun createMediaSource(item: MediaItem): MediaSource {
            val clip = item.localConfiguration?.uri?.takeIf { it.host == "clip" }?.lastPathSegment ?: return songs.createMediaSource(item)
            // The extra query keeps the player from mistaking this for the song on its own.
            val sound = songs.createMediaSource(item.buildUpon().setUri(uri(clip).buildUpon().appendQueryParameter("with", "video").build()).build())
            return MergingMediaSource(true, sound, pictures.createMediaSource(MediaItem.fromUri(clipUri(clip))))
        }
        override fun getSupportedTypes() = songs.supportedTypes
        override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = this
        override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = this
    }

    /** Called for every piece, so a link that expires halfway through a song is renewed without a break. */
    private fun link(spec: DataSpec): Uri {
        val id = spec.uri.lastPathSegment!!
        val prefs = app.settings.now
        val quality = if (app.onMeteredNetwork()) prefs.mobileQuality else prefs.wifiQuality
        // Once a song has begun, every later piece must be in the same format, even if the network and so the preferred quality has changed.
        val begun = spec.position > 0 || cache.getCachedBytes(id, 0, C.LENGTH_UNSET.toLong()) > 0
        val pinned = if (begun) formats.getInt(id, -1).takeIf { it != -1 } else null
        val source = app.streams.resolve(id, quality, pinned)
        if (source.itag != pinned) {
            // Started a different format than the cached one: the old bytes are useless now.
            if (pinned != null && spec.position > 0) { cache.removeResource(id); throw FormatChanged() }
            if (pinned != null) cache.removeResource(id)
            formats.edit { putInt(id, source.itag) }
        }
        return Uri.parse(source.url)
    }

    class FormatChanged : java.io.IOException("Audio format changed")

    /** The URL stopped working; make the next attempt fetch a new one. */
    fun expire(id: String) = app.streams.forget(id)

    fun cacheBytes(): Long = cache.cacheSpace
    fun clearCache() { cache.keys.toList().forEach { cache.removeResource(it) }; formats.edit { clear() } }

    /** Picks disk or cache at open time, since a download may finish or be removed at any moment. */
    private inner class Switch(private val cached: CacheDataSource.Factory, private val own: CacheDataSource.Factory) : DataSource {
        private var active: DataSource? = null
        private val listeners = mutableListOf<TransferListener>()
        override fun addTransferListener(l: TransferListener) { listeners += l }
        override fun open(spec: DataSpec): Long {
            val id = spec.uri.lastPathSegment!!
            val file = runBlocking { app.db.row(id) }?.takeIf { it.download == DownloadState.Done }?.file?.let(::File)?.takeIf { it.exists() }
                ?: if (isOwn(id)) app.own.source(id).takeIf { it.onPhone }?.let(app.own::file) else null
            val source: DataSource = if (file != null) FileDataSource() else (if (isOwn(id)) own else cached).createDataSource()
            listeners.forEach(source::addTransferListener)
            active = source
            return source.open(if (file != null) spec.withUri(Uri.fromFile(file)) else spec)
        }
        override fun read(b: ByteArray, off: Int, len: Int) = active!!.read(b, off, len)
        override fun getUri(): Uri? = active?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()
        override fun close() { active?.close(); active = null }
    }

    companion object {
        /** True when a fresh URL is likely to fix the failure. */
        fun isStaleUrl(e: Throwable): Boolean = generateSequence(e) { it.cause }.any {
            it is FormatChanged || (it is HttpDataSource.InvalidResponseCodeException && it.responseCode in setOf(403, 404, 410, 416))
        }
    }
}
