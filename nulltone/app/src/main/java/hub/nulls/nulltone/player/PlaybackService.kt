package hub.nulls.nulltone.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import hub.nulls.nulltone.data.NetworkRefused
import hub.nulls.nulltone.data.isOwn
import hub.nulls.nulltone.MainActivity
import hub.nulls.nulltone.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.media3.common.Player as M3Player

@UnstableApi
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var saver: QueueSaver
    private var liked = emptySet<String>()
    private var radioJob: Job? = null
    private var retries = 0
    private var failures = 0
    private var countedId: String? = null

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this, GaplessRenderers(this))
            .setMediaSourceFactory(app.audio.sources)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 800, 1_500).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        AudioSession.id = player.audioSessionId
        saver = QueueSaver(this)
        player.addListener(Events())
        session = MediaSession.Builder(this, player).setCallback(Callback())
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        scope.launch { app.settings.flow.map { it.skipSilence }.distinctUntilChanged().collectLatest { player.skipSilenceEnabled = it } }
        scope.launch { app.db.likedIds().collectLatest { liked = it.toSet(); updateLikeButton() } }
        scope.launch { while (isActive) { delay(5_000); if (player.isPlaying) { saver.save(player); countPlay() } } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        saver.save(player)
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        saver.save(player); scope.cancel(); session.release(); player.release()
        super.onDestroy()
    }

    /** A listen counts once half the song, or 30 seconds, has gone by. */
    private suspend fun countPlay() {
        val t = player.currentMediaItem?.toTrack() ?: return
        if (countedId == t.id || player.currentPosition < minOf(30_000, (player.duration.takeIf { it > 0 } ?: 60_000) / 2)) return
        countedId = t.id
        app.db.played(t)
    }

    private fun updateLikeButton() {
        val on = player.currentMediaItem?.mediaId in liked
        session.setMediaButtonPreferences(ImmutableList.of(
            CommandButton.Builder(if (on) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                .setDisplayName(if (on) "Unlike" else "Like").setSessionCommand(LIKE).build()
        ))
    }

    /** Keeps the music going by adding similar songs when the queue is about to run out. */
    private fun extendQueue() {
        if (!app.settings.now.autoRadio || player.repeatMode != M3Player.REPEAT_MODE_OFF || radioJob?.isActive == true) return
        if (player.mediaItemCount == 0 || player.mediaItemCount - player.currentMediaItemIndex > 2 || !app.online()) return
        val seed = (player.mediaItemCount - 1 downTo 0).map { player.getMediaItemAt(it).mediaId }.firstOrNull { !isOwn(it) } ?: return
        radioJob = scope.launch {
            val more = runCatching { app.catalog.radio(seed) }.getOrNull() ?: return@launch
            val have = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
            player.addMediaItems(more.filter { it.id !in have }.take(25).map { it.toMediaItem(app.audio.uri(it.id)) })
        }
    }

    private inner class Events : M3Player.Listener {
        /** The last video that was given a second chance. */
        private var triedAgain: String? = null
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            countedId = null; updateLikeButton(); extendQueue(); saver.save(player)
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) { failures = 0 } else saver.save(player) }
        override fun onPlaybackStateChanged(state: Int) { if (state == M3Player.STATE_READY) retries = 0 }
        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return; val clip = item.clip; val id = clip ?: item.mediaId
            // Links expire, and YouTube turns some away. Asking for a new one usually works.
            if (retries < 4 && AudioStore.isStaleUrl(error)) {
                retries++; app.audio.expire(id); player.prepare(); return
            }
            retries = 0
            // Decoders stumble now and then, so a video gets one more go.
            if (clip != null && clip != triedAgain) { triedAgain = clip; player.prepare(); return }
            // A video that won't play is no reason to stop the song.
            if (clip != null && app.online()) {
                val i = player.currentMediaItemIndex; val at = player.currentPosition; val t = item.toTrack()
                app.player.videoFailed(t); player.replaceMediaItem(i, t.toMediaItem(app.audio.uri(t.id))); player.seekTo(i, at); player.prepare(); return
            }
            app.player.report(player.currentMediaItem?.toTrack(), error)
            // Skip over the odd unavailable song, but stop if everything is failing.
            val refused = generateSequence<Throwable>(error) { it.cause }.any { it is NetworkRefused }
            if (!refused && app.online() && ++failures <= 3 && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare() }
        }
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).build()).build()

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (command.customAction == LIKE.customAction) player.currentMediaItem?.toTrack()?.let { t ->
                scope.launch { app.likes.set(t, t.id !in liked) }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // Items lose their address when they cross into the service, so put it back.
        override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(items.map(app.audio::placed).toMutableList())

        override fun onPlaybackResumption(session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                val saved = saver.load()
                if (saved == null) future.setException(UnsupportedOperationException("Nothing to resume"))
                else future.set(MediaSession.MediaItemsWithStartPosition(saved.tracks.map { it.toMediaItem(app.audio.uri(it.id)) }, saved.index, saved.positionMs))
            }
            return future
        }
    }

    companion object { val LIKE = SessionCommand("hub.nulls.nulltone.LIKE", Bundle.EMPTY) }
}
