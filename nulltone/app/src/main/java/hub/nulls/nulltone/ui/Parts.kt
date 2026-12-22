package hub.nulls.nulltone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import hub.nulls.nulltone.App
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.data.artAt
import kotlinx.coroutines.launch

@Composable
fun Cover(url: String?, modifier: Modifier = Modifier, px: Int = 240, shape: Shape = RoundedCornerShape(8.dp)) {
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        if (url == null) Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.fillMaxSize(.4f))
        // Downloads keep their cover in one size only, so that's the one to ask for without a connection.
        else AsyncImage(remember(url, px) { artAt(url, if (App.instance.online()) px else 720) }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Gives under the finger, then springs back. */
fun Modifier.press(source: MutableInteractionSource, depth: Float = .95f): Modifier = composed {
    val down by source.collectIsPressedAsState()
    val s = animateFloatAsState(if (down) depth else 1f, spring(dampingRatio = .5f, stiffness = 700f), label = "press")
    graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/** Three bars that move while music plays and rest when it doesn't. */
@Composable
fun Bars(moving: Boolean, color: Color, modifier: Modifier = Modifier) {
    val phases = if (moving) {
        val t = rememberInfiniteTransition(label = "bars")
        listOf(420, 560, 480).map { t.animateFloat(.25f, 1f, infiniteRepeatable(tween(it, easing = LinearEasing), RepeatMode.Reverse), label = "bar") }
    } else null
    Canvas(modifier) {
        val w = size.width / 5
        for (i in 0..2) {
            val h = size.height * (phases?.get(i)?.value ?: .3f); val x = w / 2 + i * w * 2
            drawLine(color, Offset(x, size.height - w / 2), Offset(x, (size.height - h).coerceAtMost(size.height - w / 2)), w, StrokeCap.Round)
        }
    }
}

/**
 * A song in a list. Tap plays, long-press opens the menu, and dragging it right queues it next.
 */
@Composable
fun TrackRow(
    track: Track, onClick: () -> Unit, modifier: Modifier = Modifier,
    number: Int? = null, subtitle: String = track.artistLine, active: Boolean = LocalUi.current.isCurrent(track),
    onMenu: () -> Unit = LocalUi.current.run { { menu = MenuTarget(track) } }, trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val ui = LocalUi.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val slide = remember { Animatable(0f) }
    val reach = with(LocalDensity.current) { 76.dp.toPx() }
    var armed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        if (slide.value > 1f) Row(Modifier.matchParentSize().padding(start = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.QueuePlayNext, null, tint = if (armed) colors.primary else colors.outline,
                modifier = Modifier.graphicsLayer { val s = (slide.value / reach).coerceIn(0f, 1f); alpha = s; scaleX = .6f + .4f * s; scaleY = scaleX })
        }
        Row(
            Modifier.fillMaxWidth().graphicsLayer { translationX = slide.value }
                .draggable(rememberDraggableState { d ->
                    // Resists more the further it goes.
                    val next = (slide.value + d * (1f - (slide.value / (reach * 2.2f))).coerceIn(.1f, 1f)).coerceAtLeast(0f)
                    scope.launch { slide.snapTo(next) }
                    if ((next > reach) != armed) { armed = next > reach; if (armed) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                }, Orientation.Horizontal, onDragStopped = {
                    if (armed) ui.player.playNext(listOf(track))
                    armed = false; slide.animateTo(0f, spring(dampingRatio = .7f, stiffness = 500f))
                })
                .combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() }, onLongClickLabel = "Song options", onClick = onClick)
                .heightIn(min = 64.dp).padding(start = 20.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(if (number != null) 28.dp else 48.dp), Alignment.Center) {
                if (number == null) Cover(track.art, Modifier.fillMaxSize(), 160)
                if (active) {
                    if (number == null) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = .5f)))
                    Bars(ui.player.playing, if (number == null) Color.White else colors.primary, Modifier.size(16.dp))
                } else if (number != null) Text("$number", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, color = if (active) colors.primary else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (ui.isDownloaded(track.id)) Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.padding(end = 4.dp).size(14.dp), tint = colors.secondary)
                    if (track.explicit) Icon(Icons.Rounded.Explicit, "Explicit", Modifier.padding(end = 4.dp).size(14.dp), tint = colors.onSurfaceVariant)
                    if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (trailing != null) trailing() else {
                if (track.durationSec > 0) Text(clock(track.durationSec * 1000L), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                IconButton(onMenu) { Icon(Icons.Rounded.MoreVert, "Options for ${track.title}", tint = colors.onSurfaceVariant) }
            }
        }
    }
}

fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 26.dp, bottom = 8.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) TextButton(onAction) { Text(action) }
    }
}

@Composable
fun Tile(title: String, subtitle: String, art: String?, round: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    Column(modifier.press(source).combinedClickable(source, null, onClick = onClick, onLongClick = onLongClick)) {
        Cover(art, Modifier.fillMaxWidth().aspectRatio(1f), 420, if (round) CircleShape else RoundedCornerShape(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun Message(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.secondary)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).widthIn(max = 340.dp))
        if (action != null) Button(onAction, Modifier.padding(top = 18.dp)) { Text(action) }
    }
}

@Composable
fun pulse(): State<Float> = rememberInfiniteTransition(label = "pulse").animateFloat(.45f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulse")

/** Placeholder rows, in the shape of what's coming. */
@Composable
fun GhostRows(n: Int = 8) {
    val a = pulse(); val c = MaterialTheme.colorScheme.surfaceContainerHighest
    Column { repeat(n) { i ->
        Row(Modifier.graphicsLayer { alpha = a.value }.height(64.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(c, RoundedCornerShape(8.dp)))
            Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size((130 + i * 37 % 90).dp, 12.dp).background(c, CircleShape)); Box(Modifier.size((70 + i * 23 % 60).dp, 10.dp).background(c, CircleShape))
            }
        }
    } }
}

@Composable
fun GhostShelf() {
    val a = pulse(); val c = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.graphicsLayer { alpha = a.value }) {
        Box(Modifier.padding(start = 20.dp, top = 38.dp, bottom = 16.dp).size(150.dp, 16.dp).background(c, CircleShape))
        Row(Modifier.padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(3) { Box(Modifier.requiredSize(148.dp).background(c, RoundedCornerShape(12.dp))) } }
    }
}

@Composable
fun MenuItem(icon: ImageVector, label: String, detail: String? = null, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint)
        Column(Modifier.padding(start = 20.dp).weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
        actions()
    }
}
