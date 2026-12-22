package hub.nulls.nulltone.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import hub.nulls.nulltone.app
import hub.nulls.nulltone.data.*
import hub.nulls.nulltone.lyrics.*
import kotlinx.coroutines.*
import java.io.IOException

/** Holds a sync in progress so leaving the app or turning the phone doesn't lose it. */
class SyncState(val track: Track) : androidx.lifecycle.ViewModel() {
    val app = hub.nulls.nulltone.App.instance
    var text by mutableStateOf(""); var ready by mutableStateOf(false); private set
    /** Null until tapped. */
    var times by mutableStateOf<List<Long?>>(emptyList()); private set
    var lines by mutableStateOf<List<String>>(emptyList()); private set
    var tapping by mutableStateOf(false)
    val next get() = times.indexOfFirst { it == null }.let { if (it < 0) lines.size else it }
    val done get() = lines.isNotEmpty() && times.all { it != null }
    private val job = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var stage by mutableStateOf<String?>(null); private set
    private var publishing: Job? = null
    override fun onCleared() = job.cancel()

    init { job.launch {
        val l = try { app.lyrics.load(track).lyrics } catch (e: IOException) { null }
        if (l != null) { text = l.plain.trim(); if (l.synced) { lines = l.lines.map { it.text }; times = l.lines.map { it.startMs }; text = l.plain; tapping = true } }
        ready = true
    } }

    /** Moves from writing to tapping, keeping the times of lines that weren't touched. */
    fun begin() {
        val fresh = text.trim().lines().map { it.trim() }.fold(mutableListOf<String>()) { a, s -> if (s.isNotEmpty() || a.lastOrNull()?.isNotEmpty() == true) a += s; a }
        if (fresh != lines) { val same = fresh.zip(lines).takeWhile { (a, b) -> a == b }.size; times = fresh.indices.map { if (it < same) times.getOrNull(it) else null }; lines = fresh }
        tapping = true
    }
    fun mark(ms: Long) { val i = next; if (i < lines.size) times = times.toMutableList().also { it[i] = maxOf(ms, it.take(i).lastOrNull { t -> t != null } ?: 0) } }
    fun undo(): Long? { val i = next - 1; if (i < 0) return null; times = times.toMutableList().also { it[i] = null }; return times.getOrNull(i - 1) ?: 0 }
    fun redoFrom(i: Int): Long { val from = times.getOrNull(i) ?: times.take(i).lastOrNull { it != null } ?: 0; times = times.mapIndexed { n, t -> if (n >= i) null else t }; return from }
    fun nudge(i: Int, by: Long) { times = times.toMutableList().also { it[i] = ((it[i] ?: return) + by).coerceIn((it.getOrNull(i - 1) ?: 0), it.getOrNull(i + 1) ?: Long.MAX_VALUE) } }
    fun result(): List<Line> = lines.zip(times).mapNotNull { (l, t) -> t?.let { Line(it, l) } }
    fun save(then: () -> Unit) { app.scope.launch { app.lyrics.write(track, result()); app.player.say("Saved. These lyrics show for this song now."); then() } }

    fun publish(s: LyricsSource, title: String, artist: String, album: String, seconds: Int) {
        publishing = job.launch {
            try { app.lyrics.write(track, result()); app.lyrics.client.publish(s, title, artist, album, seconds, result()) { stage = it }; app.player.say("Published to ${s.name}")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { app.player.say("Not published: ${explain(e)}") } finally { stage = null }
        }
    }
    fun cancelPublish() { publishing?.cancel() }
}

/** Write or paste the words, play the song, and tap as each line starts. */
@Composable
fun SyncScreen(track: Track, onBack: () -> Unit) {
    val ui = LocalUi.current; val player = ui.player; val s = viewModel(key = "sync${track.id}") { SyncState(track) }
    var publishing by remember { mutableStateOf(false) }; var leaving by remember { mutableStateOf(false) }
    val untouched = remember(s.ready) { s.lines to s.times }
    val dirty = s.ready && s.lines.isNotEmpty() && (s.lines to s.times) != untouched
    fun back() { if (dirty) leaving = true else onBack() }
    androidx.activity.compose.BackHandler(dirty) { leaving = true }
    DisposableEffect(Unit) { onDispose { player.changeSpeed(1f) } }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(bottom = LocalDock.current)) {
        TopBar(if (s.tapping) "Tap along" else "Words", ::back) {
            if (s.tapping) { TextButton({ s.tapping = false }) { Text("Edit words") }; TextButton({ s.save(onBack) }, enabled = s.done) { Text("Save") } }
        }
        if (!s.ready) { GhostRows(); return@Column }
        if (!s.tapping) {
            OutlinedTextField(s.text, { s.text = it }, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp), placeholder = { Text("Type or paste the lyrics, one line per line.\n\nLeave an empty line where there's a long instrumental part, and the screen will clear for it.") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            Button(s::begin, Modifier.fillMaxWidth().padding(20.dp).height(52.dp), enabled = s.text.isNotBlank()) { Text("Start tapping") }
        } else {
            val list = rememberLazyListState(); val haptic = LocalHapticFeedback.current; val mine = player.current?.id == track.id
            var now by remember { mutableLongStateOf(0) }; var picked by remember { mutableStateOf<Int?>(null) }
            LaunchedEffect(mine) { while (mine) { withFrameMillis { now = player.positionMs }; delay(30) } }
            LaunchedEffect(s.next) { list.animateScrollToItem((s.next - 3).coerceAtLeast(0)) }
            val singing = s.times.indexOfLast { it != null && it <= now }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list) {
                itemsIndexed(s.lines) { i, line ->
                    val t = s.times[i]; val up = i == s.next
                    Column(Modifier.fillMaxWidth().background(if (up) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).clickable { picked = if (picked == i) null else i }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t?.let { "%d:%05.2f".format(it / 60000, it % 60000 / 1000.0) } ?: "–", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(62.dp))
                            Text(line.ifBlank { "♪  clear the screen" }, style = MaterialTheme.typography.titleMedium, color = when { up -> MaterialTheme.colorScheme.onPrimaryContainer; i == singing && mine -> MaterialTheme.colorScheme.primary; t == null -> MaterialTheme.colorScheme.onSurfaceVariant; else -> MaterialTheme.colorScheme.onSurface })
                        }
                        if (picked == i && t != null) Row(Modifier.padding(start = 50.dp)) {
                            TextButton({ s.nudge(i, -100) }) { Text("−0.1 s") }; TextButton({ s.nudge(i, 100) }) { Text("+0.1 s") }
                            TextButton({ player.seekTo((t - 1000).coerceAtLeast(0)) }) { Text("Hear it") }; TextButton({ picked = null; player.seekTo((s.redoFrom(i) - 2500).coerceAtLeast(0)) }) { Text("Redo from here") }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (!mine) Button({ player.play(listOf(track)) }, Modifier.fillMaxWidth().height(60.dp)) { Text("Play this song to start") } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(player::toggle) { Icon(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.playing) "Pause" else "Play") }
                        IconButton({ player.seekTo(player.positionMs - 5000) }) { Icon(Icons.Rounded.Replay5, "Back 5 seconds") }
                        Text(clock(now), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                        listOf(.75f, 1f).forEach { v -> FilterChip(player.speed == v, { player.changeSpeed(v) }, { Text("${v.toString().removeSuffix(".0")}×") }, Modifier.padding(start = 6.dp)) }
                    }
                    if (s.done) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({ player.seekTo(0); if (!player.playing) player.toggle() }, Modifier.weight(1f).height(60.dp)) { Text("Check it") }
                        Button({ publishing = true }, Modifier.weight(1f).height(60.dp), enabled = s.stage == null) { Text("Publish") }
                    } else Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({ s.undo()?.let { player.seekTo((it - 1500).coerceAtLeast(0)) } }, Modifier.height(76.dp), enabled = s.next > 0) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo last tap") }
                        // Marks on touch, not on release, so the timing is honest.
                        val source = remember { MutableInteractionSource() }
                        LaunchedEffect(source) { source.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Press) { s.mark(player.positionMs); haptic.performHapticFeedback(HapticFeedbackType.Confirm) } } }
                        Button({}, Modifier.weight(1f).height(76.dp).press(source, .96f).semantics { onClick("Mark line") { s.mark(player.positionMs); true } }, enabled = player.playing, interactionSource = source) { Text("Tap when this line starts", style = MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
    s.stage?.let { AlertDialog({}, { TextButton(s::cancelPublish) { Text("Cancel") } }, title = { Text("Publishing") }, text = { Column { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("$it…", Modifier.padding(top = 14.dp)) } }) }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false }) { Text("Keep working") } }, dismissButton = { TextButton({ leaving = false; onBack() }) { Text("Discard") } }, title = { Text("Discard your changes?") }, text = { Text("The timings you've made haven't been saved.") })
    if (publishing) PublishDialog(track, { publishing = false }) { src, title, artist, album -> publishing = false; s.publish(src, title, artist, album, ((if (player.current?.id == track.id && player.durationMs > 0) player.durationMs / 1000 else track.durationSec.toLong())).toInt()) }
}

@Composable
private fun PublishDialog(track: Track, onDismiss: () -> Unit, onPublish: (LyricsSource, String, String, String) -> Unit) {
    val ui = LocalUi.current; val targets = remember { ui.app.settings.now.sources.filter { it.kind == SourceKind.Lrclib } }
    var to by remember { mutableStateOf(targets.firstOrNull()) }; var title by remember { mutableStateOf(track.title) }; var artist by remember { mutableStateOf(track.artistLine) }; var album by remember { mutableStateOf(track.album.orEmpty()) }
    AlertDialog(onDismiss, { TextButton({ to?.let { onPublish(it, title.trim(), artist.trim(), album.trim()) } }, enabled = to != null && title.isNotBlank() && artist.isNotBlank() && album.isNotBlank()) { Text("Publish") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        title = { Text("Publish for everyone") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Anyone can use these lyrics, and they can't be deleted afterwards. Publishing again with the same details replaces them.", style = MaterialTheme.typography.bodyMedium)
                if (targets.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { targets.forEach { FilterChip(to == it, { to = it }, { Text(it.name) }) } }
                OutlinedTextField(title, { title = it }, label = { Text("Song") }, singleLine = true); OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true); OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
            }
        })
}
