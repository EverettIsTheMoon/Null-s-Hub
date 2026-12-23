@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package hub.nulls.nulltone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hub.nulls.nulltone.data.*
import kotlinx.coroutines.*
import java.io.IOException

@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val ui = LocalUi.current; val own = ui.app.own; val list by own.providers.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope(); val keyboard = LocalSoftwareKeyboardController.current
    var input by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }; var removing by remember { mutableStateOf<MusicProvider?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) ui.importSongs(it) }
    fun add() {
        if (input.isBlank() || busy) return
        busy = true; problem = null; keyboard?.hide()
        scope.launch { try { val p = own.connect(input); input = ""; ui.player.say("Added ${p.name} with ${songs(p.songs.size)}") } catch (e: IOException) { problem = e.message } finally { busy = false } }
    }
    fun refresh() { busy = true; scope.launch { val failed = own.refresh(); busy = false; ui.player.say(if (failed.isEmpty()) "Up to date" else "Couldn't reach ${failed.joinToString(", ")}") } }
    Column(Modifier.statusBarsPadding().imePadding()) {
        TopBar("Music providers", onBack) { if (list.any { it.url != null }) IconButton(::refresh, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Check for new songs") } }
        LazyColumn(contentPadding = PaddingValues(bottom = LocalDock.current + 24.dp)) {
            item { Text("Songs from all of these show up on Home, in Search and in your Library.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
            item { ProviderRow(Icons.Rounded.MusicNote, "YouTube Music", "Built in", null, null) }
            items(list, key = { it.id }) { p ->
                ProviderRow(if (p.url == null) Icons.Rounded.PhoneAndroid else Icons.Rounded.Public, p.name, listOfNotNull(songs(p.songs.size), p.url?.substringAfter("://")).joinToString(" • "), { ui.navigate("collection/${p.pageId}") }, { removing = p }, Modifier.animateItem())
            }
            item {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 18.dp)) {
                    Text("Add songs from this phone", style = MaterialTheme.typography.titleLarge)
                    Text("Titles, artwork and lyrics are read from the files. To add synced lyrics from a separate file, pick song.mp3 and song.lrc together.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                    // Many phones don't know what a .lrc file is, so a narrower list would grey them out.
                    Button({ pick.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream", "application/x-subrip", "text/*")) }) { Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp)); Text("Choose files", Modifier.padding(start = 8.dp)) }

                    Text("Add a web address", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 28.dp))
                    OutlinedTextField(input, { input = it; problem = null }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("Domain or address") }, placeholder = { Text("music.example.com") }, singleLine = true, isError = problem != null,
                        supportingText = { problem?.let { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() })
                    Button({ add() }, enabled = input.isNotBlank() && !busy) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Check and add") }
                    Text("Give the address of a song list like this one. A domain on its own means the file nulltone.json there. Only title and audio are needed, and links can be relative.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
                    Text(EXAMPLE, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).padding(14.dp))
                }
            }
        }
    }
    removing?.let { p -> AlertDialog({ removing = null }, { TextButton({ removing = null; ui.app.scope.launch { own.remove(p) } }) { Text("Remove") } }, dismissButton = { TextButton({ removing = null }) { Text("Keep it") } },
        title = { Text("Remove ${p.name}?") }, text = { Text(if (p.url == null) "This deletes Nulltone's copies of ${songs(p.songs.size)}. Files elsewhere on your phone aren't touched." else "Its songs leave your likes, playlists and downloads too.") }) }
}

private const val EXAMPLE = """{
  "name": "My music",
  "songs": [{
    "title": "Song",
    "artist": "Someone",
    "album": "Album",
    "duration": 164,
    "artwork": "song.jpg",
    "audio": "song.mp3",
    "lyrics": "song.lrc"
  }]
}"""

@Composable
private fun ProviderRow(icon: ImageVector, name: String, detail: String, onOpen: (() -> Unit)?, onRemove: (() -> Unit)?, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().clickable(enabled = onOpen != null) { onOpen?.invoke() }.heightIn(min = 64.dp).padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) IconButton(onRemove) { Icon(Icons.Rounded.DeleteOutline, "Remove $name") }
    }
