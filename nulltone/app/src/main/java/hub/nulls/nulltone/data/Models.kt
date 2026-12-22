package hub.nulls.nulltone.data

import kotlinx.serialization.Serializable

@Serializable
data class ArtistRef(val name: String, val id: String? = null)

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int = 0,
    val art: String? = null,
    val explicit: Boolean = false,
) {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
    val shareUrl: String get() = "https://music.youtube.com/watch?v=$id"
}

/** Anything that can sit in a shelf or a search result. */
sealed interface Entry {
    val key: String
    val title: String
    val subtitle: String
    val art: String?
}

data class SongEntry(val track: Track) : Entry {
    override val key get() = "s:${track.id}"
    override val title get() = track.title
    override val subtitle get() = track.artistLine
    override val art get() = track.art
}

data class AlbumEntry(val id: String, override val title: String, override val subtitle: String, override val art: String?) : Entry {
    override val key get() = "a:$id"
}

data class PlaylistEntry(val id: String, override val title: String, override val subtitle: String, override val art: String?) : Entry {
    override val key get() = "p:$id"
}

data class ArtistEntry(val id: String, override val title: String, override val subtitle: String, override val art: String?) : Entry {
    override val key get() = "r:$id"
}

data class Shelf(val title: String, val entries: List<Entry>, val moreId: String? = null, val moreParams: String? = null)

data class CollectionPage(
    val id: String,
    val isAlbum: Boolean,
    val title: String,
    val byline: String,
    val bylineId: String?,
    val details: String,
    val art: String?,
    val tracks: List<Track>,
    val continuation: String? = null,
)

data class ArtistPage(
    val id: String,
    val name: String,
    val art: String?,
    val audience: String?,
    val about: String?,
    val topSongs: List<Track>,
    val songsMoreId: String?,
    val shelves: List<Shelf>,
)

/** What the signed-in listener keeps on YouTube Music. */
data class AccountLibrary(val playlists: List<Entry>, val albums: List<Entry>, val artists: List<Entry>)

class SignedOut : java.io.IOException("Your Google sign-in has ended. Sign in again from Settings.")

data class SearchPage(val entries: List<Entry>, val continuation: String?)

enum class SearchFilter(val label: String, val params: String?) {
    All("Top", null),
    Songs("Songs", "EgWKAQIIAWoMEA4QChADEAQQCRAF"),
    Albums("Albums", "EgWKAQIYAWoMEA4QChADEAQQCRAF"),
    Artists("Artists", "EgWKAQIgAWoMEA4QChADEAQQCRAF"),
    Playlists("Playlists", "EgWKAQIoAWoMEA4QChADEAQQCRAF"),
    Videos("Videos", "EgWKAQIQAWoMEA4QChADEAQQCRAF"),
}

/** Google's image host resizes on request, so ask for the size actually being drawn. */
fun artAt(url: String?, px: Int): String? = when {
    url == null -> null
    "googleusercontent.com" in url || "ggpht.com" in url ->
        url.replace(Regex("=[wsh]\\d+.*$"), "") + "=w$px-h$px-p-l90-rj"
    else -> url
}
