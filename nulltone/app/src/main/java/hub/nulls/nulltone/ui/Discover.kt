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

/** Room for the status bar above and the dock below. */
val LocalDock = compositionLocalOf { 0.dp }
@Composable fun screenPadding() = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), bottom = LocalDock.current + 16.dp)

@Composable
fun HomeScreen() {
    val ui = LocalUi.current; val db = ui.app.db
    val recent by remember { db.recent(12) }.collectAsStateWithLifecycle(emptyList())
    val most by remember { db.mostPlayed(12) }.collectAsStateWithLifecycle(emptyList())
    val mine by ui.app.own.providers.collectAsStateWithLifecycle()
    val who = ui.app.session.account.collectAsStateWithLifecycle().value?.let { it.handle + it.name + it.channel }.orEmpty()
    val feed = viewModel(key = "home$who") { Loader { ui.app.catalog.home() } }
    val explore = viewModel(key = "explore") { Loader { ui.app.catalog.explore() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(greeting(), style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                IconButton({ ui.navigate("settings") }) { Icon(Icons.Rounded.Settings, "Settings") }
            }
        }
        if (recent.isNotEmpty()) item(key = "recent") { Recent(recent.take(6).map { it.toTrack() }) }
        items(mine, key = { "own${it.id}" }) { p -> ShelfRow(Shelf(p.name, p.songs.take(12).map { SongEntry(it.track) }, if (p.songs.size > 12) p.pageId else null)) }
        if (most.size >= 4) item(key = "most") { ShelfRow(Shelf("On repeat", most.map { SongEntry(it.toTrack()) })) }
        shelves(feed.state, ghosts = 2)
        when (val s = feed.state) { is Load.Failed -> item { Message(Icons.Rounded.CloudOff, "Can't reach YouTube Music", s.reason, action = "Try again") { feed.reload(); explore.reload() } }; else -> Unit }
        if (feed.state is Load.Ready) shelves(explore.state, ghosts = 2)
    }
}

private fun greeting() = when (java.time.LocalTime.now().hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; in 18..22 -> "Good evening"; else -> "Late one" }

fun LazyListScope.shelves(state: Load<List<Shelf>>, ghosts: Int) = when (state) {
    Load.Busy -> items(ghosts) { GhostShelf() }
    is Load.Ready -> items(state.value.size) { ShelfRow(state.value[it]) }
    is Load.Failed -> Unit
}

/** The last few songs as a compact two-column block: the fastest way back in. */
@Composable
private fun Recent(tracks: List<Track>) {
    val ui = LocalUi.current
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tracks.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { t ->
                    val source = remember { MutableInteractionSource() }
                    Row(Modifier.weight(1f).press(source).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                        .combinedClickable(source, ripple(), onLongClick = { ui.menu = MenuTarget(t) }) { ui.player.playWithRadio(t) }, verticalAlignment = Alignment.CenterVertically) {
                        Cover(t.art, Modifier.size(56.dp), 160, RectangleShape)
                        Text(t.title, style = MaterialTheme.typography.titleSmall, color = if (ui.isCurrent(t)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun ShelfRow(shelf: Shelf) {
    val ui = LocalUi.current
    val more = shelf.moreId?.let { id -> { if (id.startsWith("VL") || isOwn(id)) ui.navigate("collection/$id") else ui.navigate("grid/$id?params=${Uri(shelf.moreParams)}&title=${Uri(shelf.title)}") } }
    Column {
        SectionTitle(shelf.title, action = if (more != null) "See all" else null) { more?.invoke() }
        val songs = shelf.entries.all { it is SongEntry }
        // Songs with square covers read better as short stacked lists; everything else is a row of covers.
        if (songs && shelf.entries.size >= 6) {
            LazyHorizontalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().height(198.dp)) {
                items(shelf.entries, key = { it.key }) { e -> TrackRow((e as SongEntry).track, { ui.open(e) }, Modifier.width(330.dp)) }
            }
        } else LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelf.entries, key = { it.key }) { e ->
                Tile(e.title, e.subtitle, e.art, e is ArtistEntry, { ui.open(e) }, Modifier.width(148.dp), (e as? SongEntry)?.let { { ui.menu = MenuTarget(it.track) } })
            }
        }
    }
}
private fun Uri(s: String?) = android.net.Uri.encode(s.orEmpty())

@Composable
fun GridScreen(id: String, params: String?, title: String, onBack: () -> Unit) {
    val ui = LocalUi.current
    val vm = viewModel(key = "grid$id$params") { Loader { ui.app.catalog.grid(id, params?.ifBlank { null }) } }
    Column(Modifier.statusBarsPadding()) {
        TopBar(title, onBack)
        when (val s = vm.state) {
            Load.Busy -> GhostRows()
            is Load.Failed -> Message(Icons.Rounded.CloudOff, "Couldn't load this", s.reason, action = "Try again", onAction = vm::reload)
            is Load.Ready -> LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, LocalDock.current + 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(s.value, key = { it.key }) { e -> Tile(e.title, e.subtitle, e.art, e is ArtistEntry, { ui.open(e) }) }
            }
        }
    }
}

// --- Search --------------------------------------------------------------------------------

class SearchState : androidx.lifecycle.ViewModel() {
    private val catalog = hub.nulls.nulltone.App.instance.catalog; private val own = hub.nulls.nulltone.App.instance.own; private val db = hub.nulls.nulltone.App.instance.db
    var text by mutableStateOf(TextFieldValue()); var submitted by mutableStateOf(""); private set
    var filter by mutableStateOf(SearchFilter.All); private set
    var suggestions by mutableStateOf(emptyList<String>()); private set
    var results by mutableStateOf<Load<SearchPage>?>(null); private set
    private var typing: Job? = null; private var searching: Job? = null; private var paging = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onCleared() = scope.cancel()

    fun type(v: TextFieldValue) {
        val changed = v.text != text.text; text = v
        if (!changed) return
        typing?.cancel()
        if (v.text.isBlank()) { suggestions = emptyList(); return }
        typing = scope.launch { delay(180); try { suggestions = catalog.suggestions(v.text) } catch (_: IOException) {} }
    }
    fun submit(q: String = text.text, f: SearchFilter = filter) {
        val query = q.trim(); if (query.isEmpty()) return
        typing?.cancel(); text = TextFieldValue(query, TextRange(query.length)); submitted = query; filter = f; results = Load.Busy
        searching?.cancel()
        searching = scope.launch {
            db.putSearch(SearchRow(query, System.currentTimeMillis()))
            results = try { val mine = own.search(query, f); val page = try { catalog.search(query, f) } catch (e: IOException) { if (mine.isEmpty()) throw e else SearchPage(emptyList(), null) }; Load.Ready(page.copy(entries = mine + page.entries)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Failed(explain(e)) }
        }
    }
    fun more() {
        val page = (results as? Load.Ready)?.value ?: return; val token = page.continuation ?: return
        if (paging) return; paging = true
        scope.launch {
            try { val next = catalog.searchMore(token); if ((results as? Load.Ready)?.value === page) results = Load.Ready(SearchPage((page.entries + next.entries).distinctBy { it.key }, next.continuation)) }
            catch (_: IOException) {} finally { paging = false }
        }
    }
    fun clear() { type(TextFieldValue()); submitted = ""; results = null }
}

@Composable
fun SearchScreen() {
    val ui = LocalUi.current; val s = viewModel { SearchState() }
    val focus = remember { FocusRequester() }; val manager = LocalFocusManager.current; val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val past by remember { ui.app.db.searches() }.collectAsStateWithLifecycle(emptyList())
    fun go(q: String) { manager.clearFocus(); if (!ui.openLink(q)) s.submit(q) }
    LaunchedEffect(Unit) { if (s.submitted.isEmpty()) runCatching { focus.requestFocus() } }
    androidx.activity.compose.BackHandler(s.results != null && !focused) { s.clear() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            s.text, s::type, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).focusRequester(focus).onFocusChanged { focused = it.isFocused },
            placeholder = { Text("Songs, artists, or a YouTube link") }, singleLine = true, shape = CircleShape, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (s.text.text.isNotEmpty()) IconButton({ s.clear(); focus.requestFocus() }) { Icon(Icons.Rounded.Close, "Clear") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { go(s.text.text) },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        val drafting = focused && s.text.text != s.submitted || s.results == null
        if (drafting) LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = LocalDock.current)) {
            val showPast = s.text.text.isBlank()
            if (showPast && past.isEmpty()) item { Message(Icons.Rounded.Search, "Find something to play", "Search all of YouTube Music, or paste a link to a song, album or playlist.") }
            items(if (showPast) past else s.suggestions, key = { it }) { q ->
                Row(Modifier.animateItem().fillMaxWidth().clickable { go(q) }.heightIn(min = 52.dp).padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (showPast) Icons.Rounded.History else Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(q, Modifier.weight(1f).padding(horizontal = 18.dp), style = MaterialTheme.typography.bodyLarge)
                    if (showPast) IconButton({ scope.launch { ui.app.db.dropSearch(q) } }) { Icon(Icons.Rounded.Close, "Forget $q", Modifier.size(18.dp)) }
                    else IconButton({ s.type(TextFieldValue("$q ", TextRange(q.length + 1))) }) { Icon(Icons.Rounded.NorthWest, "Edit $q", Modifier.size(18.dp)) }
                }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchFilter.entries) { f -> FilterChip(s.filter == f, { s.submit(s.submitted, f) }, { Text(f.label) }, shape = CircleShape) }
            }
            when (val r = s.results) {
                Load.Busy, null -> GhostRows()
                is Load.Failed -> Message(Icons.Rounded.CloudOff, "Search didn't work", r.reason, action = "Try again") { s.submit(s.submitted) }
                is Load.Ready -> if (r.value.entries.isEmpty()) Message(Icons.Rounded.SearchOff, "Nothing found", "Check the spelling, or try fewer words.") else key(s.submitted, s.filter) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = LocalDock.current + 16.dp)) {
                        items(r.value.entries, key = { it.key }) { e -> EntryRow(e) }
                        if (r.value.continuation != null) item { LaunchedEffect(r.value.continuation) { s.more() }; GhostRows(2) }
                    }
                }
            }
        }
    }
}

@Composable
fun EntryRow(e: Entry) {
    val ui = LocalUi.current
    if (e is SongEntry) { TrackRow(e.track, { ui.open(e) }); return }
    Row(Modifier.fillMaxWidth().clickable { ui.open(e) }.heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(e.art, Modifier.size(48.dp), 160, if (e is ArtistEntry) CircleShape else RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.subtitle.isNotBlank()) Text(e.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}
