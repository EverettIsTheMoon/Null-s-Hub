package hub.nulls.nulltone.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Reads YouTube Music's catalogue: search, home, albums, artists, playlists and radio, plus the signed-in listener's own library. */
class Catalog(private val http: OkHttpClient, private val session: Session? = null, private val base: String = MUSIC) {
    /** A signed request must never be carried along to some other address. */
    private val direct by lazy { http.newBuilder().followRedirects(false).build() }
    private val json = Json { ignoreUnknownKeys = true }
    private val mime = "application/json".toMediaType()
    /** YouTube's id for this visit, and the account it belongs to, so the two are never mixed. */
    @Volatile private var visitor: Pair<Account?, String>? = null

    private suspend fun call(path: String, body: JsonObjectBuilder.() -> Unit): JsonElement {
        val me = session?.account?.value?.takeIf { session.active }
        if (me != null) try { return send(path, me, body) } catch (_: SignedOut) { session.expire() }
        return send(path, null, body)
    }

    /** Like [call], for things that make no sense without an account. */
    private suspend fun mine(a: Account? = null, path: String, body: JsonObjectBuilder.() -> Unit): JsonElement {
        val me = a ?: session?.account?.value?.takeIf { session.active } ?: throw SignedOut()
        return try { send(path, me, body) } catch (e: SignedOut) { if (a == null) session?.expire(); throw e }
    }

    private suspend fun send(path: String, me: Account?, body: JsonObjectBuilder.() -> Unit): JsonElement = withContext(Dispatchers.IO) {
        // The web client is versioned by date; a slightly older one is always accepted.
        val version = LocalDate.now(ZoneOffset.UTC).minusDays(3).format(DateTimeFormatter.BASIC_ISO_DATE)
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.$version.01.00")
                    put("hl", "en")
                    put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
                    visitor?.takeIf { it.first == me }?.let { put("visitorData", it.second) }
                }
                me?.channel?.let { putJsonObject("user") { put("onBehalfOfUser", it) } }
            }
            body()
        }
        val request = Request.Builder().url("$base/youtubei/v1/$path?prettyPrint=false")
            .header("Origin", MUSIC)
            .post(payload.toString().toRequestBody(mime))
        if (me != null && session?.sign(request, me) != true) throw SignedOut()
        (if (me != null) direct else http).newCall(request.build()).execute().use { r ->
            if (me != null) { if (r.code == 401) throw SignedOut(); session?.keep(r) }
            if (!r.isSuccessful) throw IOException("YouTube Music returned ${r.code}")
            json.parseToJsonElement(r.body.string()).also { e ->
                // An ended sign-in is often answered as if nobody had signed in at all.
                if (me != null && e.at("responseContext", "serviceTrackingParams").findAll("params").any { p -> p.list.any { it["key"].str == "logged_in" && it["value"].str == "0" } }) throw SignedOut()
                e.at("responseContext", "visitorData").str?.let { visitor = me to it }
            }
        }
    }

    private suspend fun browse(id: String, params: String? = null) =
        call("browse") { put("browseId", id); params?.let { put("params", it) } }

    // --- The signed-in account ---------------------------------------------------------------

    /** Asks YouTube Music who [guess] is, which also proves that the sign-in works. */
    suspend fun identify(guess: Account): Account {
        val head = mine(guess, "account/account_menu") {}.find("activeAccountHeaderRenderer") ?: throw SignedOut()
        return guess.copy(name = head["accountName"].text.ifBlank { "Your account" }, handle = head["channelHandle"].text, photo = head["accountPhoto"].thumb)
    }

    suspend fun library(): AccountLibrary = coroutineScope {
        val lists = async { shelf("FEmusic_liked_playlists") }; val albums = async { shelf("FEmusic_liked_albums") }; val artists = async { shelf("FEmusic_library_corpus_artists") }
        // Liked songs have their own place in the library, and saved podcast episodes aren't music.
        AccountLibrary(lists.await().filter { it !is PlaylistEntry || it.id !in setOf("LM", "SE") }, albums.await(), artists.await())
    }

    private suspend fun shelf(id: String): List<Entry> {
        fun read(e: JsonElement) = (e.findAll("musicTwoRowItemRenderer").mapNotNull(::twoRow) + e.findAll("musicResponsiveListItemRenderer").mapNotNull { row(it) }).toList()
        var root = mine(path = "browse") { put("browseId", id) }
        val out = read(root).toMutableList(); var next = token(root)
        while (next != null && out.size < 1000) {
            val at = next
            root = mine(path = "browse") { put("continuation", at) }
            val more = read(root); if (more.isEmpty()) break
            out += more; next = token(root).takeIf { it != at }
        }
        return out.distinctBy { it.key }
    }

    suspend fun rate(trackId: String, liked: Boolean) {
        mine(path = if (liked) "like/like" else "like/removelike") { putJsonObject("target") { put("videoId", trackId) } }
    }

    // --- Pages -----------------------------------------------------------------------------

    suspend fun home(): List<Shelf> = shelves(browse("FEmusic_home"))
    suspend fun explore(): List<Shelf> = shelves(browse("FEmusic_explore"))

    /** A "see all" page behind a shelf. */
    suspend fun grid(id: String, params: String?): List<Entry> {
        val root = browse(id, params)
        return root.findAll("musicTwoRowItemRenderer").mapNotNull(::twoRow).toList()
            .ifEmpty { root.findAll("musicResponsiveListItemRenderer").mapNotNull { row(it) }.toList() }
            .distinctBy { it.key }
    }

    suspend fun suggestions(input: String): List<String> =
        call("music/get_search_suggestions") { put("input", input) }
            .findAll("searchSuggestionRenderer").map { it["suggestion"].text }.filter { it.isNotBlank() }.distinct().toList()

    suspend fun search(query: String, filter: SearchFilter): SearchPage {
        val root = call("search") { put("query", query); filter.params?.let { put("params", it) } }
        val card = root.find("musicCardShelfRenderer")?.let(::topCard)
        val rows = root.findAll("musicResponsiveListItemRenderer").mapNotNull { row(it) }
            // Songs listed under an artist at the top leave out who they're by.
            .map { if (it is SongEntry && it.track.artists.isEmpty() && card is ArtistEntry) SongEntry(it.track.copy(artists = listOf(ArtistRef(card.title, card.id)))) else it }.toList()
        return SearchPage((listOfNotNull(card) + rows).distinctBy { it.key }, if (filter.params == null) null else token(root))
    }

    suspend fun searchMore(token: String): SearchPage {
        val root = call("search") { put("continuation", token) }
        return SearchPage(root.findAll("musicResponsiveListItemRenderer").mapNotNull { row(it) }.toList(), token(root))
    }

    /** [id] is an album (`MPRE…`) or a playlist, with or without the `VL` prefix. */
    suspend fun collection(id: String): CollectionPage {
        val isAlbum = id.startsWith("MPRE")
        val root = browse(if (isAlbum || id.startsWith("VL")) id else "VL$id")
        val head = root.find("musicResponsiveHeaderRenderer") ?: root.find("musicDetailHeaderRenderer")
            ?: throw IOException("This ${if (isAlbum) "album" else "playlist"} isn't available")
        val art = head["thumbnail"].thumb
        val title = head["title"].text
        val by = head["straplineTextOne"].runs.filter { it.text.isNotBlank() && it.text != " • " }
        val albumArtists = by.filter { it.browseId != null || by.size == 1 }.map { ArtistRef(it.text, it.browseId) }
        val shelf = root.find("musicPlaylistShelfRenderer") ?: root.find("musicShelfRenderer")
        val rows = shelf["contents"].list.map { it["musicResponsiveListItemRenderer"] }
        val listed = rows.mapNotNull { (row(it) as? SongEntry)?.track }
        val tracks = (if (isAlbum && rows.any { r -> r.find("musicVideoType").str.let { it != null && it != SONG } }) recordings(root, listed) else listed)
            .map { t ->
                if (!isAlbum) t else t.copy(album = title, albumId = id, art = art ?: t.art, artists = t.artists.ifEmpty { albumArtists })
            }
        return CollectionPage(
            id = id, isAlbum = isAlbum, title = title,
            byline = by.joinToString("") { it.text }.ifBlank { head["facepile"].at("avatarStackViewModel", "text", "content").str.orEmpty() },
            bylineId = by.firstNotNullOfOrNull { it.browseId?.takeIf { b -> b.startsWith("UC") } },
            details = listOf(head["subtitle"].text, head["secondSubtitle"].text).filter { it.isNotBlank() }.joinToString(" • "),
            art = art, tracks = tracks, continuation = if (isAlbum) null else token(shelf),
        )
    }

    /**
     * Album pages point at the music video for any song that has one. The album's own playlist holds
     * the recordings that are really on the album, so this puts those in place of the videos.
     */
    private suspend fun recordings(page: JsonElement, listed: List<Track>): List<Track> {
        val list = page.at("microformat", "microformatDataRenderer", "urlCanonical").str?.substringAfter("list=", "")?.substringBefore('&')?.ifEmpty { null }
            ?: page.find("musicPlayButtonRenderer").findAll("playlistId").firstNotNullOfOrNull { it.str?.takeIf { id -> id.startsWith("OLAK") } } ?: return listed
        val real = try { browse("VL$list").find("musicPlaylistShelfRenderer")["contents"].list.map { it["musicResponsiveListItemRenderer"] } } catch (_: IOException) { return listed }
            .filter { it.find("musicVideoType").str == SONG }.mapNotNull { (row(it) as? SongEntry)?.track }.toMutableList()
        return listed.map { t ->
            // Both lists are in album order, so the first of a repeated title is the right one.
            val i = real.indexOfFirst { it.title.equals(t.title, ignoreCase = true) }
            if (i < 0) t else real.removeAt(i).let { t.copy(id = it.id, durationSec = if (it.durationSec > 0) it.durationSec else t.durationSec) }
        }
    }

    suspend fun collectionMore(token: String): Pair<List<Track>, String?> {
        val root = call("browse") { put("continuation", token) }
        return root.findAll("musicResponsiveListItemRenderer").mapNotNull { (row(it) as? SongEntry)?.track }.toList() to token(root)
    }

    /** Follows continuations so that saving or downloading a long playlist gets all of it. */
    suspend fun allTracks(page: CollectionPage, limit: Int = 2000): List<Track> {
        val out = page.tracks.toMutableList()
        var next = page.continuation
        while (next != null && out.size < limit) {
            val (more, after) = collectionMore(next)
            if (more.isEmpty()) break
            out += more
            next = after.takeIf { it != next }
        }
        return out.distinctBy { it.id }
    }

    suspend fun artist(id: String): ArtistPage {
        val root = browse(id)
        val head = root.find("musicImmersiveHeaderRenderer") ?: root.find("musicVisualHeaderRenderer")
            ?: root.find("musicHeaderRenderer") ?: throw IOException("This artist isn't available")
        val name = head["title"].text
        val songs = root.find("musicShelfRenderer")
        return ArtistPage(
            id = id, name = name, art = head["thumbnail"].thumb,
            audience = head["monthlyListenerCount"].text.ifBlank {
                head.find("subscriberCountText").text.let { if (it.isBlank()) "" else "$it subscribers" }
            }.ifBlank { null },
            about = head["description"].text.ifBlank { null },
            topSongs = songs["contents"].list.mapNotNull { (row(it["musicResponsiveListItemRenderer"]) as? SongEntry)?.track }
                .map { t -> if (t.artists.isEmpty()) t.copy(artists = listOf(ArtistRef(name, id))) else t },
            songsMoreId = songs["title"].runs.firstOrNull()?.browseId ?: songs.at("bottomEndpoint", "browseEndpoint", "browseId").str,
            shelves = shelves(root),
        )
    }

    /** An endless mix that begins with [trackId]. */
    suspend fun radio(trackId: String): List<Track> {
        val root = call("next") {
            put("videoId", trackId); put("playlistId", "RDAMVM$trackId"); put("isAudioOnly", true)
        }
        return root.find("playlistPanelRenderer")["contents"].list.mapNotNull(::panelTrack).distinctBy { it.id }
    }

    /**
     * The music video that goes with a song, or null when there isn't one. Only for signed-in listeners:
     * YouTube Music doesn't pair songs with their videos for anyone else.
     */
    suspend fun videoFor(t: Track): String? {
        val root = mine(path = "next") {
            put("videoId", t.id); put("playlistId", "RDAMVM${t.id}"); put("isAudioOnly", true); put("enablePersistentPlaylistPanel", true)
        }
        for (w in root.findAll("playlistPanelVideoWrapperRenderer")) {
            val song = w.at("primaryRenderer", "playlistPanelVideoRenderer", "videoId").str
            val video = w["counterpart"][0].at("counterpartRenderer", "playlistPanelVideoRenderer", "videoId").str ?: continue
            if (song == t.id || video == t.id) return video
        }
        val self = root.findAll("playlistPanelVideoRenderer").firstOrNull { it["videoId"].str == t.id }
        if (self.find("musicVideoType").str.let { it != null && it != SONG }) return t.id // Already a video.
        return officialVideo(t, asListener = true) // Not every pair is listed.
    }

    /** An official video by the same artist with the same name. Without [asListener] the account isn't used, so nothing lands in its search history. */
    suspend fun officialVideo(t: Track, asListener: Boolean = false): String? {
        val ask: JsonObjectBuilder.() -> Unit = { put("query", "${t.artistLine} ${t.title}"); put("params", SearchFilter.Videos.params) }
        val found = if (asListener) call("search", body = ask) else send("search", null, body = ask)
        return found.findAll("musicResponsiveListItemRenderer").firstNotNullOfOrNull { e ->
            val v = (row(e) as? SongEntry)?.track ?: return@firstNotNullOfOrNull null
            v.id.takeIf { e.find("musicVideoType").str == OFFICIAL && sameSong(t, v) }
        }
    }

    /** Title, artist and artwork for a bare video id, for example from a shared link. */
    suspend fun track(id: String): Track? = radio(id).firstOrNull { it.id == id }

    /** Plain lyrics as shown on YouTube Music. */
    suspend fun plainLyrics(trackId: String): String? {
        val tabs = call("next") { put("videoId", trackId) }.find("tabs").list
        val id = tabs.firstNotNullOfOrNull { t ->
            t.at("tabRenderer", "endpoint", "browseEndpoint").takeIf { it.pageType == "MUSIC_PAGE_TYPE_TRACK_LYRICS" }["browseId"].str
        } ?: return null
        return browse(id).find("musicDescriptionShelfRenderer")["description"].text.replace("\r\n", "\n").ifBlank { null }
    }

    // --- Renderers -------------------------------------------------------------------------

    private fun token(e: JsonElement?): String? =
        e.find("nextContinuationData")["continuation"].str
            ?: e.findAll("continuationItemRenderer").firstNotNullOfOrNull { it.find("continuationCommand")["token"].str }

    private fun shelves(root: JsonElement): List<Shelf> = root.findAll("musicCarouselShelfRenderer").mapNotNull { c ->
        val header = c.at("header", "musicCarouselShelfBasicHeaderRenderer")["title"]
        val more = header["runs"][0].at("navigationEndpoint", "browseEndpoint")
        val entries = c["contents"].list.mapNotNull {
            it["musicTwoRowItemRenderer"]?.let(::twoRow) ?: it["musicResponsiveListItemRenderer"]?.let { r -> row(r) }
        }.distinctBy { it.key }
        if (entries.isEmpty()) null else Shelf(header.text, entries, more["browseId"].str, more["params"].str)
    }.toList()

    private fun entryFor(id: String, type: String?, title: String, subtitle: String, art: String?): Entry? = when {
        type == "MUSIC_PAGE_TYPE_ALBUM" || id.startsWith("MPRE") -> AlbumEntry(id, title, subtitle, art)
        type == "MUSIC_PAGE_TYPE_PLAYLIST" || id.startsWith("VL") -> PlaylistEntry(id.removePrefix("VL"), title, subtitle, art)
        type == "MUSIC_PAGE_TYPE_ARTIST" || (type == "MUSIC_PAGE_TYPE_USER_CHANNEL" && id.startsWith("UC")) -> ArtistEntry(id, title, subtitle, art)
        else -> null // Podcasts, episodes and anything newer than this app.
    }

    private fun twoRow(e: JsonElement): Entry? {
        val title = e["title"].text
        val art = e["thumbnailRenderer"].thumb
        val nav = e["navigationEndpoint"]
        nav.at("watchEndpoint", "videoId").str?.let { return SongEntry(track(it, title, e["subtitle"].runs, art, 0, e)) }
        val browse = nav["browseEndpoint"]
        return entryFor(browse["browseId"].str ?: return null, browse.pageType, title, e["subtitle"].text, art)
    }

    private fun row(e: JsonElement?): Entry? {
        val cols = e["flexColumns"].list.map { it.at("musicResponsiveListItemFlexColumnRenderer", "text") }
        val title = cols.firstOrNull().text.ifBlank { return null }
        val art = e["thumbnail"].thumb
        val browse = e.at("navigationEndpoint", "browseEndpoint")
        browse["browseId"].str?.let { return entryFor(it, browse.pageType, title, cols.getOrNull(1).text, art) }
        val id = e.at("playlistItemData", "videoId").str ?: e["overlay"].find("watchEndpoint")["videoId"].str ?: return null
        if (e["musicItemRendererDisplayPolicy"].str == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT") return null
        val fixed = e["fixedColumns"][0].at("musicResponsiveListItemFixedColumnRenderer", "text").text
        if (cols.getOrNull(1).runs.firstOrNull()?.text == "Episode") return null // Podcasts aren't music.
        val rest = cols.drop(1).flatMap { it.runs + Run(" • ", null, null) }
        return SongEntry(track(id, title, rest, art, seconds(fixed), e))
    }

    private fun topCard(e: JsonElement): Entry? {
        val title = e["title"].text
        val tap = e["onTap"]
        val art = e["thumbnail"].thumb
        tap.at("watchEndpoint", "videoId").str?.let { return SongEntry(track(it, title, e["subtitle"].runs, art, 0, e["subtitleBadges"])) }
        val browse = tap["browseEndpoint"]
        return entryFor(browse["browseId"].str ?: return null, browse.pageType, title, e["subtitle"].text, art)
    }

    private fun panelTrack(e: JsonElement): Track? {
        // A wrapper pairs a song with its video; only the primary belongs in the queue.
        val p = e["playlistPanelVideoRenderer"]
            ?: e.at("playlistPanelVideoWrapperRenderer", "primaryRenderer", "playlistPanelVideoRenderer") ?: return null
        val id = p["videoId"].str ?: return null
        return track(id, p["title"].text, p["longBylineText"].runs, p["thumbnail"].thumb, seconds(p["lengthText"].text), p)
    }

    private fun track(id: String, title: String, runs: List<Run>, art: String?, seconds: Int, badges: JsonElement?): Track {
        val linked = runs.filter { it.pageType == "MUSIC_PAGE_TYPE_ARTIST" || it.pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" }
        val album = runs.firstOrNull { it.pageType == "MUSIC_PAGE_TYPE_ALBUM" }
        val parts = runs.joinToString("") { it.text }.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
        val artists = linked.map { ArtistRef(it.text, it.browseId) }.ifEmpty {
            parts.firstOrNull { it !in KINDS && seconds(it) == 0 && !COUNT.containsMatchIn(it) && it != album?.text }
                ?.let { listOf(ArtistRef(it)) } ?: emptyList()
        }
        return Track(
            id = id, title = title, artists = artists.distinctBy { it.name }, album = album?.text, albumId = album?.browseId,
            durationSec = if (seconds > 0) seconds else parts.firstNotNullOfOrNull { seconds(it).takeIf { s -> s > 0 } } ?: 0,
            art = art, explicit = badges.findAll("iconType").any { it.str == "MUSIC_EXPLICIT_BADGE" },
        )
    }

    companion object {
        private const val SONG = "MUSIC_VIDEO_TYPE_ATV"
        private const val OFFICIAL = "MUSIC_VIDEO_TYPE_OMV"
        private val OTHER_TAKE = Regex("""\b(live|remix|acoustic|instrumental|cover|karaoke|slowed|sped|reverb|session|behind)\b""", RegexOption.IGNORE_CASE)

        internal fun sameSong(song: Track, video: Track): Boolean {
            fun plain(s: String) = s.lowercase().replace(Regex("""[(\[].*?[)\]]"""), " ").replace(Regex("""\b(feat|ft)\b.*"""), " ").filter { it.isLetterOrDigit() }
            val title = plain(song.title)
            return title.isNotEmpty() && title == plain(video.title.substringAfter(" - ").takeIf { plain(it) == title } ?: video.title) &&
                song.artists.any { a -> video.artists.any { plain(it.name) == plain(a.name) } } &&
                OTHER_TAKE.findAll(video.title).all { it.value.lowercase() in song.title.lowercase() }
        }
        private val KINDS = setOf("Song", "Video", "Episode", "Single", "Album", "EP")
        private val COUNT = Regex("""^[\d.,]+[KMB]? (plays|views|likes)$|^\d{4}$""")

        fun seconds(text: String): Int {
            if (!Regex("""\d{1,2}(:\d{2}){1,2}""").matches(text)) return 0
            return text.split(':').fold(0) { a, p -> a * 60 + p.toInt() }
        }
    }
}
