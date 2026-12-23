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

/** The big cover, title and buttons at the top of any list of songs. */
@Composable
fun CollectionHeader(art: String?, title: String, byline: String, details: String, onByline: (() -> Unit)?, onPlay: () -> Unit, onShuffle: () -> Unit, enabled: Boolean, icons: @Composable RowScope.() -> Unit) {
    val tint = rememberTint(art); val bg = MaterialTheme.colorScheme.background
    val glow by animateColorAsState(if (art == null) MaterialTheme.colorScheme.secondaryContainer else tint.accent, tween(600), label = "glow")
    Column(Modifier.fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(listOf(glow.copy(alpha = .34f), bg.copy(alpha = 0f)))) }.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 64.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Cover(art, Modifier.size(132.dp), 480, RoundedCornerShape(14.dp))
            Column(Modifier.padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).clickable(enabled = onByline != null) { onByline?.invoke() })
            }
        }
        if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onPlay, enabled = enabled, contentPadding = PaddingValues(horizontal = 20.dp)) { Icon(Icons.Rounded.PlayArrow, null); Text("Play", Modifier.padding(start = 6.dp)) }
            FilledTonalButton(onShuffle, Modifier.padding(start = 8.dp), enabled = enabled, contentPadding = PaddingValues(horizontal = 18.dp)) { Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp)); Text("Shuffle", Modifier.padding(start = 6.dp)) }
            Spacer(Modifier.weight(1f)); icons()
        }
    }
}

@Composable
fun FloatingBack(onBack: () -> Unit) = Box(Modifier.statusBarsPadding().padding(6.dp)) {
    IconButton(onBack, colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.background.copy(alpha = .7f))) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
}

@Composable
fun CollectionScreen(id: String, onBack: () -> Unit) {
    val ui = LocalUi.current; val scope = rememberCoroutineScope(); val context = LocalContext.current
    val vm = viewModel(key = "c$id") { Loader { if (isOwn(id)) ui.app.own.collection(id) else ui.app.catalog.collection(id) } }
    if (isOwn(id)) { val mine by ui.app.own.providers.collectAsStateWithLifecycle(); LaunchedEffect(mine) { vm.reload() } }
    val saved by remember(id) { ui.app.db.isSaved(id) }.collectAsStateWithLifecycle(false)
    var gathering by remember { mutableStateOf(false) }
    /** Long playlists arrive in pages; anything that acts on "all of it" fetches the rest first. */
    fun withAll(p: CollectionPage, act: suspend (List<Track>) -> Unit) = scope.launch {
        gathering = true
        try { val all = ui.app.catalog.allTracks(p); if (p.continuation != null) vm.update { it.copy(tracks = all, continuation = null) }; act(all) } catch (e: IOException) { ui.player.say(explain(e)) } finally { gathering = false }
    }
    Box {
        when (val s = vm.state) {
            Load.Busy -> Column(Modifier.statusBarsPadding().padding(top = 70.dp)) { GhostRows() }
            is Load.Failed -> Message(Icons.Rounded.CloudOff, "Couldn't open this", s.reason, Modifier.padding(top = 80.dp), "Try again", vm::reload)
            is Load.Ready -> {
                val p = s.value
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalDock.current + 16.dp)) {
                    item {
                        CollectionHeader(p.art, p.title, p.byline, p.details, p.bylineId?.takeIf { p.isAlbum }?.let { { ui.navigate("artist/$it") } },
                            { ui.player.play(p.tracks); if (p.continuation != null) withAll(p) { all -> ui.player.append(all.drop(p.tracks.size), after = p.tracks) } },
                            { withAll(p) { ui.player.shuffle(it) } }, p.tracks.isNotEmpty()) {
                            if (gathering) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            IconButton({ scope.launch { if (saved) ui.app.db.unsave(id) else ui.app.db.save(SavedRow(id, if (p.isAlbum) "album" else "playlist", p.title, p.byline.ifBlank { p.details }, p.art, System.currentTimeMillis())) } }) {
                                Icon(if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (saved) "Remove from library" else "Save to library", tint = if (saved) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                            }
                            val have = p.tracks.isNotEmpty() && p.tracks.all { ui.isDownloaded(it.id) }
                            IconButton({ if (!have) withAll(p) { ui.download(it) } }) { Icon(if (have) Icons.Rounded.DownloadDone else Icons.Rounded.Download, if (have) "Downloaded" else "Download all", tint = if (have) MaterialTheme.colorScheme.secondary else LocalContentColor.current) }
                            var more by remember { mutableStateOf(false) }
                            Box {
                                IconButton({ more = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                                DropdownMenu(more, { more = false }) {
                                    DropdownMenuItem({ Text("Play next") }, { more = false; withAll(p) { ui.player.playNext(it) } })
                                    DropdownMenuItem({ Text("Add to queue") }, { more = false; withAll(p) { ui.player.enqueue(it) } })
                                    DropdownMenuItem({ Text("Add to a playlist") }, { more = false; withAll(p) { ui.pickPlaylistFor = it } })
                                    if (!isOwn(id)) DropdownMenuItem({ Text("Share") }, { more = false; ui.share(context, p.title, if (p.isAlbum) "https://music.youtube.com/browse/$id" else "https://music.youtube.com/playlist?list=${id.removePrefix("VL")}") })
                                }
                            }
                        }
                    }
                    itemsIndexed(p.tracks) { i, t -> TrackRow(t, { ui.player.play(p.tracks, i) }, number = if (p.isAlbum) i + 1 else null, subtitle = if (p.isAlbum && t.artistLine == p.byline) "" else t.artistLine) }
                    if (p.continuation != null) item {
                        LaunchedEffect(p.continuation) { try { val (more, next) = ui.app.catalog.collectionMore(p.continuation); vm.update { if (it.continuation == p.continuation) it.copy(tracks = it.tracks + more, continuation = next.takeIf { more.isNotEmpty() }) else it } } catch (_: IOException) {} }
                        GhostRows(2)
                    }
                    if (p.tracks.isEmpty()) item { Message(Icons.Rounded.MusicOff, "Nothing playable here", "The songs may be private or unavailable where you are.") }
                }
            }
        }
        FloatingBack(onBack)
    }
}

@Composable
fun ArtistScreen(id: String, onBack: () -> Unit) {
    val ui = LocalUi.current; val scope = rememberCoroutineScope()
    val vm = viewModel(key = "r$id") { Loader { ui.app.catalog.artist(id) } }
    val saved by remember(id) { ui.app.db.isSaved(id) }.collectAsStateWithLifecycle(false)
    Box {
        when (val s = vm.state) {
            Load.Busy -> Column(Modifier.statusBarsPadding().padding(top = 70.dp)) { GhostRows() }
            is Load.Failed -> Message(Icons.Rounded.CloudOff, "Couldn't open this artist", s.reason, Modifier.padding(top = 80.dp), "Try again", vm::reload)
            is Load.Ready -> {
                val a = s.value; val list = rememberLazyListState(); val bg = MaterialTheme.colorScheme.background
                LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = LocalDock.current + 16.dp)) {
                    item {
                        Box(Modifier.fillMaxWidth().height(330.dp)) {
                            // Drifts slower than the page.
                            Cover(a.art, Modifier.fillMaxSize().graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * .45f else 0f }, 1080, RectangleShape)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.3f to bg.copy(alpha = 0f), 1f to bg)))
                            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
                                Text(a.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                a.audience?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ ui.player.play(a.topSongs) }, enabled = a.topSongs.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, null); Text("Play", Modifier.padding(start = 6.dp)) }
                            FilledTonalButton({ a.topSongs.randomOrNull()?.let(ui.player::playWithRadio) }, enabled = a.topSongs.isNotEmpty()) { Icon(Icons.Rounded.Radio, null, Modifier.size(20.dp)); Text("Mix", Modifier.padding(start = 6.dp)) }
                            OutlinedButton({ scope.launch { if (saved) ui.app.db.unsave(id) else ui.app.db.save(SavedRow(id, "artist", a.name, a.audience.orEmpty(), a.art, System.currentTimeMillis())) } }) { Text(if (saved) "Following" else "Follow") }
                        }
                    }
                    if (a.topSongs.isNotEmpty()) {
                        item { SectionTitle("Top songs", action = if (a.songsMoreId != null) "See all" else null) { ui.navigate("collection/${a.songsMoreId}") } }
                        itemsIndexed(a.topSongs) { i, t -> TrackRow(t, { ui.player.play(a.topSongs, i) }, subtitle = t.album ?: t.artistLine) }
                    }
                    items(a.shelves.size) { ShelfRow(a.shelves[it]) }
                    a.about?.let { text -> item {
                        var full by remember { mutableStateOf(false) }
                        SectionTitle("About")
                        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (full) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { full = !full }.padding(horizontal = 20.dp).animateContentSize())
                    } }
                }
            }
        }
        FloatingBack(onBack)
    }
}

// --- Library -------------------------------------------------------------------------------

@Composable
fun LibraryScreen() {
    val ui = LocalUi.current; val db = ui.app.db; val scope = rememberCoroutineScope()
    val liked by remember { db.liked() }.collectAsStateWithLifecycle(emptyList()); val downloads by remember { db.downloads() }.collectAsStateWithLifecycle(emptyList())
    val lists by remember { db.playlists() }.collectAsStateWithLifecycle(emptyList()); val saved by remember { db.saved() }.collectAsStateWithLifecycle(emptyList())
    var naming by remember { mutableStateOf(false) }; val providers by ui.app.own.providers.collectAsStateWithLifecycle()
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = screenPadding().let { PaddingValues(20.dp, it.calculateTopPadding(), 20.dp, it.calculateBottomPadding()) },
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        fun wide(key: String, c: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { c() }
        wide("title") {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Library", style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                IconButton({ ui.navigate("settings") }, Modifier.offset(x = 12.dp)) { Icon(Icons.Rounded.Settings, "Settings") }
            }
        }
        wide("shortcuts") {
            Column(Modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)) {
                Shortcut(Icons.Rounded.Favorite, "Liked songs", songs(liked.size)) { ui.navigate("list/liked") }
                val done = downloads.count { it.download == DownloadState.Done }; val waiting = downloads.count { it.download == DownloadState.Queued }
                Shortcut(Icons.Rounded.DownloadDone, "Downloads", songs(done) + if (waiting > 0) ", $waiting on the way" else "") { ui.navigate("list/downloads") }
                Shortcut(Icons.Rounded.History, "Recently played", "") { ui.navigate("list/history") }
            }
        }
        wide("playlists") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Your playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton({ naming = true }) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text("New", Modifier.padding(start = 4.dp)) }
            }
        }
        if (lists.isEmpty()) wide("none") { Text("Make one here, or add a song to a new playlist from its menu.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(lists, key = { "l${it.id}" }) { p -> Tile(p.name, songs(p.count), p.art, false, { ui.navigate("playlist/${p.id}") }) }
        val albums = providers.flatMap(ui.app.own::albums)
        if (providers.isNotEmpty()) {
            wide("own") { Text("Your music", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp)) }
            items(providers, key = { "o${it.id}" }) { p -> Tile(p.name, songs(p.songs.size), p.songs.firstNotNullOfOrNull { it.track.art }, false, { ui.navigate("collection/${p.pageId}") }) }
            items(albums, key = { "oa${it.id}" }) { a -> Tile(a.title, a.subtitle, a.art, false, { ui.open(a) }) }
        }
        when (val mine = ui.library) {
            null -> Unit
            Load.Busy -> { wide("mine") { Text("From your YouTube Music", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp)) }; wide("mineBusy") { LinearProgressIndicator(Modifier.fillMaxWidth()) } }
            is Load.Failed -> wide("mineFailed") { Message(Icons.Rounded.CloudOff, "Couldn't load your YouTube Music library", mine.reason, action = "Try again") { ui.accountChanged() } }
            is Load.Ready -> listOf("Playlists" to mine.value.playlists, "Albums" to mine.value.albums, "Artists" to mine.value.artists).forEach { (name, list) ->
                if (list.isNotEmpty()) {
                    wide("mine$name") { Text("$name on YouTube Music", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp)) }
                    items(list, key = { "m${it.key}" }) { e -> Tile(e.title, e.subtitle, e.art, e is ArtistEntry, { ui.open(e) }) }
                }
            }
        }
        if (saved.isNotEmpty()) {
            wide("saved") { Text("Saved on this phone", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp)) }
            items(saved, key = { "s${it.id}" }) { r -> Tile(r.title, r.subtitle, r.art, r.kind == "artist", { ui.open(r.toEntry()) }) }
        }
    }
    if (naming) NameDialog("New playlist", "", "Create", { naming = false }) { name -> naming = false; scope.launch { val id = db.addPlaylist(PlaylistRow(name = name, createdAt = System.currentTimeMillis())); ui.navigate("playlist/$id") } }
}
internal fun songs(n: Int) = if (n == 1) "1 song" else "$n songs"

@Composable
private fun Shortcut(icon: ImageVector, label: String, detail: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Text(label, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.titleMedium)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }; val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(onDismiss, { TextButton({ onDone(name.text.trim()) }, enabled = name.text.isNotBlank()) { Text(confirm) } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } }, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, label = { Text("Name") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { if (name.text.isNotBlank()) onDone(name.text.trim()) }) })
}

/** Liked songs, downloads or history. */
@Composable
fun SongListScreen(kind: String, onBack: () -> Unit) {
    val ui = LocalUi.current; val db = ui.app.db; val scope = rememberCoroutineScope()
    val rows by remember(kind) { when (kind) { "liked" -> db.liked(); "downloads" -> db.downloads(); else -> db.recent(200) } }.collectAsStateWithLifecycle(null)
    val worded by remember { db.idsWithLyrics() }.collectAsStateWithLifecycle(emptyList()); val lyricIds = remember(worded) { worded.toHashSet() }
    val progress by ui.app.downloads.progress.collectAsStateWithLifecycle()
    val title = when (kind) { "liked" -> "Liked songs"; "downloads" -> "Downloads"; else -> "Recently played" }
    val all = rows ?: return
    val playable = if (kind == "downloads") all.filter { it.download == DownloadState.Done } else all
    val tracks = remember(playable) { playable.map { it.toTrack() } }
    val prefs by ui.app.settings.flow.collectAsStateWithLifecycle(); val byAlbum = kind == "downloads" && prefs.downloadsByAlbum
    Column(Modifier.statusBarsPadding()) {
        TopBar(title, onBack) {
            if (kind == "downloads" && all.any { it.download == DownloadState.Failed }) TextButton({ scope.launch { ui.app.downloads.retry() } }) { Text("Retry failed") }
            if (kind == "liked" && tracks.any { !ui.isDownloaded(it.id) }) IconButton({ ui.download(tracks) }) { Icon(Icons.Rounded.Download, "Download all") }
            if (kind == "history" && all.isNotEmpty()) TextButton({ scope.launch { db.clearHistory() } }) { Text("Clear") }
        }
        if (all.isEmpty()) when (kind) {
            "liked" -> Message(Icons.Rounded.FavoriteBorder, "No liked songs yet", "Tap the heart in the player, or in a song's menu.")
            "downloads" -> Message(Icons.Rounded.Download, "Nothing downloaded", "Download a song from its menu, or a whole album from its page. Lyrics are saved with it.")
            else -> Message(Icons.Rounded.History, "Nothing played yet", "Songs show up here once you've listened for a little while.")
        } else if (kind == "downloads") SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            listOf("Songs", "Albums").forEachIndexed { i, name -> SegmentedButton(byAlbum == (i == 1), { ui.app.settings.edit { it.copy(downloadsByAlbum = i == 1) } }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(name) } }
        }
        if (all.isNotEmpty() && byAlbum) DownloadedAlbums(all)
        else if (all.isNotEmpty()) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalDock.current + 16.dp)) {
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ ui.player.play(tracks) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, null); Text("Play", Modifier.padding(start = 6.dp)) }
                    FilledTonalButton({ ui.player.shuffle(tracks) }, Modifier.padding(start = 8.dp), enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp)); Text("Shuffle", Modifier.padding(start = 6.dp)) }
                    Spacer(Modifier.weight(1f))
                    Text(if (kind == "downloads") size(all.sumOf { it.fileSize }) else songs(tracks.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(all, key = { it.id }) { r ->
                val t = remember(r) { r.toTrack() }
                if (kind != "downloads" || r.download == DownloadState.Done) TrackRow(t, { ui.player.play(tracks, tracks.indexOfFirst { it.id == t.id }) }, Modifier.animateItem(), subtitle = if (kind == "downloads" && t.id in lyricIds) "Lyrics saved • ${t.artistLine}" else t.artistLine)
                else TrackRow(t, {}, Modifier.animateItem(), subtitle = if (r.download == DownloadState.Failed) "Didn't download" else if ((progress[r.id] ?: 0f) >= 1f) "Finishing" else if (r.id in progress) "Downloading" else "Waiting", trailing = {
                    progress[r.id]?.let { CircularProgressIndicator({ it }, Modifier.size(22.dp), strokeWidth = 3.dp) }
                    IconButton({ scope.launch { ui.app.downloads.remove(r.id) } }) { Icon(Icons.Rounded.Close, "Cancel ${r.title}") }
                })
            }
        }
    }
}

@Composable
private fun DownloadedAlbums(rows: List<TrackRow>) {
    val ui = LocalUi.current; val albums = remember(rows) { albumsOf(rows) }
    if (albums.isEmpty()) Message(Icons.Rounded.Album, "No albums yet", "Albums show up here once a song from them has downloaded.")
    else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 10.dp, 20.dp, LocalDock.current + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(albums, key = { it.key }) { a ->
            val count = if (a.total > a.tracks.size) "${a.tracks.size} of ${a.total} songs" else songs(a.tracks.size)
            Tile(a.title, listOf(a.byline, count).filter { it.isNotBlank() }.joinToString(" • "), a.art, false, { ui.navigate("downloaded/${android.net.Uri.encode(a.key)}") }, Modifier.animateItem())
        }
    }
}

/** The part of an album that is on this phone. Needs no connection. */
@Composable
fun DownloadedAlbumScreen(key: String, onBack: () -> Unit) {
    val ui = LocalUi.current
    val rows by remember { ui.app.db.downloads() }.collectAsStateWithLifecycle(null)
    val a = remember(rows) { rows?.let(::albumsOf)?.firstOrNull { it.key == key } }
    // Removing its last song leaves nothing to show.
    LaunchedEffect(rows != null && a == null) { if (rows != null && a == null) onBack() }
    if (a == null) return
    Box {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalDock.current + 16.dp)) {
            item {
                val waiting = a.total - a.tracks.size
                CollectionHeader(a.art, a.title, a.byline, listOfNotNull(songs(a.tracks.size) + " downloaded", "$waiting on the way".takeIf { waiting > 0 }, size(a.bytes)).joinToString(" • "), null,
                    { ui.player.play(a.tracks) }, { ui.player.shuffle(a.tracks) }, true) {
                    a.id?.let { id -> TextButton({ ui.navigate("collection/$id") }) { Text("Full album") } }
                }
            }
            itemsIndexed(a.tracks, key = { _, t -> t.id }) { i, t -> TrackRow(t, { ui.player.play(a.tracks, i) }, Modifier.animateItem(), number = i + 1, subtitle = if (t.artistLine == a.byline) "" else t.artistLine) }
        }
        FloatingBack(onBack)
    }
}
fun size(bytes: Long) = if (bytes >= 1L shl 30) "%.1f GB".format(bytes / (1L shl 30).toDouble()) else "${(bytes + (1 shl 19)) shr 20} MB"

@Composable
fun PlaylistScreen(id: Long, onBack: () -> Unit) {
    val ui = LocalUi.current; val db = ui.app.db; val scope = rememberCoroutineScope()
    val info by remember(id) { db.playlist(id) }.collectAsStateWithLifecycle(null); val rows by remember(id) { db.playlistTracks(id) }.collectAsStateWithLifecycle(null)
    val tracks = remember(rows) { rows.orEmpty().map { it.toTrack() } }
    var renaming by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    val p = info ?: return
    Box {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalDock.current + 16.dp)) {
            item {
                CollectionHeader(tracks.firstOrNull()?.art, p.name, "", songs(tracks.size) + tracks.sumOf { it.durationSec }.let { if (it >= 60) " • ${it / 60} min" else "" }, null, { ui.player.play(tracks) }, { ui.player.shuffle(tracks) }, tracks.isNotEmpty()) {
                    IconButton({ ui.download(tracks) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Rounded.Download, "Download all") }
                    IconButton({ renaming = true }) { Icon(Icons.Rounded.Edit, "Rename") }; IconButton({ deleting = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete playlist") }
                }
            }
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t -> TrackRow(t, { ui.player.play(tracks, i) }, Modifier.animateItem(), onMenu = { ui.menu = MenuTarget(t, id) }) }
            if (rows?.isEmpty() == true) item { Message(Icons.AutoMirrored.Rounded.PlaylistAdd, "This playlist is empty", "Open any song's menu and choose Add to playlist.") }
        }
        FloatingBack(onBack)
    }
    if (renaming) NameDialog("Rename playlist", p.name, "Rename", { renaming = false }) { renaming = false; scope.launch { db.rename(id, it) } }
    if (deleting) AlertDialog({ deleting = false }, { TextButton({ deleting = false; onBack(); scope.launch(NonCancellable) { db.deletePlaylist(id) } }) { Text("Delete") } }, dismissButton = { TextButton({ deleting = false }) { Text("Keep it") } },
        title = { Text("Delete ${p.name}?") }, text = { Text("The songs stay in your likes and downloads.") })
}

// --- Song menu -----------------------------------------------------------------------------

@Composable
fun TrackMenu(target: MenuTarget, onDismiss: () -> Unit) {
    val ui = LocalUi.current; val t = target.track; val context = LocalContext.current; val scope = rememberCoroutineScope(); val sheet = rememberModalBottomSheetState(true)
    val row by remember(t.id) { ui.app.db.watch(t.id) }.collectAsStateWithLifecycle(null)
    fun act(f: () -> Unit) { f(); scope.launch { sheet.hide(); onDismiss() } }
    var sleeping by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (sleeping) {
                Text("Sleep timer", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                listOf(10, 20, 30, 45, 60, 90).forEach { m -> MenuItem(Icons.Rounded.Bedtime, "$m minutes") { act { ui.player.sleepIn(m) } } }
                MenuItem(Icons.Rounded.MusicNote, "When this song ends") { act { ui.player.sleepAfterTrack() } }
                if (ui.player.sleepAt != null || ui.player.sleepAtTrackEnd) MenuItem(Icons.Rounded.Close, "Turn off timer") { act { ui.player.cancelSleep() } }
                return@Column
            }
            Row(Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.art, Modifier.size(56.dp), 240)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(t.artistLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val liked = t.id in ui.likedIds
                IconButton({ ui.toggleLike(t) }) { Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Unlike" else "Like", tint = if (liked) MaterialTheme.colorScheme.primary else LocalContentColor.current) }
            }
            val current = ui.isCurrent(t)
            if (!current) { MenuItem(Icons.Rounded.QueuePlayNext, "Play next") { act { ui.player.playNext(listOf(t)) } }; MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, "Add to queue") { act { ui.player.enqueue(listOf(t)) } } }
            if (!t.isOwn) MenuItem(Icons.Rounded.Radio, "Start a mix") { act { ui.player.playWithRadio(t) } }
            MenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") { onDismiss(); ui.pickPlaylistFor = listOf(t) }
            target.fromPlaylist?.let { p -> MenuItem(Icons.Rounded.PlaylistRemove, "Remove from this playlist") { act { ui.app.scope.launch { ui.app.db.removeFrom(p, t.id) } } } }
            if (ui.app.own.onPhone(t.id)) MenuItem(Icons.Rounded.DeleteOutline, "Remove from Nulltone", "Deletes the app's copy") { act { ui.app.scope.launch { ui.app.own.remove(t.id) } } }
            else when (row?.download ?: DownloadState.None) {
                DownloadState.Done -> MenuItem(Icons.Rounded.DeleteOutline, "Remove download", size(row?.fileSize ?: 0)) { act { ui.app.scope.launch { ui.app.downloads.remove(t.id) } } }
                DownloadState.Queued -> MenuItem(Icons.Rounded.Close, "Cancel download") { act { ui.app.scope.launch { ui.app.downloads.remove(t.id) } } }
                else -> MenuItem(Icons.Rounded.Download, "Download") { act { ui.download(listOf(t)) } }
            }
            t.albumId?.let { id -> MenuItem(Icons.Rounded.Album, "Go to album", t.album) { act { ui.closePlayer++; ui.navigate("collection/$id") } } }
            t.artists.filter { it.id != null }.take(3).forEach { a -> MenuItem(Icons.Rounded.Person, "Go to artist", a.name) { act { ui.closePlayer++; ui.navigate("artist/${a.id}") } } }
            if (current) {
                MenuItem(Icons.Rounded.Bedtime, "Sleep timer") { sleeping = true }
                Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speed, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(start = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).forEach { v -> FilterChip(ui.player.speed == v, { ui.player.changeSpeed(v) }, { Text("${v.toString().removeSuffix(".0")}×") }) }
                    }
                }
                MenuItem(Icons.Rounded.GraphicEq, "Equalizer") { act { equaliser(context, ui) } }
            }
            if (!t.isOwn) MenuItem(Icons.Rounded.Share, "Share") { act { ui.share(context, t.title, t.shareUrl) } }
        }
    }
}

private fun equaliser(c: android.content.Context, ui: UiState) = try {
    c.startActivity(android.content.Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, c.packageName).putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC)
        .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, hub.nulls.nulltone.player.AudioSession.id).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (e: android.content.ActivityNotFoundException) { ui.player.say("This phone doesn't have a system equalizer") }

@Composable
fun PlaylistPicker(tracks: List<Track>, onDismiss: () -> Unit) {
    val ui = LocalUi.current; val db = ui.app.db; val lists by remember { db.playlists() }.collectAsStateWithLifecycle(emptyList()); var naming by remember { mutableStateOf(false) }
    fun add(id: Long, name: String) { onDismiss(); ui.app.scope.launch { val n = db.addTo(id, tracks); ui.player.say(if (n == 0) "Already in $name" else "Added to $name") } }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(true)) {
        Text(if (tracks.size == 1) "Add to playlist" else "Add ${tracks.size} songs to playlist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            item { MenuItem(Icons.Rounded.Add, "New playlist", tint = MaterialTheme.colorScheme.primary) { naming = true } }
            items(lists, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable { add(p.id, p.name) }.padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(p.art, Modifier.size(48.dp), 160); Column(Modifier.padding(start = 14.dp)) { Text(p.name, style = MaterialTheme.typography.titleMedium); Text(songs(p.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    if (naming) NameDialog("New playlist", "", "Create and add", { naming = false }) { name -> naming = false; ui.app.scope.launch { add(db.addPlaylist(PlaylistRow(name = name, createdAt = System.currentTimeMillis())), name) } }
}
