package hub.nulls.nulltone.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

@Composable
fun QueueView(tint: Tint) {
    val player = LocalUi.current.player; val haptic = LocalHapticFeedback.current; val scope = rememberCoroutineScope()
    val list = rememberLazyListState((player.index - 1).coerceAtLeast(0))
    // Rearranged locally while a row is held, then handed to the player once on release.
    var items by remember { mutableStateOf(player.queue) }
    var held by remember { mutableStateOf<Long?>(null) }
    var from by remember { mutableIntStateOf(0) }
    var lift by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player.queue) { if (held == null) items = player.queue }
    val playingUid = player.queue.getOrNull(player.index)?.uid

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val left = player.queue.drop(player.index + 1)
            val minutes = left.sumOf { it.track.durationSec } / 60
            Text(if (left.isEmpty()) "Nothing after this" else "${left.size} to come" + if (minutes > 0) ", $minutes min" else "", style = MaterialTheme.typography.labelLarge, color = tint.soft, modifier = Modifier.weight(1f))
            if (left.isNotEmpty()) TextButton(player::clearUpcoming, colors = ButtonDefaults.textButtonColors(contentColor = tint.accent)) { Text("Clear") }
        }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(items, key = { _, it -> it.uid }) { i, item ->
                val mine = held == item.uid; val active = item.uid == playingUid
                val round by animateDpAsState(if (mine) 14.dp else 0.dp, label = "round")
                Row(
                    Modifier.then(if (mine) Modifier.zIndex(1f).graphicsLayer { translationY = lift; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem())
                        .fillMaxWidth().clip(RoundedCornerShape(round)).background(if (mine) tint.lift else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { player.jumpTo(i) }.graphicsLayer { alpha = if (i < player.index && !mine) .5f else 1f }
                        .semantics { customActions = listOf(
                            CustomAccessibilityAction("Move up") { if (i > 0) player.move(i, i - 1); true }, CustomAccessibilityAction("Move down") { if (i < items.lastIndex) player.move(i, i + 1); true }) }
                        .height(60.dp).padding(start = 24.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp), Alignment.Center) {
                        Cover(item.track.art, Modifier.fillMaxSize(), 160)
                        if (active) { Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(tint.base.copy(alpha = .6f))); Bars(player.playing, tint.accent, Modifier.size(16.dp)) }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(item.track.title, style = MaterialTheme.typography.titleMedium, color = if (active) tint.accent else tint.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.track.artistLine, style = MaterialTheme.typography.bodySmall, color = tint.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!active) IconButton({ player.remove(i) }) { Icon(Icons.Rounded.Close, "Remove ${item.track.title}", Modifier.size(20.dp), tint = tint.soft) }
                    Box(Modifier.size(48.dp).pointerInput(item.uid) {
                        detectDragGestures(
                            onDragStart = { held = item.uid; from = items.indexOfFirst { it.uid == item.uid }; lift = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onDragEnd = { val to = items.indexOfFirst { it.uid == item.uid }; held = null; lift = 0f; if (to >= 0 && to != from) player.move(from, to) },
                            onDragCancel = { held = null; lift = 0f; items = player.queue },
                        ) { change, d ->
                            change.consume(); lift += d.y
                            val at = items.indexOfFirst { it.uid == item.uid }; val h = size.height * 60f / 48f
                            val to = if (lift > h * .6f) at + 1 else if (lift < -h * .6f) at - 1 else at
                            if (to != at && to in items.indices) {
                                items = items.toMutableList().apply { add(to, removeAt(at)) }; lift += (at - to) * h
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                            // Nudge the list when held near an edge.
                            val info = list.layoutInfo; val me = info.visibleItemsInfo.firstOrNull { it.key == item.uid }
                            if (me != null) { val y = me.offset + lift
                                if (y < h * .5f) scope.launch { lift += list.scrollBy(-h * .2f) } else if (y + h > info.viewportEndOffset - h * .5f) scope.launch { lift += list.scrollBy(h * .2f) } }
                        }
                    }, Alignment.Center) { Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = tint.soft) }
                }
            }
        }
    }
}
