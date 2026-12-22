@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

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

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ui = LocalUi.current; val settings = ui.app.settings; val p by settings.flow.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    var cached by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cached = withContext(Dispatchers.IO) { ui.app.audio.cacheBytes() } }
    Column(Modifier.statusBarsPadding()) {
        TopBar("Settings", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalDock.current + 16.dp)) {
            Group("Lyrics") { MenuItem(Icons.Rounded.Lyrics, "Lyrics sources", p.sources.filter { it.enabled }.joinToString(", ") { it.name }.ifEmpty { "None turned on" }) { ui.navigate("sources") } }
            Group("Sound") {
                Pick("Quality on Wi-Fi", p.wifiQuality, Quality.entries, { it.label }, { it.detail }) { v -> settings.edit { it.copy(wifiQuality = v) } }
                Pick("Quality on mobile data", p.mobileQuality, Quality.entries, { it.label }, { it.detail }) { v -> settings.edit { it.copy(mobileQuality = v) } }
                Toggle("Keep playing similar songs", "Adds a mix when the queue is about to end", p.autoRadio) { v -> settings.edit { it.copy(autoRadio = v) } }
                Toggle("Skip silence", "Jumps over quiet gaps. Synced lyrics may drift a little.", p.skipSilence) { v -> settings.edit { it.copy(skipSilence = v) } }
            }
            Group("Downloads and storage") {
                Pick("Download quality", p.downloadQuality, Quality.entries, { it.label }, { it.detail }) { v -> settings.edit { it.copy(downloadQuality = v) } }
                Toggle("Download on Wi-Fi only", null, p.downloadOnWifiOnly) { v -> settings.edit { it.copy(downloadOnWifiOnly = v) } }
                Pick("Streaming cache", p.cacheMb, listOf(256, 512, 1024, 2048, 4096), { if (it >= 1024) "${it / 1024} GB" else "$it MB" }, { null }, "Applies the next time the app starts") { v -> settings.edit { it.copy(cacheMb = v) } }
                MenuItem(Icons.Rounded.CleaningServices, "Clear cache", cached?.let { "${size(it)} in use. Downloads aren't affected." } ?: "Measuring") { scope.launch { withContext(Dispatchers.IO) { ui.app.audio.clearCache() }; cached = 0; ui.player.say("Cache cleared") } }
            }
            Group("Look") { Pick("Theme", p.theme, ThemeMode.entries, { it.label }, { null }) { v -> settings.edit { it.copy(theme = v) } } }
            Text("Nulltone ${hub.nulls.nulltone.BuildConfig.VERSION_NAME}. Not affiliated with YouTube or Google. Uses NewPipe Extractor (GPL-3.0). Lyrics by LRCLIB contributors.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp)); content()
}

@Composable
private fun Toggle(label: String, detail: String?, on: Boolean, set: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleableRow(on, set).heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(label, style = MaterialTheme.typography.bodyLarge); if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Switch(on, null)
}
private fun Modifier.toggleableRow(on: Boolean, set: (Boolean) -> Unit) = clickable(role = Role.Switch) { set(!on) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) }

@Composable
private fun <T> Pick(label: String, value: T, options: List<T>, name: (T) -> String, detail: (T) -> String?, note: String? = null, set: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.bodyLarge); note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        Text(name(value), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        DropdownMenu(open, { open = false }) { options.forEach { o -> DropdownMenuItem({ Column { Text(name(o)); detail(o)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }, { open = false; set(o) },
            trailingIcon = { if (o == value) Icon(Icons.Rounded.Check, "Selected") }) } }
    }
}

// --- Lyrics sources ------------------------------------------------------------------------

@Composable
fun SourcesScreen(onBack: () -> Unit) {
    val ui = LocalUi.current; val settings = ui.app.settings; val p by settings.flow.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope(); val keyboard = LocalSoftwareKeyboardController.current
    var input by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    fun set(change: (List<LyricsSource>) -> List<LyricsSource>) { settings.edit { it.copy(sources = change(it.sources)) }; scope.launch { ui.app.lyrics.sourcesChanged(); ui.loadLyrics(ui.player.current, true) } }
    fun add() {
        if (input.isBlank() || busy) return
        busy = true; problem = null; keyboard?.hide()
        scope.launch {
            try {
                val s = ui.app.lyrics.client.detect(input)
                if (settings.now.sources.any { it.id == s.id }) problem = "${s.name} is already in the list" else { set { listOf(s) + it }; input = ""; ui.player.say("Added ${s.name}. It's now tried first.") }
            } catch (e: IOException) { problem = if (e is java.net.UnknownHostException) "Couldn't find that server" else explain(e) } finally { busy = false }
        }
    }
    Column(Modifier.statusBarsPadding().imePadding()) {
        TopBar("Lyrics sources", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = LocalDock.current + 24.dp)) {
            item { Text("Tried from top to bottom. Synced lyrics from any source win over plain ones.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
            itemsIndexed(p.sources, key = { _, s -> s.id }) { i, s ->
                Row(Modifier.animateItem().fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).alpha(if (s.enabled) 1f else .5f)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        Text(when (s.kind) { SourceKind.Lrclib -> s.url.removePrefix("https://"); SourceKind.Template -> s.url; SourceKind.YouTube -> "Built in, not synced" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (DEFAULT_SOURCES.none { it.id == s.id }) IconButton({ set { l -> l.filter { it.id != s.id } } }) { Icon(Icons.Rounded.DeleteOutline, "Remove ${s.name}") }
                    IconButton({ set { l -> l.toMutableList().apply { add(i - 1, removeAt(i)) } } }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Try ${s.name} earlier") }
                    Switch(s.enabled, { on -> set { l -> l.map { if (it.id == s.id) it.copy(enabled = on) else it } } }, Modifier.semantics { contentDescription = "Use ${s.name}" })
                }
            }
            item {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
                    Text("Add a source", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(input, { input = it; problem = null }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("Domain or address") }, placeholder = { Text("lyrics.example.com") }, singleLine = true, isError = problem != null,
                        supportingText = { problem?.let { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() })
                    Button({ add() }, enabled = input.isNotBlank() && !busy) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Check and add") }
                    Text("Any server that works like LRCLIB can be added by its domain alone. For anything else, give the full address with placeholders, and it can answer in LRC, TTML, JSON or plain text:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp))
                    Text("https://example.com/find?song={title}&by={artist}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp))
                    Text("You can use ${LyricsClient.PLACEHOLDERS.joinToString(", ")}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// --- Lyrics options for the current song ---------------------------------------------------

@Composable
fun LyricsOptions(track: Track, onDismiss: () -> Unit, onSync: () -> Unit) {
    val ui = LocalUi.current; val scope = rememberCoroutineScope(); val repo = ui.app.lyrics; val context = LocalContext.current
    val loaded = (ui.lyrics as? Load.Ready)?.value
    var title by rememberSaveable { mutableStateOf(LyricsClient.tidy(track.title, track.artists.firstOrNull()?.name.orEmpty())) }; var artist by rememberSaveable { mutableStateOf(track.artists.firstOrNull()?.name.orEmpty()) }
    var hits by remember { mutableStateOf<List<LyricsHit>?>(null) }; var busy by remember { mutableStateOf(false) }
    fun find() { busy = true; scope.launch { hits = ui.app.lyrics.client.search(title, artist, ui.app.settings.now.sources); busy = false } }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(true)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.imePadding()) {
            item {
                Text("Lyrics", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
                if (loaded?.lyrics?.synced == true) {
                    Row(Modifier.padding(start = 24.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Timing", style = MaterialTheme.typography.bodyLarge)
                            Text(when { loaded.offsetMs == 0 -> "As provided"; loaded.offsetMs > 0 -> "%.1f s earlier".format(loaded.offsetMs / 1000f); else -> "%.1f s later".format(-loaded.offsetMs / 1000f) }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ scope.launch { repo.setOffset(track, loaded.offsetMs - 100) } }) { Text("Later") }; TextButton({ scope.launch { repo.setOffset(track, loaded.offsetMs + 100) } }) { Text("Earlier") }
                    }
                }
                MenuItem(Icons.Rounded.Timer, if (loaded?.lyrics?.synced == true) "Edit or re-sync" else "Sync these yourself", "Tap along with the song, then keep it or publish it") { onDismiss(); onSync() }
                loaded?.lyrics?.let { l -> MenuItem(Icons.Rounded.ContentCopy, "Copy lyrics") {
                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Lyrics", if (l.synced) LyricsParser.toLrc(l.lines) else l.plain)); onDismiss() } }
                MenuItem(Icons.Rounded.Refresh, "Look again", if (loaded?.pinned == true) "Replaces the version you chose" else null) { scope.launch { repo.refetch(track) }; onDismiss() }
                Text("Search by hand", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, top = 14.dp))
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), label = { Text("Song") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp), label = { Text("Artist") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { find() })
                Button(::find, Modifier.padding(horizontal = 24.dp, vertical = 10.dp), enabled = title.isNotBlank() && !busy) { Text(if (busy) "Searching" else "Search") }
                if (hits?.isEmpty() == true) Text("Nothing matched. Try just the song name.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp))
            }
            items(hits.orEmpty()) { h ->
                val gap = h.durationSec - track.durationSec
                Column(Modifier.fillMaxWidth().clickable { scope.launch { repo.choose(track, h); onDismiss() } }.padding(horizontal = 24.dp, vertical = 10.dp)) {
                    Text(h.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(h.artist, h.album, h.source).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (h.synced) "Synced" else "Plain") + " • ${clock(h.durationSec * 1000L)}" + if (track.durationSec > 0 && kotlin.math.abs(gap) > 3) ", ${kotlin.math.abs(gap)} s ${if (gap > 0) "longer" else "shorter"} than this version" else "",
                        style = MaterialTheme.typography.labelMedium, color = if (h.synced && kotlin.math.abs(gap) <= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
