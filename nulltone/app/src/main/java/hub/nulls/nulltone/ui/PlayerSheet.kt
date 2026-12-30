package hub.nulls.nulltone.ui

import android.app.Activity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.media3.common.Player as M3Player
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.lifecycle.compose.currentStateAsState
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.data.isOwn
import hub.nulls.nulltone.lyrics.Lyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Pane { Art, Lyrics, Queue, Comments }
val MiniHeight = 64.dp
val NavHeight = 64.dp
/** Glass bars float clear of the bottom edge. */
val GlassLift = 8.dp

private class Window(val rect: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}
private fun mix(a: Rect, b: Rect, t: Float) = Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

/** [open] runs from 0, the mini bar, to 1, full screen. One surface does both, so it can be stopped anywhere by hand. */
@Composable
fun PlayerSheet(open: Animatable<Float, *>, darkTheme: Boolean, prefs: hub.nulls.nulltone.data.Prefs, onLyricsOptions: () -> Unit, onSync: () -> Unit) {
    val ui = LocalUi.current; val player = ui.player
    val track = player.current ?: return
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val density = LocalDensity.current
    var pane by rememberSaveablePane()
    val target = rememberPlayerTint(track.art, prefs, darkTheme); val glass = LocalGlass.current
    val base by animateColorAsState(target.base, tween(700), label = "base"); val lift by animateColorAsState(target.lift, tween(700), label = "lift")
    val accent by animateColorAsState(target.accent, tween(700), label = "accent")
    val tint = Tint(base, lift, accent)

    LaunchedEffect(track.id) { ui.loadLyrics(track) }
    val loaded = (ui.lyrics as? Load.Ready)?.value
    val lyrics = loaded?.lyrics; val offset = loaded?.offsetMs ?: 0

    suspend fun settle(to: Float, velocity: Float = 0f) = open.animateTo(to, spring(dampingRatio = if (to == 1f) .86f else .92f, stiffness = 320f), velocity)
    LaunchedEffect(ui.openPlayer) { if (ui.openPlayer > 0) settle(1f) }
    LaunchedEffect(ui.closePlayer) { if (ui.closePlayer > 0) settle(0f) }
    val isOpen by remember { derivedStateOf { open.value > .5f } }
    PredictiveBackHandler(isOpen) { events ->
        try { events.collect { open.snapTo(1f - it.progress * .25f) }; settle(0f) } catch (e: CancellationException) { scope.launch { settle(1f) }; throw e }
    }
    val view = LocalView.current
    LaunchedEffect(isOpen, darkTheme) {
        (view.context as? Activity)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !darkTheme && !isOpen; isAppearanceLightNavigationBars = !darkTheme && !isOpen } }
    }
    // Following along with lyrics shouldn't let the screen go dark.
    DisposableEffect(isOpen, pane, player.playing) { view.keepScreenOn = isOpen && pane == Pane.Lyrics && player.playing; onDispose { view.keepScreenOn = false } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val top = bars.getTop(density).toFloat(); val bottom = bars.getBottom(density).toFloat()
        fun px(d: Dp) = with(density) { d.toPx() }
        val wide = maxHeight < 560.dp
        val under = NavHeight + 6.dp + if (glass != null) GlassLift else 0.dp
        val mini = Rect(px(8.dp), h - bottom - px(under + MiniHeight), w - px(8.dp), h - bottom - px(under))
        val full = Rect(0f, 0f, w, h)
        val travel = mini.top

        val shift = remember { Animatable(if (pane == Pane.Art) 0f else 1f) }
        LaunchedEffect(pane) { shift.animateTo(if (pane == Pane.Art) 0f else 1f, spring(dampingRatio = .84f, stiffness = 300f)) }

        // Where the cover sits: in the mini bar, large, and beside the title above lyrics.
        val controls = px(if (wide) 0.dp else 296.dp) + bottom
        val stageTop = top + px(60.dp); val stageBottom = h - controls
        val stageW = if (wide) w * .46f else w
        val art = minOf(stageW - px(48.dp), stageBottom - stageTop - px(if (wide) 20.dp else 24.dp)).coerceAtLeast(px(80.dp))
        val artMini = Rect(Offset(mini.left + px(8.dp), mini.top + px(8.dp)), Size(px(48.dp), px(48.dp)))
        val artBig = Rect(Offset((stageW - art) / 2, stageTop + (stageBottom - stageTop - art) / 2), Size(art, art))
        val artSmall = Rect(Offset(px(24.dp), stageTop), Size(px(56.dp), px(56.dp)))

        val drag = rememberDraggableState { d -> scope.launch { open.snapTo((open.value - d / travel).coerceIn(0f, 1f)) } }
        // As glass, the bar is its own pane; the full player fades in over it as it opens.
        val resting by remember { derivedStateOf { open.value < .3f } }
        if (glass != null && resting) Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(mini.left.roundToInt(), mini.top.roundToInt()) }.size(with(density) { mini.width.toDp() }, MiniHeight)
            .glass(glass, RoundedCornerShape(22.dp), tint.lift.copy(alpha = if (darkTheme) .7f else .86f)))
        val stage = rememberBehind()
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val t = open.value.coerceIn(0f, 1f)
                    shape = Window(mix(mini, full, t), px(if (glass != null) 22.dp else 18.dp) * (1 - t)); clip = true
                }
                .drawBehind {
                    if (glass == null || open.value > 0f) drawRect(Brush.verticalGradient(listOf(tint.lift, tint.base), endY = size.height * .85f), alpha = if (glass == null) 1f else (open.value * 5).coerceIn(0f, 1f))
                    if (open.value < 1f && glass == null) drawRect(tint.lift.copy(alpha = 1f - open.value))
                }
                .draggable(drag, Orientation.Vertical, onDragStopped = { v ->
                    val to = if (abs(v) > 900f) (if (v < 0) 1f else 0f) else if (open.value > .5f) 1f else 0f
                    scope.launch { settle(to, -v / travel) }
                })
        ) {
            val showFull by remember { derivedStateOf { open.value > .02f } }
            val showMini by remember { derivedStateOf { open.value < .5f } }

            // The cover, blown up and blurred, gives the glass controls something to look through to.
            if (showFull && glass != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((open.value - .1f) / .6f).coerceIn(0f, 1f) }.seenThrough(stage)) {
                if (prefs.playerFromCover && canBlur) Cover(track.art, Modifier.fillMaxSize().blur(48.dp), 120, androidx.compose.ui.graphics.RectangleShape)
                Box(Modifier.fillMaxSize().background(if (prefs.playerFromCover && canBlur) Brush.verticalGradient(listOf(tint.base.copy(alpha = .5f), tint.base.copy(alpha = .72f))) else Brush.verticalGradient(listOf(tint.lift, tint.base))))
            }

            if (showFull) CompositionLocalProvider(LocalGlass provides stage.takeIf { glass != null }) { Box(Modifier.fillMaxSize().graphicsLayer { val t = ((open.value - .35f) / .65f).coerceIn(0f, 1f); alpha = t; translationY = (1 - t) * px(60.dp) }) {
                Row(Modifier.fillMaxWidth().padding(top = with(density) { top.toDp() }).height(56.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    TintButton(Icons.Rounded.KeyboardArrowDown, "Close player", tint) { scope.launch { settle(0f) } }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!track.isOwn) VideoSwitch(player.wantsVideo, tint) { player.chooseVideo(it); if (player.wantsVideo) pane = Pane.Art }
                        SleepNote(Modifier, tint)
                    }
                    if (pane == Pane.Lyrics) TintButton(Icons.Rounded.Tune, "Lyrics options", tint, onClick = onLyricsOptions)
                    TintButton(Icons.Rounded.MoreVert, "Song options", tint) { ui.menu = MenuTarget(track) }
                }

                val headerH = if (wide) 0.dp else 72.dp
                if (pane != Pane.Art || shift.isRunning) Column(
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(0, stageTop.roundToInt()) }
                        .width(with(density) { stageW.toDp() }).height(with(density) { (stageBottom - stageTop).toDp() } + if (wide) 0.dp else 60.dp) // The title moves up here, freeing its row.
                        .graphicsLayer { alpha = ((shift.value - .4f) / .6f).coerceIn(0f, 1f); translationY = (1 - shift.value) * px(40.dp) }
                ) {
                    if (!wide) Row(Modifier.fillMaxWidth().height(headerH).padding(start = 94.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
                        Names(track, tint, Modifier.weight(1f).height(56.dp), small = true)
                        LikeButton(track, tint)
                    }
                    Box(Modifier.weight(1f)) {
                        if (pane == Pane.Queue) QueueView(tint) else if (pane == Pane.Comments) CommentsView(track, tint, Modifier.fillMaxSize()) else
                            LyricsView(ui.lyrics, { player.positionMs }, player.playing, tint, player::seekTo, { ui.loadLyrics(track, true) }, onLyricsOptions, onSync, Modifier.fillMaxSize())
                    }
                }

                Column(
                    (if (wide) Modifier.align(Alignment.BottomEnd).fillMaxWidth(.54f).padding(end = 12.dp) else Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                        .padding(bottom = with(density) { bottom.toDp() }).widthIn(max = 640.dp)
                ) {
                    Row(Modifier.fillMaxWidth().height(if (wide) 60.dp else 64.dp).padding(start = 24.dp, end = 12.dp)
                        .graphicsLayer { if (!wide) alpha = (1 - shift.value * 2).coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
                        if (wide || pane == Pane.Art) { Names(track, tint, Modifier.weight(1f)); LikeButton(track, tint) }
                    }
                    SeekBar({ player.positionMs }, player.playing, player.durationMs, lyrics, offset, tint, player::seekTo, Modifier.padding(horizontal = 24.dp))
                    Transport(tint, Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PaneTab("Lyrics", Icons.Rounded.Lyrics, pane == Pane.Lyrics, tint, Modifier.weight(1f)) { pane = if (pane == Pane.Lyrics) Pane.Art else Pane.Lyrics }
                        PaneTab("Up next", Icons.AutoMirrored.Rounded.QueueMusic, pane == Pane.Queue, tint, Modifier.weight(1f)) { pane = if (pane == Pane.Queue) Pane.Art else Pane.Queue }
                        PaneTab("Comments", Icons.Rounded.ChatBubbleOutline, pane == Pane.Comments, tint, Modifier.weight(1f)) { pane = if (pane == Pane.Comments) Pane.Art else Pane.Comments }
                    }
                }
            } }

            // The video takes the cover's place while the cover is what would be showing.
            val started = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            val watching = player.wantsVideo && !track.isOwn && isOpen && pane == Pane.Art && started
            LaunchedEffect(watching, track.id) { if (watching) player.findVideo() }
            val picture = player.picture.takeIf { watching }
            if (watching) {
                DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
                val ratio = picture ?: (16f / 9); val roomW = stageW - (if (wide) px(24.dp) else 0f); val roomH = stageBottom - stageTop
                val vw = minOf(roomW, roomH * ratio); val vh = vw / ratio
                androidx.compose.ui.viewinterop.AndroidView({ android.view.TextureView(it).also(player::watch) },
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(((stageW - vw) / 2).roundToInt(), (stageTop + (roomH - vh) / 2).roundToInt()) }
                        .size(with(density) { vw.toDp() }, with(density) { vh.toDp() }).graphicsLayer { alpha = if (player.picture != null) ((open.value - .5f) * 2).coerceIn(0f, 1f) else 0f }
                        .semantics { contentDescription = "Music video" },
                    onRelease = { player.watch(null) })
            }
            val covered by animateFloatAsState(if (picture != null) 0f else 1f, tween(250), label = "covered")

            // The cover, above everything. Swipe it sideways to change song.
            val slide = remember { Animatable(0f) }
            val span = art + px(28.dp)
            suspend fun skip(forward: Boolean, velocity: Float) {
                if (player.neighbour(forward) == null) { slide.animateTo(0f, spring(.6f, 400f), velocity); return }
                haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                slide.animateTo(if (forward) -span else span, spring(1f, 600f), velocity)
                if (forward) player.next() else player.previous(force = true)
                slide.snapTo(0f)
            }
            val artSize = with(density) { art.toDp() }
            Box(Modifier.size(artSize)
                .graphicsLayer {
                    val t = open.value.coerceIn(0f, 1f)
                    val r = mix(artMini, mix(artBig, artSmall, if (wide) 0f else shift.value), t)
                    transformOrigin = TransformOrigin(0f, 0f); translationX = r.left; translationY = r.top; scaleX = r.width / art; scaleY = scaleX
                    alpha = covered * if (wide) 1 - shift.value * t else 1f
                }
                .draggable(rememberDraggableState { d -> scope.launch { slide.snapTo(slide.value + d) } }, Orientation.Horizontal, enabled = isOpen && pane == Pane.Art, onDragStopped = { v ->
                    val go = slide.value + v * .15f
                    if (abs(go) > span * .35f) skip(go < 0, v) else slide.animateTo(0f, spring(.7f, 400f), v)
                })
                .clearAndSetSemantics {}
            ) {
                val radius = remember { derivedStateOf {
                    val t = open.value.coerceIn(0f, 1f); val s = mix(artMini, mix(artBig, artSmall, shift.value), t).width / art
                    lerp(10f, lerp(16f, 10f, shift.value), t) / s
                } }
                val quiet by animateFloatAsState(if (player.playing) 1f else .93f, spring(.55f, 200f), label = "quiet")
                listOf(-1 to player.neighbour(false), 0 to track, 1 to player.neighbour(true)).forEach { (side, t) ->
                    if (t != null && (side == 0 || slide.value != 0f)) key(side) {
                        Cover(t.art, Modifier.fillMaxSize().graphicsLayer {
                            translationX = slide.value + side * span
                            val s = lerp(1f, quiet, open.value.coerceIn(0f, 1f) * (1 - shift.value)); scaleX = s; scaleY = s
                        }, 960, RoundedCornerShape(radius.value.dp))
                        // A small copy for the mini bar: the big one turns jagged when shrunk that far.
                        if (side == 0 && showMini) Cover(t.art, Modifier.fillMaxSize().graphicsLayer { translationX = slide.value; alpha = (1 - open.value * 3).coerceIn(0f, 1f) }, 160, RoundedCornerShape(radius.value.dp))
                    }
                }
            }

            if (showMini) MiniContent(track, lyrics, offset, tint, Modifier.offset { androidx.compose.ui.unit.IntOffset(mini.left.roundToInt(), mini.top.roundToInt()) }
                .width(with(density) { mini.width.toDp() }).height(MiniHeight).graphicsLayer { alpha = (1 - open.value * 3).coerceIn(0f, 1f) }
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open player", enabled = !isOpen) { scope.launch { settle(1f) } })
        }
    }
}

@Composable
private fun rememberSaveablePane() = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Pane.Art) }

@Composable
private fun MiniContent(track: Track, lyrics: Lyrics?, offset: Int, tint: Tint, modifier: Modifier) {
    val player = LocalUi.current.player; val haptic = LocalHapticFeedback.current
    // The words being sung right now take the artist's place.
    var line by remember(track.id, lyrics) { mutableStateOf<String?>(null) }
    LaunchedEffect(lyrics, player.playing, offset) {
        while (true) {
            line = lyrics?.takeIf { it.synced }?.let { l -> l.lines.getOrNull(l.indexAt(player.positionMs + offset))?.text?.ifBlank { null } }
            if (!player.playing) break; delay(150)
        }
    }
    var slid by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(slid, spring(.7f, 600f), label = "slid")
    Box(modifier.draggable(rememberDraggableState { slid = (slid + it * .6f).coerceIn(-220f, 220f) }, Orientation.Horizontal, onDragStopped = { v ->
        if (abs(slid) > 90 || abs(v) > 1500) { haptic.performHapticFeedback(HapticFeedbackType.GestureEnd); if (slid + v * .1f < 0) player.next() else player.previous(true) }
        slid = 0f
    })) {
        Row(Modifier.fillMaxSize().padding(start = 68.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).graphicsLayer { translationX = shown; alpha = 1 - abs(shown) / 320f }) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, color = tint.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(line ?: track.artistLine, transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "line") {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = if (it == line) tint.accent else tint.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                }
            }
            PlayIcon(tint, 26.dp)
            TintButton(Icons.Rounded.SkipNext, "Next", tint) { player.next() }
        }
        var part by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(player.playing, track.id) { while (true) { part = if (player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f; if (!player.playing) break; delay(400) } }
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp).fillMaxWidth().height(2.dp).drawBehind { drawRect(tint.faint); drawRect(tint.accent, size = Size(size.width * part.coerceIn(0f, 1f), size.height)) })
    }
}

@Composable
private fun PlayIcon(tint: Tint, size: Dp) {
    val player = LocalUi.current.player
    TintButton(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.playing) "Pause" else "Play", tint, size) { player.toggle() }
}

@Composable
fun TintButton(icon: ImageVector, label: String, tint: Tint, size: Dp = 24.dp, on: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, interactionSource = source, modifier = Modifier.press(source, .82f)) { Icon(icon, label, Modifier.size(size), tint = if (on) tint.accent else tint.ink) }
}

@Composable
private fun Names(track: Track, tint: Tint, modifier: Modifier, small: Boolean = false) {
    val ui = LocalUi.current
    AnimatedContent(track, modifier, transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(120)) }, contentKey = { it.id }, label = "names") { t ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
            Text(t.title, style = if (small) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, color = tint.ink, maxLines = 1, modifier = Modifier.basicMarquee(iterations = 2, initialDelayMillis = 2500))
            val artist = t.artists.firstOrNull { it.id != null }
            Text(t.artistLine, style = MaterialTheme.typography.bodyLarge, color = tint.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable(enabled = artist != null, onClickLabel = "Go to artist") { ui.navigate("artist/${artist!!.id}"); ui.closePlayer++ })
        }
    }
}

@Composable
private fun LikeButton(track: Track, tint: Tint) {
    val ui = LocalUi.current; val liked = track.id in ui.likedIds; val haptic = LocalHapticFeedback.current
    val pop = remember { Animatable(1f) }; val scope = rememberCoroutineScope()
    IconButton({
        haptic.performHapticFeedback(if (liked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        ui.toggleLike(track); scope.launch { pop.snapTo(.7f); pop.animateTo(1f, spring(.35f, 500f)) }
    }) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Unlike" else "Like", Modifier.size(27.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = if (liked) tint.accent else tint.ink)
    }
}

@Composable
private fun Transport(tint: Tint, modifier: Modifier) {
    val player = LocalUi.current.player; val haptic = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth().height(80.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TintButton(Icons.Rounded.Shuffle, if (player.shuffled) "Turn shuffle off" else "Shuffle", tint, on = player.shuffled) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); player.toggleShuffle() }
        TintButton(Icons.Rounded.SkipPrevious, "Previous", tint, 40.dp) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); player.previous() }
        val source = remember { MutableInteractionSource() }
        val corner by animateDpAsState(if (player.playing) 24.dp else 38.dp, spring(.5f, 400f), label = "corner")
        Box(
            Modifier.press(source, .9f).size(76.dp).then(LocalGlass.current?.let { Modifier.glass(it, RoundedCornerShape(corner), tint.accent.copy(alpha = .78f), overPage = false) } ?: Modifier.clip(RoundedCornerShape(corner)).background(tint.accent))
                .clickable(source, ripple(color = tint.base)) { haptic.performHapticFeedback(HapticFeedbackType.Confirm); player.toggle() }
                .semantics { contentDescription = if (player.playing) "Pause" else "Play" }, Alignment.Center
        ) {
            if (player.buffering) CircularProgressIndicator(Modifier.size(30.dp), color = tint.base, strokeWidth = 3.dp)
            else Icon(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(40.dp), tint = tint.base)
        }
        TintButton(Icons.Rounded.SkipNext, "Next", tint, 40.dp) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); player.next() }
        val (icon, label) = when (player.repeat) {
            M3Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne to "Repeating this song"
            M3Player.REPEAT_MODE_ALL -> Icons.Rounded.Repeat to "Repeating the queue"
            else -> Icons.Rounded.Repeat to "Repeat"
        }
        TintButton(icon, label, tint, on = player.repeat != M3Player.REPEAT_MODE_OFF) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); player.cycleRepeat() }
    }
}

@Composable
private fun PaneTab(label: String, icon: ImageVector, on: Boolean, tint: Tint, modifier: Modifier, onClick: () -> Unit) {
    val fill by animateColorAsState(if (on) tint.ink else tint.faint, label = "tab"); val ink by animateColorAsState(if (on) tint.base else tint.ink, label = "tabInk")
    val source = remember { MutableInteractionSource() }
    val pane = LocalGlass.current
    Row(modifier.press(source).height(44.dp).then(if (pane != null) Modifier.glass(pane, CircleShape, if (on) fill.copy(alpha = .88f) else fill.copy(alpha = fill.alpha * .7f), overPage = false) else Modifier.clip(CircleShape).background(fill)).clickable(source, null, onClick = onClick).semantics { this.contentDescription = if (on) "Hide $label" else "Show $label" }, Arrangement.Center, Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = ink); Text(label, Modifier.padding(start = 6.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, softWrap = false)
    }
}

/** Song or music video, for whatever is playing. */
@Composable
private fun VideoSwitch(video: Boolean, tint: Tint, onChoose: (Boolean) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(Modifier.height(36.dp).clip(CircleShape).background(tint.faint).padding(3.dp).selectableGroup()) {
        listOf("Audio" to false, "Video" to true).forEach { (label, mine) ->
            val on = video == mine
            val fill by animateColorAsState(if (on) tint.ink else Color.Transparent, label = "switch"); val ink by animateColorAsState(if (on) tint.base else tint.ink, label = "switchInk")
            Box(Modifier.fillMaxHeight().clip(CircleShape).background(fill).selectable(on, role = androidx.compose.ui.semantics.Role.Tab) { if (!on) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onChoose(mine) } }.padding(horizontal = 18.dp), Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }
    }
}

@Composable
private fun SleepNote(modifier: Modifier, tint: Tint) {
    val player = LocalUi.current.player
    var text by remember { mutableStateOf("") }
    LaunchedEffect(player.sleepAt, player.sleepAtTrackEnd) {
        while (true) {
            val at = player.sleepAt
            text = when { player.sleepAtTrackEnd -> "Sleeping after this song"; at != null -> "Sleeping in ${clock(at - android.os.SystemClock.elapsedRealtime())}"; else -> "" }
            if (at == null) break; delay(500)
        }
    }
    Box(modifier, Alignment.Center) { if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.labelMedium, color = tint.soft) }
}
