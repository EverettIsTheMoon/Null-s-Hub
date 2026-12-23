package hub.nulls.nulltone.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import hub.nulls.nulltone.App
import hub.nulls.nulltone.MainActivity
import hub.nulls.nulltone.R
import hub.nulls.nulltone.app
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class Downloads(private val app: App) {
    private val live = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** Progress from 0 to 1 of whatever is downloading right now. */
    val progress = live.asStateFlow()
    val folder: File get() = File(app.filesDir, "songs").apply { mkdirs() }

    suspend fun add(tracks: List<Track>) { app.db.queueDownloads(tracks.filter { !app.own.onPhone(it.id) }.ifEmpty { return }); start() }
    suspend fun retry() { app.db.retryFailed(); start() }

    suspend fun remove(id: String) {
        val row = app.db.row(id) ?: return
        app.db.setDownload(id, DownloadState.None, null, 0)
        withContext(Dispatchers.IO) { row.file?.let { File(it).delete() }; File(folder, "$id.part").delete() }
    }

    fun start() {
        val net = if (app.settings.now.downloadOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        WorkManager.getInstance(app).enqueueUniqueWork("downloads", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(net).build()).build())
    }

    /** Fetches one song in pieces. YouTube slows long requests down, and pieces can resume after a dropped connection. */
    suspend fun fetch(t: Track) = withContext(Dispatchers.IO) {
        val part = File(folder, "${t.id}.part")
        try {
            fun link(itag: Int? = null) = if (t.isOwn) AudioSource(app.own.source(t.id).audio, 0, 0, "", Long.MAX_VALUE) else app.streams.resolve(t.id, app.settings.now.downloadQuality, itag)
            var source = link()
            // A half-finished file from an earlier session may be in another format, so begin again.
            part.delete()
            var total = -1L; var renewals = 0
            RandomAccessFile(part, "rw").use { out ->
                while (total < 0 || out.length() < total) {
                    currentCoroutineContext().ensureActive()
                    val from = out.length()
                    val req = Request.Builder().url(source.url).header("User-Agent", WEB_AGENT).header("Range", "bytes=$from-${from + CHUNK - 1}").build()
                    val code = app.http.newCall(req).execute().use { r ->
                        // Simple web servers ignore the range and send the whole file.
                        val whole = r.code == 200 && t.isOwn
                        if (whole) out.setLength(0)
                        if (r.code == 206 || whole) {
                            total = if (whole) r.body.contentLength() else r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: throw IOException("Unexpected reply")
                            val buffer = ByteArray(64 * 1024); val body = r.body.byteStream(); out.seek(if (whole) 0 else from)
                            while (true) {
                                val n = body.read(buffer); if (n < 0) break
                                out.write(buffer, 0, n)
                                live.update { it + (t.id to out.length().toFloat() / total.coerceAtLeast(1)) }
                            }
                            if (whole && total < 0) total = out.length()
                        }
                        if (whole) 206 else r.code
                    }
                    if (code == 206) { if (out.length() == from) throw IOException("The connection stalled"); renewals = 0; continue }
                    if (renewals == 4) throw IOException("The server refused the download ($code)")
                    renewals++; app.streams.forget(t.id)
                    val itag = source.itag
                    source = link(itag)
                    if (source.itag != itag) { out.setLength(0); total = -1 }
                }
            }
            if (app.settings.now.downloadQuality == Quality.Kbps320 && !t.isOwn) {
                val better = File(folder, "${t.id}.320")
                try { Convert.to320(part, better); if (!better.renameTo(part)) throw IOException("Couldn't save the file")
                } catch (e: IOException) { android.util.Log.w("Nulltone", "Conversion failed", e); app.player.say("${t.title} is saved in its original quality. This phone couldn't convert it.") } finally { better.delete() }
            }
            val done = File(folder, "${t.id}.audio")
            if (!part.renameTo(done)) throw IOException("Couldn't save the file")
            // It may have been cancelled while the last piece arrived.
            if (app.db.row(t.id)?.download == DownloadState.Queued) app.db.setDownload(t.id, DownloadState.Done, done.path, done.length()) else done.delete()
        } finally { live.update { it - t.id } }
        // So the words and cover are there offline too. Neither is worth failing over.
        saveLyrics(t)
        coil3.SingletonImageLoader.get(app).execute(coil3.request.ImageRequest.Builder(app).data(artAt(t.art, 720)).build())
    }

    private suspend fun saveLyrics(t: Track): Boolean {
        repeat(3) { n -> try { app.lyrics.load(t); return true } catch (_: IOException) { delay(1500L * (n + 1)) } }
        return false
    }

    /** Finds lyrics for downloads that are missing them, such as when a server was down at the time. */
    suspend fun fillLyrics() {
        var misses = 0
        for (r in app.db.downloadsWithoutLyrics()) { if (!app.online()) return; if (saveLyrics(r.toTrack())) misses = 0 else if (++misses == 3) return }
    }

    private companion object { const val CHUNK = 1024 * 1024L }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.app

    override suspend fun getForegroundInfo() = info("Preparing downloads", 0)

    override suspend fun doWork(): Result {
        var streak = 0
        while (true) {
            val row = app.db.nextQueued() ?: return Result.success()
            val left = app.db.queuedCount()
            runCatching { setForeground(info(row.title, left - 1)) } // Not allowed from the background on newer versions.
            try { app.downloads.fetch(row.toTrack()); streak = 0
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                if (!app.online()) return Result.retry()
                // Leave everything queued; the system tries again later, waiting longer each time.
                if (e is NetworkRefused) { app.player.say("Downloads are waiting. ${e.message}"); return Result.retry() }
                app.db.setDownload(row.id, DownloadState.Failed, null, 0)
                if (++streak >= 5) { app.player.say("Downloads paused: ${e.message}"); return Result.failure() }
            }
        }
    }

    private fun info(title: String, after: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = NotificationCompat.Builder(applicationContext, "downloads").setSmallIcon(R.drawable.ic_mark)
            .setContentTitle("Downloading $title").setContentText(if (after > 0) "$after more to go" else null)
            .setProgress(0, 0, true).setOngoing(true).setSilent(true)
            .setContentIntent(PendingIntentCompat.getActivity(applicationContext, 1, android.content.Intent(applicationContext, MainActivity::class.java), 0, false)).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(7, n)
    }
}
