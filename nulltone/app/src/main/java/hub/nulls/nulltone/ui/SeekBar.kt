package hub.nulls.nulltone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hub.nulls.nulltone.lyrics.Lyrics
import kotlinx.coroutines.delay

/** Where singing happens, as pairs of start and end times. */
fun sungSpans(l: Lyrics?): List<LongRange> {
    if (l == null || !l.synced) return emptyList()
    return l.lines.mapIndexedNotNull { i, line ->
        // A line rarely takes more than its words need; the rest of a long wait is music.
        if (line.text.isBlank()) null else line.startMs..minOf(l.endOf(i), line.startMs + 1500 + line.text.length * 110L)
    }
}

/**
 * The song as its lyrics: a thick stroke for every sung line, a thin one where it's only music.
 * While dragging, it shows the words you'd land on.
 */
@Composable
fun SeekBar(position: () -> Long, playing: Boolean, durationMs: Long, lyrics: Lyrics?, offsetMs: Int, tint: Tint, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val spans = remember(lyrics) { sungSpans(lyrics) }
    val haptic = LocalHapticFeedback.current
    var drag by remember { mutableStateOf<Float?>(null) }
    /** Holds the target after release until the player catches up, so the bar never jumps back. */
    var settling by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val duration by rememberUpdatedState(durationMs.coerceAtLeast(1))
    val seek by rememberUpdatedState(onSeek)
    val grow by animateFloatAsState(if (drag != null) 1f else 0f, spring(dampingRatio = .6f, stiffness = 500f), label = "grow")

    // The player doesn't announce its position, so ask. The bar moves a few pixels a second; ten looks is plenty.
    var now by remember { mutableLongStateOf(position()) }
    LaunchedEffect(playing) { while (true) { now = position(); delay(if (playing) 100 else 300) } }

    fun shown(): Long {
        drag?.let { return (it * duration).toLong() }
        settling?.let { (target, until) ->
            if (System.currentTimeMillis() < until && kotlin.math.abs(now - target) > 1500) return target
        }
        return now.coerceIn(0, duration)
    }
    val seconds by remember { derivedStateOf { shown() / 1000 } }
    val words by remember(lyrics, offsetMs) { derivedStateOf {
        val at = drag?.let { (it * duration).toLong() } ?: return@derivedStateOf null
        lyrics?.let { l -> l.lines.getOrNull(l.indexAt(at + offsetMs))?.text?.ifBlank { "♪" } }
    } }

    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(22.dp)) {
            words?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = tint.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer { alpha = grow }) }
        }
        Canvas(
            Modifier.fillMaxWidth().height(36.dp)
                .semantics {
                    contentDescription = "Position"; stateDescription = "${clock(seconds * 1000)} of ${clock(duration)}"
                    progressBarRangeInfo = ProgressBarRangeInfo(seconds.toFloat(), 0f..duration / 1000f)
                    setProgress { seek((it * 1000).toLong()); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(); down.consume()
                        fun put(x: Float) { drag = (x / size.width).coerceIn(0f, 1f) }
                        put(down.position.x); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val done = horizontalDrag(down.id) { put(it.position.x); it.consume() }
                        val target = (drag!! * duration).toLong()
                        if (done) { settling = target to System.currentTimeMillis() + 1500; seek(target) }
                        drag = null
                    }
                }
        ) {
            val at = shown().toFloat() / duration * size.width; val mid = size.height / 2
            val thin = 3.dp.toPx(); val thick = (9 + 5 * grow).dp.toPx()
            fun stroke(x0: Float, x1: Float, h: Float) {
                if (x1 <= x0) return
                val r = CornerRadius(h / 2)
                drawRoundRect(tint.ink.copy(alpha = .24f), Offset(x0, mid - h / 2), Size(x1 - x0, h), r)
                if (at > x0) drawRoundRect(tint.accent, Offset(x0, mid - h / 2), Size(minOf(at, x1) - x0, h), r)
            }
            if (spans.isEmpty()) stroke(0f, size.width, (5 + 5 * grow).dp.toPx())
            else {
                val px = size.width / duration; val gap = 1.dp.toPx(); var from = 0f
                for (s in spans) {
                    val x0 = (s.first - offsetMs).coerceAtLeast(0) * px; val x1 = ((s.last - offsetMs) * px).coerceAtMost(size.width) - gap * 2
                    if (x1 <= x0) continue
                    if (x0 - from > gap * 4) stroke(from, x0 - gap * 2, thin)
                    stroke(x0, maxOf(x1, x0 + gap * 2), thick); from = x1 + gap * 2
                }
                stroke(from, size.width, thin)
            }
            val h = (20 + 8 * grow).dp.toPx(); val w = 4.dp.toPx()
            drawRoundRect(tint.ink, Offset((at - w / 2).coerceIn(0f, size.width - w), mid - h / 2), Size(w, h), CornerRadius(w / 2))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(seconds * 1000), style = MaterialTheme.typography.labelMedium, color = tint.soft)
            Text(clock(durationMs), style = MaterialTheme.typography.labelMedium, color = tint.soft)
        }
    }
}
