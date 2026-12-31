package hub.nulls.nulltone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import hub.nulls.nulltone.data.LyricsRepo
import hub.nulls.nulltone.lyrics.Line
import kotlinx.coroutines.delay

private val LyricStyle = TextStyle(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.01).em)

@Composable
fun LyricsView(state: Load<LyricsRepo.Loaded>, position: () -> Long, playing: Boolean, tint: Tint, onSeek: (Long) -> Unit, onRetry: () -> Unit, onFind: () -> Unit, onSync: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        Load.Busy -> Column(modifier.padding(horizontal = 24.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val a = pulse()
            listOf(.7f, .9f, .5f, .8f, .6f).forEach { Box(Modifier.fillMaxWidth(it).height(22.dp).graphicsLayer { alpha = a.value }.background(tint.faint, CircleShape)) }
        }
        is Load.Failed -> PaneNote("Couldn't get lyrics", state.reason, tint, modifier, "Try again" to onRetry)
        is Load.Ready -> {
            val l = state.value.lyrics
            when {
                l == null -> PaneNote("No lyrics yet", "None of your sources have this song. You can search by hand, or type them in and sync them yourself.", tint, modifier, "Search" to onFind, "Write them" to onSync)
                l.synced -> SyncedLyrics(l.lines, { l.indexAt(it) }, l::endOf, { position() + state.value.offsetMs }, playing, tint, l.source, modifier) { onSeek(it - state.value.offsetMs) }
                else -> LazyColumn(modifier.fadeEdges(), contentPadding = PaddingValues(24.dp, 28.dp, 24.dp, 80.dp)) {
                    item {
                        Row(Modifier.padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Not synced", style = MaterialTheme.typography.labelLarge, color = tint.soft)
                            TextButton(onSync, colors = ButtonDefaults.textButtonColors(contentColor = tint.accent)) { Text("Sync it yourself") }
                        }
                    }
                    itemsIndexed(l.lines) { _, line -> Text(line.text, style = LyricStyle.copy(fontSize = 21.sp, lineHeight = 29.sp, fontWeight = FontWeight(600)), color = tint.ink.copy(alpha = .9f)) }
                    item { Source(l.source, tint) }
                }
            }
        }
    }
}

@Composable
fun PaneNote(title: String, body: String, tint: Tint, modifier: Modifier, vararg actions: Pair<String, () -> Unit>) {
    Column(modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = LyricStyle, color = tint.ink)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = tint.soft, modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            actions.forEachIndexed { i, (label, act) ->
                Button(act, colors = ButtonDefaults.buttonColors(containerColor = if (i == 0) tint.accent else tint.faint, contentColor = if (i == 0) tint.base else tint.ink)) { Text(label) }
            }
        }
    }
}

@Composable
private fun Source(name: String, tint: Tint) = Text("Lyrics: $name", style = MaterialTheme.typography.labelMedium, color = tint.soft, modifier = Modifier.padding(top = 32.dp))

fun Modifier.fadeEdges() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0f to Color.Transparent, .07f to Color.Black, .84f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

@Composable
private fun SyncedLyrics(
    lines: List<Line>, indexAt: (Long) -> Int, endOf: (Int) -> Long, now: () -> Long, playing: Boolean, tint: Tint, source: String, modifier: Modifier, onSeek: (Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var current by remember(lines) { mutableIntStateOf(indexAt(now())) }
    val list = rememberLazyListState((current - 1).coerceAtLeast(0))
    var following by remember(lines) { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }

    var clock by remember { mutableLongStateOf(now()) }
    LaunchedEffect(lines, playing) { while (true) { clock = now(); current = indexAt(clock); delay(if (playing) 40 else 150) } }

    // Reading ahead stops the scroll following for a moment, then it picks up again.
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) { following = false; touched++ } } }
    LaunchedEffect(touched, playing) { if (!following && playing) { delay(4000); following = true } }

    LaunchedEffect(current, following) {
        if (!following) return@LaunchedEffect
        val target = current.coerceAtLeast(0)
        val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        val anchor = list.layoutInfo.viewportSize.height * .28f
        if (seen != null) list.animateScrollBy(seen.offset - anchor, spring(dampingRatio = .9f, stiffness = 90f))
        else { list.scrollToItem(target, -anchor.toInt()) }
    }

    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().fadeEdges(), list, contentPadding = PaddingValues(top = 40.dp, bottom = 360.dp)) {
            itemsIndexed(lines) { i, line ->
                val active = i == current
                val near by animateFloatAsState(if (active) 1f else 0f, spring(dampingRatio = .75f, stiffness = 260f), label = "line")
                if (line.text.isBlank()) Interlude(active, i < current, { ((clock - line.startMs).toFloat() / (endOf(i) - line.startMs)).coerceIn(0f, 1f) }, long = endOf(i) - line.startMs > 3500 && i < lines.lastIndex, tint)
                else {
                    val press = remember { MutableInteractionSource() }
                    Box(
                        Modifier.fillMaxWidth().semantics { selected = active }
                            .clickable(press, null) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); following = true; onSeek(line.startMs) }
                            .press(press, .97f).padding(horizontal = 24.dp, vertical = 9.dp)
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0f, .5f)
                                val s = .94f + .06f * near; scaleX = s; scaleY = s
                                alpha = if (following) (if (i < current) .3f else .42f) + (1f - if (i < current) .3f else .42f) * near else .75f + .25f * near
                            }
                    ) {
                        if (active && line.words.isNotEmpty()) {
                            var word by remember { mutableIntStateOf(0) }
                            LaunchedEffect(line) { snapshotFlow { line.words.indexOfLast { it.startMs <= clock } }.collect { word = it } }
                            Text(buildAnnotatedString { line.words.forEachIndexed { n, w -> withStyle(SpanStyle(tint.ink.copy(alpha = if (n <= word) 1f else .4f))) { append(w.text) } } }, style = LyricStyle)
                        } else Text(line.text, style = LyricStyle, color = tint.ink)
                    }
                }
            }
            item { Box(Modifier.padding(horizontal = 24.dp)) { Source(source, tint) } }
        }
        AnimatedVisibility(!following, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), enter = fadeIn() + scaleIn(initialScale = .8f), exit = fadeOut() + scaleOut(targetScale = .8f)) {
            Button({ following = true }, colors = ButtonDefaults.buttonColors(containerColor = tint.ink, contentColor = tint.base)) {
                Icon(Icons.Rounded.CenterFocusStrong, null, Modifier.size(18.dp)); Text("Back to the song", Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Three dots that fill as an instrumental stretch runs out, so you know when to come in, then fade away as the singing starts. */
@Composable
private fun Interlude(active: Boolean, over: Boolean, progress: () -> Float, long: Boolean, tint: Tint) {
    if (!long) { Spacer(Modifier.height(20.dp)); return }
    val shown by animateFloatAsState(if (over) 0f else 1f, tween(450), label = "dots")
    Canvas(Modifier.padding(horizontal = 24.dp, vertical = 18.dp).size(72.dp, 14.dp).graphicsLayer { alpha = shown; val s = .7f + .3f * shown; scaleX = s; scaleY = s }.clip(CircleShape)) {
        val p = if (over) 3f else if (active) progress() * 3 else 0f; val r = size.height / 2
        for (i in 0..2) drawCircle(tint.ink.copy(alpha = .25f + .75f * (p - i).coerceIn(0f, 1f)), r * (.72f + .28f * (p - i).coerceIn(0f, 1f)), Offset(r + i * r * 3.4f, r))
    }
}
