package hub.nulls.nulltone.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hub.nulls.nulltone.App
import hub.nulls.nulltone.data.AccountLibrary
import hub.nulls.nulltone.data.AlbumEntry
import hub.nulls.nulltone.data.ArtistEntry
import hub.nulls.nulltone.data.DownloadState
import hub.nulls.nulltone.data.Entry
import hub.nulls.nulltone.data.LyricsRepo
import hub.nulls.nulltone.data.PlaylistEntry
import hub.nulls.nulltone.data.SignedOut
import hub.nulls.nulltone.data.SongEntry
import hub.nulls.nulltone.data.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** [fromPlaylist] lets the menu offer removal from the playlist it was opened in. */
data class MenuTarget(val track: Track, val fromPlaylist: Long? = null)

sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

/** Loads something once, survives rotation and navigation, and can be retried. */
class Loader<T>(private val fetch: suspend () -> T) : ViewModel() {
    var state by mutableStateOf<Load<T>>(Load.Busy); private set
    init { reload() }
    fun reload() {
        if (state !is Load.Ready) state = Load.Busy
        viewModelScope.launch {
            state = try { Load.Ready(fetch()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Failed(explain(e)) }
        }
    }
    fun update(f: (T) -> T) { (state as? Load.Ready)?.let { state = Load.Ready(f(it.value)) } }
}

fun explain(e: Throwable): String = when {
    !App.instance.online() -> "You're offline. Your downloads are in Library."
    e is java.net.SocketTimeoutException -> "That took too long. The connection may be slow."
    else -> e.message ?: "Something went wrong"
}

/** Everything the screens share. Lives as long as the activity's view model store. */
class UiState : ViewModel() {
    val app = App.instance
    val player = app.player

    var menu by mutableStateOf<MenuTarget?>(null)
    var pickPlaylistFor by mutableStateOf<List<Track>?>(null)
    /** Bumped to ask the player sheet to open or close. */
    var openPlayer by mutableIntStateOf(0)
    var closePlayer by mutableIntStateOf(0)
    var navigate: (String) -> Unit = {}

    var likedIds by mutableStateOf(emptySet<String>()); private set
    private var downloaded by mutableStateOf(emptySet<String>())
    fun isDownloaded(id: String) = id in downloaded || app.own.onPhone(id)
    fun isCurrent(t: Track) = player.current?.id == t.id

    var lyrics by mutableStateOf<Load<LyricsRepo.Loaded>>(Load.Busy); private set
    private var lyricsFor: String? = null
    private var lyricsJob: Job? = null

    /** What the account keeps on YouTube Music; null when nobody is signed in. */
    var library by mutableStateOf<Load<AccountLibrary>?>(null); private set
    private var libraryJob: Job? = null
    fun accountChanged() {
        libraryJob?.cancel()
        if (!app.session.active) { library = null; return }
        if (library !is Load.Ready) library = Load.Busy
        libraryJob = viewModelScope.launch {
            launch { try { app.likes.import() } catch (_: java.io.IOException) {} } // The library below reports any trouble.
            library = try { Load.Ready(app.catalog.library()) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is SignedOut) null else Load.Failed(explain(e)) }
        }
    }
    fun signOut() { app.session.end(); library = null; accountChanged() }

    init {
        player.connect(); accountChanged()
        app.scope.launch { app.own.start(); app.downloads.fillLyrics() }
        viewModelScope.launch { app.session.expired.collectLatest { if (it) { library = null; player.say("Your Google sign-in has ended. Sign in again from Settings.") } } }
        viewModelScope.launch { app.db.likedIds().collectLatest { likedIds = it.toSet() } }
        viewModelScope.launch {
            app.db.downloads().map { rows -> rows.filter { it.download == DownloadState.Done }.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collectLatest { downloaded = it }
        }
        viewModelScope.launch { app.lyrics.changes.collectLatest { if (it == lyricsFor) loadLyrics(player.current, true) } }
    }

    fun loadLyrics(t: Track?, again: Boolean = false) {
        if (t?.id == lyricsFor && !again && lyrics !is Load.Failed) return
        if (t?.id != lyricsFor) lyrics = Load.Busy
        lyricsFor = t?.id
        lyricsJob?.cancel()
        if (t == null) return
        lyricsJob = viewModelScope.launch {
            lyrics = try { Load.Ready(app.lyrics.load(t)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Load.Failed(explain(e)) }
        }
    }

    /** Only fetched when someone opens them. */
    var talk by mutableStateOf<Talk?>(null); private set
    fun loadComments(t: Track) { if (talk?.track?.id != t.id) talk = Talk(viewModelScope, t) }

    fun importSongs(uris: List<android.net.Uri>) {
        player.say("Adding your music")
        app.scope.launch {
            val added = try { app.own.import(uris) } catch (e: java.io.IOException) { player.say("Couldn't add that. ${e.message}"); return@launch }
            player.say(when (added.size) { 0 -> "Nothing there that Nulltone can play"; 1 -> "Added ${added[0].title}"; else -> "Added ${added.size} songs" })
        }
    }

    fun toggleLike(t: Track) { viewModelScope.launch { app.likes.set(t, t.id !in likedIds) } }
    fun download(tracks: List<Track>) {
        viewModelScope.launch { app.downloads.add(tracks) }
        val waits = app.settings.now.downloadOnWifiOnly && app.onMeteredNetwork()
        player.say((if (tracks.size == 1) "Downloading ${tracks[0].title}" else "Downloading ${tracks.size} songs") + if (waits) " when you're on Wi-Fi" else "")
    }

    fun share(c: Context, title: String, url: String) = c.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_TITLE, title), null))

    fun open(e: Entry) = when (e) {
        is SongEntry -> player.playWithRadio(e.track)
        is AlbumEntry -> navigate("collection/${e.id}")
        is PlaylistEntry -> navigate("collection/${e.id}")
        is ArtistEntry -> navigate("artist/${e.id}")
    }

    /** Opens a YouTube or YouTube Music link shared to the app. Returns false if it isn't one. */
    fun openLink(text: String): Boolean {
        val url = Regex("""https?://\S+""").find(text)?.value ?: return false
        val uri = android.net.Uri.parse(url); val host = uri.host.orEmpty()
        if (!(host.endsWith("youtube.com") || host == "youtu.be")) return false
        val video = uri.getQueryParameter("v") ?: if (host == "youtu.be") uri.lastPathSegment else null
        val list = uri.getQueryParameter("list")
        when {
            video != null -> viewModelScope.launch {
                try { player.playWithRadio(app.catalog.track(video) ?: Track(video, "YouTube song")) } catch (e: java.io.IOException) { player.say(explain(e)) }
            }
            list != null -> navigate("collection/$list")
            uri.pathSegments.size >= 2 && uri.pathSegments[0] == "browse" -> navigate("collection/${uri.pathSegments[1]}")
            uri.pathSegments.size >= 2 && uri.pathSegments[0] == "channel" -> navigate("artist/${uri.pathSegments[1]}")
            else -> return false
        }
        return true
    }
}

val LocalUi = staticCompositionLocalOf<UiState> { error("No UiState") }
