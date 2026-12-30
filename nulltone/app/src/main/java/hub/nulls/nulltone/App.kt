package hub.nulls.nulltone

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import hub.nulls.nulltone.data.Catalog
import hub.nulls.nulltone.data.Comments
import hub.nulls.nulltone.data.Db
import hub.nulls.nulltone.data.Downloads
import hub.nulls.nulltone.data.Likes
import hub.nulls.nulltone.data.LyricsRepo
import hub.nulls.nulltone.data.Own
import hub.nulls.nulltone.data.Session
import hub.nulls.nulltone.data.Settings
import hub.nulls.nulltone.data.Streams
import hub.nulls.nulltone.lyrics.LyricsClient
import hub.nulls.nulltone.player.AudioStore
import hub.nulls.nulltone.player.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(UnstableApi::class)
class App : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
    }
    val settings by lazy { Settings(this) }
    val db by lazy { Db.open(this).library() }
    val session by lazy { Session(this) }
    val catalog by lazy { Catalog(http, session) }
    /** Tests put their own here. */
    var comments: Comments? = null; get() = field ?: Comments(http) { catalog.officialVideo(it) }.also { field = it }
    val likes by lazy { Likes(this) }
    val own by lazy { Own(this) }
    val streams by lazy { Streams(http) }
    val lyrics by lazy { LyricsRepo(db, LyricsClient(http, catalog::plainLyrics), settings, own::lyrics) }
    val downloads by lazy { Downloads(this) }
    val audio by lazy { AudioStore(this) }
    val player by lazy { Player(this) }

    override fun onCreate() { super.onCreate(); instance = this }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("art").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
        .crossfade(180).build()

    fun onMeteredNetwork(): Boolean = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun online(): Boolean = getSystemService(ConnectivityManager::class.java).run {
        getNetworkCapabilities(activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    companion object { lateinit var instance: App; private set }
}

val Context.app: App get() = applicationContext as App
