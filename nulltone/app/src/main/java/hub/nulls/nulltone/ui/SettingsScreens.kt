@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package hub.nulls.nulltone.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
            AccountRow()
            val providers by ui.app.own.providers.collectAsStateWithLifecycle()
            Group("Music") {
                MenuItem(Icons.Rounded.LibraryMusic, "Music providers", (listOf("YouTube Music") + providers.map { it.name }).joinToString(", ")) { ui.navigate("providers") }
            }
            Group("Audio quality") {
                Pick("On Wi-Fi", p.wifiQuality, Quality.streaming, { it.label }, { it.detail }, p.wifiQuality.detail) { v -> settings.edit { it.copy(wifiQuality = v) } }
                Pick("On mobile data", p.mobileQuality, Quality.streaming, { it.label }, { it.detail }, p.mobileQuality.detail) { v -> settings.edit { it.copy(mobileQuality = v) } }
            }
            Group("Downloads") {
                Pick("Download quality", p.downloadQuality, Quality.entries, { it.label }, { it.detail }, p.downloadQuality.detail) { v -> settings.edit { it.copy(downloadQuality = v) } }
                Toggle("Download on Wi-Fi only", null, p.downloadOnWifiOnly) { v -> settings.edit { it.copy(downloadOnWifiOnly = v) } }
            }
            Group("Look and lyrics") {
                MenuItem(Icons.Rounded.Palette, "Themes", listOfNotNull(p.theme.label, if (p.glass) "Liquid glass" else null, if (p.pureBlack) "Pure black" else null, if (p.accent != null) "Your color" else null).joinToString(", ")) { ui.navigate("themes") }
                MenuItem(Icons.Rounded.Lyrics, "Lyrics sources", p.sources.filter { it.enabled }.joinToString(", ") { it.name }.ifEmpty { "None turned on" }) { ui.navigate("sources") }
            }
            Group("Playback") {
                Toggle("Keep playing similar songs", "Adds a mix when the queue is about to end", p.autoRadio) { v -> settings.edit { it.copy(autoRadio = v) } }
                Toggle("Skip silence", "Jumps over quiet gaps. Synced lyrics may drift a little.", p.skipSilence) { v -> settings.edit { it.copy(skipSilence = v) } }
            }
            Group("Storage") {
                Pick("Streaming cache", p.cacheMb, listOf(256, 512, 1024, 2048, 4096), { if (it >= 1024) "${it / 1024} GB" else "$it MB" }, { null }, "Applies the next time the app starts") { v -> settings.edit { it.copy(cacheMb = v) } }
                MenuItem(Icons.Rounded.CleaningServices, "Clear cache", cached?.let { "${size(it)} in use. Downloads aren't affected." } ?: "Measuring") { scope.launch { withContext(Dispatchers.IO) { ui.app.audio.clearCache() }; cached = 0; ui.player.say("Cache cleared") } }
            }
            Text("Nulltone ${hub.nulls.nulltone.BuildConfig.VERSION_NAME}. Not affiliated with YouTube or Google. Uses NewPipe Extractor (GPL-3.0). Lyrics by LRCLIB contributors.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
    }
}

@Composable
private fun AccountRow() {
    val ui = LocalUi.current; val session = ui.app.session; val p by ui.app.settings.flow.collectAsStateWithLifecycle()
    val account by session.account.collectAsStateWithLifecycle(); val expired by session.expired.collectAsStateWithLifecycle(); var leaving by remember { mutableStateOf(false) }
    val a = account
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (a?.photo != null) Cover(a.photo, Modifier.size(44.dp), 160, CircleShape) else Icon(Icons.Rounded.AccountCircle, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(a?.name ?: "Google account", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when { a == null -> "Brings in your playlists, likes and recommendations"; expired -> "The sign-in has ended"; else -> a.handle.ifBlank { "Signed in" } }, style = MaterialTheme.typography.bodySmall, color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (a == null || expired) Button({ ui.navigate("signin") }) { Text("Sign in") }
            if (a != null) TextButton({ leaving = true }) { Text("Sign out") }
        }
        if (a != null) Toggle("Sync likes", "Likes here also show on YouTube Music, and the other way round", p.syncLikes) { v -> ui.app.settings.edit { it.copy(syncLikes = v) }; if (v) ui.accountChanged() }
    }
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; ui.signOut() }) { Text("Sign out") } }, dismissButton = { TextButton({ leaving = false }) { Text("Stay signed in") } },
        title = { Text("Sign out of Google?") }, text = { Text("Downloads, playlists made here and songs you've liked stay on this phone.") })
}

// --- Themes --------------------------------------------------------------------------------

private val colours = listOf("Red" to Accent(25f), "Orange" to Accent(55f), "Gold" to Accent(90f), "Green" to Accent(145f), "Teal" to Accent(190f), "Blue" to Accent(255f), "Violet" to Accent(295f), "Pink" to Accent(350f), "Grey" to Accent(250f, .08f))

@Composable
fun ThemesScreen(onBack: () -> Unit) {
    val ui = LocalUi.current; val settings = ui.app.settings; val p by settings.flow.collectAsStateWithLifecycle(); val dark = isDark(p.theme)
    Column(Modifier.statusBarsPadding()) {
        TopBar("Themes", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalDock.current + 16.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)) {
                ThemeMode.entries.forEachIndexed { i, m -> SegmentedButton(p.theme == m, { settings.edit { it.copy(theme = m) } }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(m.label) } }
            }
            Toggle("Liquid glass", listOfNotNull("See-through bars that bend what's behind them", glassNote).joinToString(". "), p.glass) { v -> settings.edit { it.copy(glass = v) } }
            Toggle("Pure black", if (p.pureBlack && !dark) "Shows when the app is dark. It's light right now." else "Turns dark backgrounds fully black, which saves power on OLED screens", p.pureBlack) { v -> settings.edit { it.copy(pureBlack = v) } }
            Toggle("Match the player to the cover", "Turn off to use your color there too", p.playerFromCover) { v -> settings.edit { it.copy(playerFromCover = v) } }
            Group("Color") {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).semantics { selectableGroup() }, horizontalArrangement = Arrangement.SpaceBetween, maxItemsInEachRow = 5) {
                    Swatch("Nulltone", listOf(Color(0xFFE0703F), Color(0xFF2E6554)), p.accent == null) { settings.edit { it.copy(accent = null) } }
                    colours.forEach { (name, a) -> Swatch(name, listOf(a.swatch(), a.swatch()), p.accent == a) { settings.edit { it.copy(accent = a) } } }
                }
                val now = p.accent ?: Accent(45f)
                Rail("Hue", now.hue / 360f, List(13) { Accent(it * 30f, .9f).swatch() }, "${now.hue.toInt()}°") { v -> settings.edit { it.copy(accent = now.copy(hue = v * 360f)) } }
                Rail("Strength", now.vivid, List(5) { now.copy(vivid = it / 4f).swatch() }, "${(now.vivid * 100).toInt()}%") { v -> settings.edit { it.copy(accent = now.copy(vivid = v)) } }
            }
        }
    }
}

@Composable
private fun Swatch(name: String, halves: List<Color>, on: Boolean, pick: () -> Unit) = Box(Modifier.size(56.dp).clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = pick).semantics { contentDescription = name }, Alignment.Center) {
    val ring by animateDpAsState(if (on) 3.dp else 0.dp, label = "ring"); val ink = MaterialTheme.colorScheme.onBackground
    Box(Modifier.size(50.dp).border(ring, if (on) ink else Color.Transparent, CircleShape))
    Canvas(Modifier.size(38.dp).clip(CircleShape)) { drawRect(halves[0]); drawRect(halves[1], androidx.compose.ui.geometry.Offset(size.width / 2, 0f)) }
}

/** A slider whose track shows what each position gives. */
@Composable
private fun Rail(label: String, value: Float, stops: List<Color>, reading: String, set: (Float) -> Unit) = Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
    Row { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(reading, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val ink = MaterialTheme.colorScheme.onBackground; val set by rememberUpdatedState(set); var width by remember { mutableIntStateOf(1) }; var x by remember { mutableFloatStateOf(0f) }
    val inset = with(LocalDensity.current) { 14.dp.toPx() }
    fun at(px: Float) { x = px; set(((px - inset) / (width - inset * 2)).coerceIn(0f, 1f)) }
    Canvas(Modifier.fillMaxWidth().height(48.dp).onSizeChanged { width = it.width }
        .semantics(true) { contentDescription = label; stateDescription = reading; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f); setProgress { set(it.coerceIn(0f, 1f)); true } }
        .pointerInput(Unit) { detectTapGestures { at(it.x) } }
        .draggable(rememberDraggableState { at(x + it) }, Orientation.Horizontal, onDragStarted = { at(it.x) })) {
        val h = 16.dp.toPx(); val c = androidx.compose.ui.geometry.Offset(inset + value * (size.width - inset * 2), size.height / 2)
        drawRoundRect(Brush.horizontalGradient(stops, inset, size.width - inset), androidx.compose.ui.geometry.Offset(0f, (size.height - h) / 2), androidx.compose.ui.geometry.Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        drawCircle(ink, inset, c); drawCircle(sample(stops, value), inset - 3.dp.toPx(), c)
    }
}
private fun sample(stops: List<Color>, at: Float): Color { val x = at.coerceIn(0f, 1f) * (stops.size - 1); val i = x.toInt().coerceAtMost(stops.size - 2); return lerp(stops[i], stops[i + 1], x - i) }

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
