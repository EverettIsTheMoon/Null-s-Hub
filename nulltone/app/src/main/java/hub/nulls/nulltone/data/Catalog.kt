package hub.nulls.nulltone.data

import kotlinx.coroutines.Dispatchers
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

/** Reads YouTube Music's public catalogue: search, home, albums, artists, playlists and radio. */
class Catalog(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mime = "application/json".toMediaType()
    @Volatile private var visitor: String? = null

    private suspend fun call(path: String, body: JsonObjectBuilder.() -> Unit): JsonElement = withContext(Dispatchers.IO) {
        // The web client is versioned by date; a slightly older one is always accepted.
        val version = LocalDate.now(ZoneOffset.UTC).minusDays(3).format(DateTimeFormatter.BASIC_ISO_DATE)
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.$version.01.00")
                    put("hl", "en")
                    put("gl", Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
                    visitor?.let { put("visitorData", it) }
                }
            }
            body()
        }
        val request = Request.Builder().url("https://music.youtube.com/youtubei/v1/$path?prettyPrint=false")
            .header("Origin", "https://music.youtube.com")
            .post(payload.toString().toRequestBody(mime)).build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("YouTube Music returned ${r.code}")
            json.parseToJsonElement(r.body.string()).also { e ->
                e.at("responseContext", "visitorData").str?.let { visitor = it }
            }
        }
    }

    private suspend fun browse(id: String, params: String? = null) =
        call("browse") { put("browseId", id); params?.let { put("params", it) } }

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
        val tracks = shelf["contents"].list.mapNotNull { (row(it["musicResponsiveListItemRenderer"]) as? SongEntry)?.track }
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
        private val KINDS = setOf("Song", "Video", "Episode", "Single", "Album", "EP")
        private val COUNT = Regex("""^[\d.,]+[KMB]? (plays|views|likes)$|^\d{4}$""")

        fun seconds(text: String): Int {
            if (!Regex("""\d{1,2}(:\d{2}){1,2}""").matches(text)) return 0
            return text.split(':').fold(0) { a, p -> a * 60 + p.toInt() }
        }
    }
}
