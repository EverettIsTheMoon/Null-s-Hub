package hub.nulls.nulltone

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Behaves like the real player, minus the sound. Time stands still unless a test moves [at]. */
@OptIn(UnstableApi::class)
class FakePlayer(private val lengthMs: Long = 158_000) : SimpleBasePlayer(Looper.getMainLooper()) {
    var at = 0L
    private var items = emptyList<Pair<Any, MediaItem>>()
    private var index = 0
    private var wantsToPlay = false
    private var repeating = Player.REPEAT_MODE_OFF
    private var rate = PlaybackParameters.DEFAULT
    private fun wrap(l: List<MediaItem>) = l.map { Any() to it }
    private fun done(f: () -> Unit): ListenableFuture<*> { f(); return Futures.immediateVoidFuture() }

    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().remove(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS).build())
        .setPlaylist(items.map { (uid, m) -> MediaItemData.Builder(uid).setMediaItem(m).setDurationUs(lengthMs * 1000).build() })
        .setCurrentMediaItemIndex(if (items.isEmpty()) C.INDEX_UNSET else index).setContentPositionMs { at }
        .setPlayWhenReady(wantsToPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setPlaybackState(if (items.isEmpty()) Player.STATE_IDLE else Player.STATE_READY).setRepeatMode(repeating).setPlaybackParameters(rate).build()

    override fun handleSetMediaItems(l: MutableList<MediaItem>, start: Int, ms: Long) = done { items = wrap(l); index = start.coerceAtLeast(0); at = if (ms == C.TIME_UNSET) 0 else ms }
    override fun handleAddMediaItems(i: Int, l: MutableList<MediaItem>) = done { items = items.toMutableList().apply { addAll(i, wrap(l)) } }
    override fun handleRemoveMediaItems(from: Int, to: Int) = done { items = items.filterIndexed { i, _ -> i !in from until to }; if (index >= to) index -= to - from }
    override fun handleReplaceMediaItems(from: Int, to: Int, l: MutableList<MediaItem>) = done { items = items.take(from) + wrap(l) + items.drop(to) }
    override fun handleMoveMediaItems(from: Int, to: Int, into: Int) = done {
        val now = items.getOrNull(index); val moved = items.subList(from, to).toList()
        items = (items.take(from) + items.drop(to)).toMutableList().apply { addAll(into, moved) }; index = items.indexOf(now).coerceAtLeast(0)
    }
    override fun handleSeek(i: Int, ms: Long, command: Int) = done { index = i; at = if (ms == C.TIME_UNSET) 0 else ms }
    override fun handleSetPlayWhenReady(play: Boolean) = done { wantsToPlay = play }
    override fun handleSetRepeatMode(mode: Int) = done { repeating = mode }
    override fun handleSetPlaybackParameters(p: PlaybackParameters) = done { rate = p }
    var output: Any? = null
    override fun handleSetVideoOutput(v: Any) = done { output = v }
    override fun handleClearVideoOutput(v: Any?) = done { output = null }
    override fun handlePrepare() = done {}
    override fun handleStop() = done {}
}
