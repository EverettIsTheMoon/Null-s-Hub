package hub.nulls.nulltone.player

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.data.artAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

private const val TRACK = "track"
private const val CLIP = "clip"

/** The YouTube id of the video being shown with this song, when there is one. */
val MediaItem.clip: String? get() = mediaMetadata.extras?.getString(CLIP)

fun Track.toMediaItem(uri: Uri? = null, clip: String? = null): MediaItem = MediaItem.Builder().setMediaId(id).setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artistLine).setAlbumTitle(album)
            .setArtworkUri(artAt(art, 720)?.let(Uri::parse)).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setIsPlayable(true).setIsBrowsable(false)
            .setExtras(Bundle().apply { putString(TRACK, Json.encodeToString(this@toMediaItem)); clip?.let { putString(CLIP, it) } }).build()
    ).build()

fun MediaItem.toTrack(): Track = mediaMetadata.extras?.getString(TRACK)?.let { runCatching { Json.decodeFromString<Track>(it) }.getOrNull() }
    ?: Track(mediaId, mediaMetadata.title?.toString().orEmpty())

@Serializable
data class SavedQueue(val tracks: List<Track>, val index: Int, val positionMs: Long)

/** Remembers the queue between launches. */
class QueueSaver(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "queue.json"))
    private val io = CoroutineScope(Dispatchers.IO)

    fun save(p: Player) {
        if (p.mediaItemCount == 0) return
        // Only a window around the current song, so a huge queue doesn't cost much to write.
        val from = (p.currentMediaItemIndex - 50).coerceAtLeast(0); val to = (p.currentMediaItemIndex + 200).coerceAtMost(p.mediaItemCount)
        val items = (from until to).map { p.getMediaItemAt(it) }
        val index = p.currentMediaItemIndex - from; val at = p.currentPosition
        io.launch {
            lock.withLock {
                val bytes = Json.encodeToString(SavedQueue(items.map { it.toTrack() }, index, at)).toByteArray()
                runCatching { val out = file.startWrite(); try { out.write(bytes); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out) } }
            }
        }
    }

    suspend fun load(): SavedQueue? = withContext(Dispatchers.IO) {
        lock.withLock { runCatching { Json.decodeFromString<SavedQueue>(file.readFully().decodeToString()) }.getOrNull()?.takeIf { it.index in it.tracks.indices } }
    }

    private companion object { val lock = Mutex() }
}
