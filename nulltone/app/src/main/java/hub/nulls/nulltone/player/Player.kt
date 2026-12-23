package hub.nulls.nulltone.player

import android.content.ComponentName
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import hub.nulls.nulltone.App
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.data.isOwn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import androidx.media3.common.Player as M3Player

/** Lets the system equaliser find our sound. */
object AudioSession { @Volatile var id = 0 }

data class QueueItem(val uid: Long, val track: Track)

/** The one place the interface talks to playback. State is Compose state; call everything on the main thread. */
@UnstableApi
class Player(private val app: App) {
    var queue by mutableStateOf<List<QueueItem>>(emptyList()); private set
    var index by mutableStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var durationMs by mutableStateOf(0L); private set
    /** The order from before shuffling, while shuffled. */
    private var order by mutableStateOf<List<String>?>(null)
    val shuffled get() = order != null
    var repeat by mutableStateOf(M3Player.REPEAT_MODE_OFF); private set
    var speed by mutableStateOf(1f); private set
    var sleepAt by mutableStateOf<Long?>(null); private set
    var sleepAtTrackEnd by mutableStateOf(false); private set

    val current: Track? get() = queue.getOrNull(index)?.track

    private val said = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** One-line messages for the user. */
    val messages = said.asSharedFlow()
    fun say(text: String) { said.tryEmit(text) }

    // --- Video -----------------------------------------------------------------------------

    /** Whether the listener has the switch on Video. Resets when the app closes. */
    var wantsVideo by mutableStateOf(false); private set
    /** Width over height of the picture that's playing, or null when there is none yet. */
    var picture by mutableStateOf<Float?>(null); private set
    private var isClip by mutableStateOf(false)
    /** Songs already looked up, with null for the ones that have no video. */
    private val clips = HashMap<String, String?>()
    /** Tests put stand-ins here. */
    internal var signedIn: () -> Boolean = { app.session.active }
    internal var lookUp: suspend (Track) -> String? = { app.catalog.videoFor(it) }

    fun chooseVideo(on: Boolean) {
        if (on && !signedIn()) { say("Sign in with Google in Settings to watch music videos"); return }
        if (on && !app.online()) { say("You're offline. Videos are only streamed, so they need a connection."); return }
        wantsVideo = on
        // Asking again is a good time to give a video that failed another chance.
        if (on) current?.let { if (clips[it.id] == null) clips.remove(it.id) } else { show(null); songsOnly() }
    }

    /** Swaps the current song for its video. The interface calls this while there's somewhere to show it. */
    suspend fun findVideo() {
        val t = current ?: return
        if (!wantsVideo || t.isOwn || isClip || !app.online()) return
        if (!signedIn()) { wantsVideo = false; return }
        if (t.id !in clips) clips[t.id] = try { lookUp(t) } catch (e: java.io.IOException) { say("Couldn't look for the video. ${e.message}"); return }.also { if (it == null) say("There's no video for ${t.title}") }
        val clip = clips[t.id] ?: return
        if (wantsVideo && current?.id == t.id) show(clip)
    }

    private fun show(clip: String?) = with { c ->
        val now = c.currentMediaItem ?: return@with
        if (now.clip == clip) return@with
        val i = c.currentMediaItemIndex; val at = c.currentPosition
        c.replaceMediaItem(i, now.toTrack().toMediaItem(clip = clip)); c.seekTo(i, at)
        if (c.playbackState == M3Player.STATE_IDLE) c.prepare()
    }

    /** Songs already passed go back to being just songs too. */
    private fun songsOnly() = with { c ->
        for (i in 0 until c.mediaItemCount) if (i != c.currentMediaItemIndex) c.getMediaItemAt(i).let { if (it.clip != null) c.replaceMediaItem(i, it.toTrack().toMediaItem()) }
    }

    /** With nowhere to show it, the picture isn't fetched either. The sound carries on. */
    fun watch(view: android.view.TextureView?) = with { c ->
        if (view != null) c.setVideoTextureView(view) else c.clearVideoSurface()
        if (c.isCommandAvailable(M3Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS))
            c.trackSelectionParameters = c.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, view == null).build()
    }

    fun videoFailed(t: Track) { clips[t.id] = null; say("The video for ${t.title} wouldn't play, so here's the song") }

    private var controller: M3Player? = null
    private val waiting = mutableListOf<(M3Player) -> Unit>()
    private var uids = 0L
    private var sleepJob: Job? = null

    fun connect() {
        if (controller != null) return
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(c: MediaController) { controller = null }
            }).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            attach(c)
            if (c.mediaItemCount == 0 && waiting.isEmpty()) restore(c)
            waiting.forEach { it(c) }; waiting.clear()
        }, MoreExecutors.directExecutor())
    }

    /** Follows [c]. Tests pass a stand-in; the app always goes through [connect]. */
    internal fun attach(c: M3Player) { controller = c; c.addListener(Mirror(c)); sync(c) }

    private fun with(block: (M3Player) -> Unit) { controller?.let(block) ?: run { waiting += block; connect() } }

    /** Puts the last queue back, paused where it was left. */
    private fun restore(c: M3Player) = app.scope.launch {
        val saved = QueueSaver(app).load() ?: return@launch
        if (c.mediaItemCount == 0) { c.setMediaItems(saved.tracks.map { it.toMediaItem() }, saved.index, saved.positionMs); c.prepare() }
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0
    val bufferedMs: Long get() = controller?.bufferedPosition ?: 0

    // --- Starting music --------------------------------------------------------------------

    fun play(tracks: List<Track>, start: Int = 0) { order = null; begin(tracks, start) }

    private fun begin(tracks: List<Track>, start: Int) = with { c ->
        if (tracks.isEmpty()) return@with
        c.setMediaItems(tracks.map { it.toMediaItem() }, start, 0); c.prepare(); c.play()
    }

    fun shuffle(tracks: List<Track>) { order = tracks.map { it.id }; begin(tracks.shuffled(), 0) }

    /** Reorders what's still to come, so the queue on screen is always the order that will play. */
    fun toggleShuffle() = with { c ->
        val from = c.currentMediaItemIndex + 1
        val rest = (from until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val before = order
        if (before == null) {
            order = queue.map { it.track.id }
            if (rest.size > 1) c.replaceMediaItems(from, c.mediaItemCount, rest.shuffled())
        } else {
            order = null
            val rank = before.withIndex().associate { it.value to it.index }
            if (rest.size > 1) c.replaceMediaItems(from, c.mediaItemCount, rest.sortedBy { rank[it.mediaId] ?: Int.MAX_VALUE })
        }
    }

    /** Plays one song now and builds a mix from it behind it. */
    fun playWithRadio(track: Track) {
        // YouTube can't build a mix from a song it doesn't know, so follow it with the rest of where it came from.
        if (track.isOwn) return play(listOf(track) + app.own.providerOf(track.id)?.songs.orEmpty().map { it.track }.filter { it.id != track.id })
        play(listOf(track))
        app.scope.launch {
            val mix = try { app.catalog.radio(track.id) } catch (e: java.io.IOException) { return@launch }
            if (current?.id == track.id && queue.size == 1) with { c -> c.addMediaItems(mix.filter { it.id != track.id }.map { it.toMediaItem() }) }
        }
    }

    /** Quietly extends the queue with the rest of a long list, provided [after] is still what's playing. */
    fun append(tracks: List<Track>, after: List<Track>) = with { c ->
        if (queue.size == after.size && queue.lastOrNull()?.track?.id == after.last().id) c.addMediaItems(tracks.map { it.toMediaItem() })
    }

    fun playNext(tracks: List<Track>) = with { c ->
        if (c.mediaItemCount == 0) return@with play(tracks)
        c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
        say(if (tracks.size == 1) "Playing next" else "${tracks.size} songs playing next")
    }

    fun enqueue(tracks: List<Track>) = with { c ->
        if (c.mediaItemCount == 0) return@with play(tracks)
        c.addMediaItems(tracks.map { it.toMediaItem() })
        say(if (tracks.size == 1) "Added to queue" else "${tracks.size} songs added to queue")
    }

    // --- Transport -------------------------------------------------------------------------

    fun toggle() = with { c -> if (c.isPlaying || (c.playWhenReady && c.playbackState == M3Player.STATE_BUFFERING)) c.pause() else resume(c) }
    private fun resume(c: M3Player) {
        if (c.playbackState == M3Player.STATE_IDLE) c.prepare()
        if (c.playbackState == M3Player.STATE_ENDED) c.seekToDefaultPosition(0)
        c.play()
    }
    fun next() = with { it.seekToNextMediaItem(); if (it.playbackState == M3Player.STATE_IDLE) it.prepare() }
    fun previous(force: Boolean = false) = with { if (force) it.seekToPreviousMediaItem() else it.seekToPrevious() }
    fun seekTo(ms: Long) = with { it.seekTo(ms.coerceAtLeast(0)) }
    fun jumpTo(i: Int) = with { it.seekToDefaultPosition(i); resume(it) }
    fun cycleRepeat() = with {
        it.repeatMode = when (it.repeatMode) {
            M3Player.REPEAT_MODE_OFF -> M3Player.REPEAT_MODE_ALL
            M3Player.REPEAT_MODE_ALL -> M3Player.REPEAT_MODE_ONE
            else -> M3Player.REPEAT_MODE_OFF
        }
    }
    fun changeSpeed(v: Float) = with { it.playbackParameters = PlaybackParameters(v) }
    fun neighbour(forward: Boolean): Track? = queue.getOrNull(if (forward) index + 1 else index - 1)?.track

    // --- Queue -----------------------------------------------------------------------------

    fun move(from: Int, to: Int) = with { if (from != to) it.moveMediaItem(from, to) }
    fun remove(i: Int) = with { it.removeMediaItem(i) }
    fun clearUpcoming() = with { if (it.currentMediaItemIndex + 1 < it.mediaItemCount) it.removeMediaItems(it.currentMediaItemIndex + 1, it.mediaItemCount) }

    // --- Sleep timer -----------------------------------------------------------------------

    fun sleepIn(minutes: Int) {
        cancelSleep()
        sleepAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        sleepJob = app.scope.launch {
            delay(minutes * 60_000L)
            val c = controller ?: return@launch
            // Fade rather than cut, so it doesn't wake anyone.
            for (i in 20 downTo 0) { c.volume = i / 20f; delay(250) }
            c.pause(); c.volume = 1f; sleepAt = null
        }
    }
    fun sleepAfterTrack() { cancelSleep(); sleepAtTrackEnd = true }
    fun cancelSleep() { sleepJob?.cancel(); sleepAt = null; sleepAtTrackEnd = false; controller?.volume = 1f }

    // --- Mirroring the session -------------------------------------------------------------

    fun report(track: Track?, e: PlaybackException) {
        val root = generateSequence<Throwable>(e) { it.cause }.last()
        say(when {
            !app.online() -> "You're offline. Downloaded songs still play."
            root is hub.nulls.nulltone.data.NetworkRefused -> root.message!!
            track == null -> "Playback stopped"
            else -> "Couldn't play ${track.title}: ${root.message ?: "unknown problem"}".take(160)
        })
    }

    private fun sync(c: M3Player) {
        val old = queue
        val spare = old.groupByTo(HashMap()) { it.track.id }.mapValues { ArrayDeque(it.value) }
        // Reuse ids so rows keep their identity, and so animate, when the queue changes.
        queue = (0 until c.mediaItemCount).map { i ->
            val item = c.getMediaItemAt(i)
            spare[item.mediaId]?.removeFirstOrNull() ?: QueueItem(uids++, item.toTrack())
        }
        index = c.currentMediaItemIndex
        playing = c.playWhenReady && c.playbackState != M3Player.STATE_ENDED && c.playbackState != M3Player.STATE_IDLE
        buffering = c.playbackState == M3Player.STATE_BUFFERING && c.playWhenReady
        durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.durationSec ?: 0) * 1000L
        repeat = c.repeatMode; speed = c.playbackParameters.speed; seePicture(c)
    }

    private fun seePicture(c: M3Player) {
        isClip = c.currentMediaItem?.clip != null
        val s = c.videoSize; picture = if (isClip && s.width > 0 && s.height > 0) s.width * s.pixelWidthHeightRatio / s.height else null
    }

    private inner class Mirror(private val c: M3Player) : M3Player.Listener {
        override fun onTimelineChanged(t: Timeline, reason: Int) { if (reason == M3Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) sync(c) else light() }
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (sleepAtTrackEnd && reason == M3Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) { c.pause(); sleepAtTrackEnd = false }
            light()
        }
        override fun onEvents(p: M3Player, e: M3Player.Events) = light()
        private fun light() {
            index = c.currentMediaItemIndex
            playing = c.playWhenReady && c.playbackState != M3Player.STATE_ENDED && c.playbackState != M3Player.STATE_IDLE
            buffering = c.playbackState == M3Player.STATE_BUFFERING && c.playWhenReady
            durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.durationSec ?: 0) * 1000L
            repeat = c.repeatMode; speed = c.playbackParameters.speed; seePicture(c)
        }
    }
}
