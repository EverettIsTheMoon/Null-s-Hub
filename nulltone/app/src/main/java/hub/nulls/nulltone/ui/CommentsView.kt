package hub.nulls.nulltone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hub.nulls.nulltone.App
import hub.nulls.nulltone.data.Comment
import hub.nulls.nulltone.data.CommentPage
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.data.isOwn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A list of comments that grows a page at a time. */
class Remarks(private val scope: CoroutineScope, first: CommentPage) {
    var comments by mutableStateOf(first.comments); private set
    var next by mutableStateOf(first.next); private set
    var trouble by mutableStateOf<String?>(null); private set
    private var job: Job? = null
    fun more() {
        val token = next ?: return; if (job?.isActive == true) return
        trouble = null
        job = scope.launch {
            try { val p = App.instance.comments!!.more(token); val seen = comments.mapTo(HashSet()) { it.id }; comments += p.comments.filter { seen.add(it.id) }; next = p.next.takeIf { p.comments.isNotEmpty() } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = explain(e) }
        }
    }
}

/** What people said about one song. */
class Talk(private val scope: CoroutineScope, val track: Track) {
    class Found(val count: String, val top: String?, val newest: String?, val onVideo: Boolean)
    /** Ready with null when nobody can comment on it. */
    var found by mutableStateOf<Load<Found?>>(Load.Busy); private set
    var list by mutableStateOf<Load<Remarks>>(Load.Busy); private set
    var newestFirst by mutableStateOf(false); private set
    val replies = mutableStateMapOf<String, Load<Remarks>>()
    private var job: Job? = null

    init { load() }
    fun load() {
        job?.cancel(); found = Load.Busy
        job = scope.launch {
            found = try {
                Load.Ready(App.instance.comments!!.about(track)?.let { (page, onVideo) -> list = Load.Ready(Remarks(scope, page)); Found(page.count, page.top, page.newest, onVideo) })
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Failed(explain(e)) }
        }
    }
    fun order(newest: Boolean) {
        val f = (found as? Load.Ready)?.value ?: return; val token = (if (newest) f.newest else f.top) ?: return
        newestFirst = newest; job?.cancel(); list = Load.Busy; replies.clear()
        job = scope.launch { list = open(token) }
    }
    fun toggleReplies(c: Comment) {
        if (replies[c.id] is Load.Ready || replies[c.id] is Load.Busy) { replies.remove(c.id); return }
        val token = c.repliesToken ?: return; replies[c.id] = Load.Busy
        scope.launch { val r = open(token); if (c.id in replies) replies[c.id] = r }
    }
    private suspend fun open(token: String): Load<Remarks> = try { Load.Ready(Remarks(scope, App.instance.comments!!.more(token))) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Failed(explain(e)) }
}

@Composable
fun CommentsView(track: Track, tint: Tint, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    if (track.isOwn) return PaneNote("No comments here", "This song is from your own music, not YouTube.", tint, modifier)
    LaunchedEffect(track.id) { ui.loadComments(track) }
    val talk = ui.talk?.takeIf { it.track.id == track.id } ?: return
    when (val f = talk.found) {
        Load.Busy -> Waiting(tint, modifier.padding(top = 16.dp))
        is Load.Failed -> PaneNote("Couldn't get comments", f.reason, tint, modifier, "Try again" to talk::load)
        is Load.Ready -> when {
            f.value == null -> PaneNote("Comments are off", "They're turned off for this song on YouTube.", tint, modifier)
            (talk.list as? Load.Ready)?.value?.comments?.isEmpty() == true -> PaneNote("No comments yet", "Nobody has said anything about this song on YouTube.", tint, modifier)
            else -> Column(modifier) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.value.count + if (f.value.onVideo) " on the music video" else " comments", style = MaterialTheme.typography.labelLarge, color = tint.soft, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (f.value.top != null && f.value.newest != null) Row(Modifier.selectableGroup()) { Order("Top", !talk.newestFirst, tint) { talk.order(false) }; Order("Newest", talk.newestFirst, tint) { talk.order(true) } }
                }
                when (val l = talk.list) {
                    Load.Busy -> Waiting(tint, Modifier.weight(1f))
                    is Load.Failed -> PaneNote("Couldn't get comments", l.reason, tint, Modifier.weight(1f), "Try again" to { talk.order(talk.newestFirst) })
                    is Load.Ready -> Said(talk, l.value, tint, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Said(talk: Talk, thread: Remarks, tint: Tint, modifier: Modifier) {
    val list = remember(thread) { androidx.compose.foundation.lazy.LazyListState() }
    val nearEnd by remember(thread) { derivedStateOf { list.layoutInfo.run { totalItemsCount > 0 && (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 5 } } }
    LaunchedEffect(nearEnd, thread.comments.size) { if (nearEnd && thread.trouble == null) thread.more() }
    LazyColumn(modifier.fillMaxWidth().fadeEdges(), list, contentPadding = PaddingValues(top = 12.dp, bottom = 48.dp)) {
        thread.comments.forEach { c ->
            item(c.id, "comment") { Said(c, tint, 36.dp, Modifier.padding(start = 24.dp)) }
            if (c.repliesToken != null) {
                val open = talk.replies[c.id]
                item("${c.id}/open", "replies") {
                    TextButton({ talk.toggleReplies(c) }, Modifier.padding(start = 64.dp), colors = ButtonDefaults.textButtonColors(contentColor = tint.accent)) {
                        Text(when { open is Load.Busy -> "Loading replies"; open is Load.Failed -> "Couldn't get replies. Try again"; open != null -> "Hide replies"; c.replies == "1" -> "1 reply"; c.replies.isEmpty() -> "Replies"; else -> "${c.replies} replies" })
                    }
                }
                if (open is Load.Ready) {
                    items(open.value.comments, { "${c.id}/${it.id}" }, { "comment" }) { Said(it, tint, 28.dp, Modifier.padding(start = 72.dp)) }
                    if (open.value.next != null) item("${c.id}/more", "replies") { More(open.value, "More replies", tint, Modifier.padding(start = 64.dp)) }
                }
            }
        }
        end(thread, tint)
    }
}

private fun LazyListScope.end(thread: Remarks, tint: Tint) {
    if (thread.next == null) return
    item("end") {
        if (thread.trouble != null) More(thread, "", tint, Modifier.padding(start = 12.dp))
        else Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), tint.soft, 2.dp) }
    }
}

@Composable
private fun More(thread: Remarks, label: String, tint: Tint, modifier: Modifier) =
    TextButton(thread::more, modifier, colors = ButtonDefaults.textButtonColors(contentColor = tint.accent)) { Text(if (thread.trouble != null) "Couldn't get more. Try again" else label) }

@Composable
private fun Said(c: Comment, tint: Tint, face: Dp, modifier: Modifier) {
    var whole by rememberSaveable(c.id) { mutableStateOf(false) }; var long by remember(c.id) { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().padding(end = 24.dp, top = 10.dp, bottom = 6.dp)) {
        Cover(c.photo, Modifier.size(face), 88, CircleShape)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.pinned) Icon(Icons.Rounded.PushPin, "Pinned", Modifier.padding(end = 4.dp).size(14.dp), tint.soft)
                Text(c.author, style = MaterialTheme.typography.labelLarge, color = if (c.byArtist) tint.accent else tint.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                Text("  " + c.time, style = MaterialTheme.typography.labelMedium, color = tint.soft, maxLines = 1)
            }
            Text(c.text, style = MaterialTheme.typography.bodyMedium, color = tint.ink, maxLines = if (whole) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) long = true },
                modifier = Modifier.padding(top = 2.dp).then(if (long) Modifier.clickable(onClickLabel = if (whole) "Show less" else "Show all") { whole = !whole } else Modifier))
            if (long && !whole) Text("Read more", style = MaterialTheme.typography.labelMedium, color = tint.accent, modifier = Modifier.clickable { whole = true }.padding(vertical = 4.dp))
            if (c.likes.isNotEmpty()) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ThumbUp, "Likes", Modifier.size(14.dp), tint.soft); Text(c.likes, style = MaterialTheme.typography.labelMedium, color = tint.soft, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun Order(label: String, on: Boolean, tint: Tint, onClick: () -> Unit) = Box(
    Modifier.height(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 10.dp), Alignment.Center,
) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) tint.accent else tint.soft) }

@Composable
private fun Waiting(tint: Tint, modifier: Modifier) = Column(modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
    val a = pulse()
    listOf(.8f, .55f, .7f, .45f).forEach { w ->
        Row(Modifier.graphicsLayer { alpha = a.value }) {
            Box(Modifier.size(36.dp).background(tint.faint, CircleShape))
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.fillMaxWidth(.3f).height(12.dp).background(tint.faint, CircleShape)); Box(Modifier.fillMaxWidth(w).height(14.dp).background(tint.faint, CircleShape)) }
        }
    }
}
