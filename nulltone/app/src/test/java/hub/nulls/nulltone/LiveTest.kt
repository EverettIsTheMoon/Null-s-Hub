package hub.nulls.nulltone

import hub.nulls.nulltone.data.*
import hub.nulls.nulltone.lyrics.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Talks to the real services. Run with NULLTONE_LIVE=1 when something upstream may have changed. */
class LiveTest {
    private val http = OkHttpClient()
    private val catalog = Catalog(http)
    @Before fun gate() = assumeTrue(System.getenv("NULLTONE_LIVE") == "1")

    private fun check(t: Track) { assertTrue("$t", t.title.isNotBlank() && t.artists.isNotEmpty() && t.artists.none { " • " in it.name } && t.id.length == 11) }

    @Test fun search() = runBlocking {
        for (f in SearchFilter.entries) {
            val p = catalog.search("daft punk", f); println("$f ${p.entries.size} more=${p.continuation != null} ${p.entries.take(4)}")
            assertTrue(p.entries.isNotEmpty())
            when (f) {
                SearchFilter.Songs, SearchFilter.Videos -> p.entries.forEach { check((it as SongEntry).track) }
                SearchFilter.Albums -> assertTrue(p.entries.all { it is AlbumEntry })
                SearchFilter.Artists -> assertTrue(p.entries.all { it is ArtistEntry })
                SearchFilter.Playlists -> assertTrue(p.entries.all { it is PlaylistEntry })
                else -> Unit
            }
        }
        val more = catalog.searchMore(catalog.search("daft punk", SearchFilter.Songs).continuation!!)
        println("more ${more.entries.size}"); assertTrue(more.entries.isNotEmpty())
        println(catalog.suggestions("daft p"))
    }

    @Test fun browse() = runBlocking {
        val home = catalog.home() + catalog.explore(); home.forEach { println("${it.title} ${it.entries.size} ${it.moreId} ${it.entries.first()}") }
        assertTrue(home.size >= 3)
        val a = catalog.artist("UCh0RKLTKbBM00745qtoN35A"); println("${a.name} ${a.audience} ${a.songsMoreId} ${a.topSongs}"); a.shelves.forEach { println(" ${it.title} ${it.entries.map { e -> e.title }}") }
        assertTrue(a.topSongs.isNotEmpty())
        val album = catalog.collection((a.shelves.first().entries.first() as AlbumEntry).id)
        println("${album.title} | ${album.byline} | ${album.details}"); album.tracks.forEach { println("  $it"); check(it); assertTrue(it.durationSec > 0) }
        val radio = catalog.radio("UE1Vl6IY5qQ"); println("radio ${radio.size} ${radio.take(3)}"); assertTrue(radio.size > 10); radio.forEach(::check)
        assertEquals("Balboa", catalog.track("UE1Vl6IY5qQ")!!.title)
    }

    @Test fun albumsHoldTheRecordings() = runBlocking {
        val t = catalog.collection("MPREb_RfjCV47rBM6").tracks; assertTrue(t.isNotEmpty())
        val hits = catalog.search("limp bizkit significant other", SearchFilter.Albums).entries.first() as AlbumEntry
        val album = catalog.collection(hits.id); val again = catalog.collection(hits.id).tracks.map { it.id }; println("${album.title} ${album.tracks.map { it.title to it.id }}")
        assertEquals("steady", again, album.tracks.map { it.id }); assertFalse("Break Stuff isn't its video", "ZpUYjpKg9KY" in again)
        assertEquals("every one is a recording", emptyList<String>(), album.tracks.filter { catalog.officialVideo(it) == it.id }.map { it.title })
    }

    @Test fun comments() = runBlocking {
        val c = Comments(http) { catalog.officialVideo(it) }; val song = Track("BMbDh19y3q4", "Blinding Lights", listOf(ArtistRef("The Weeknd")))
        val (page, video) = c.about(song)!!; println("${page.count} video=$video ${page.comments.size}"); assertTrue(video); assertTrue(page.comments.size > 5 && page.count.isNotBlank())
        assertTrue(c.more(page.next!!).comments.isNotEmpty()); assertTrue(c.more(page.newest!!).comments.isNotEmpty()); assertTrue(c.more(page.comments.first { it.repliesToken != null }.repliesToken!!).comments.isNotEmpty())
        assertFalse(c.of(song.id)!!.comments.isEmpty())
    }

    @Test fun longPlaylistsLoadCompletely() = runBlocking {
        val p = catalog.collection("PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI"); val all = catalog.allTracks(p)
        println("${p.title} | ${p.byline} | ${p.details} first=${p.tracks.size} all=${all.size}"); assertTrue(all.size > p.tracks.size || p.continuation == null)
    }

    @Test fun audioBytesArrive() {
        val s = Streams(http)
        for (q in Quality.entries) {
            val a = s.resolve("UE1Vl6IY5qQ", q); println("$q itag=${a.itag} ${a.kbps} ${a.codec}")
            for (from in listOf(0, 500_000)) http.newCall(Request.Builder().url(a.url).header("User-Agent", WEB_AGENT).header("Range", "bytes=$from-${from + 199_999}").build()).execute().use {
                assertEquals(206, it.code); assertEquals(200_000, it.body.bytes().size)
            }
        }
    }

    @Test fun lyrics() = runBlocking {
        val c = LyricsClient(http) { catalog.plainLyrics(it) }
        val balboa = catalog.track("UE1Vl6IY5qQ")!!
        val hit = c.find(balboa, DEFAULT_SOURCES)!!; println("${hit.source} ${hit.synced} ${hit.title}"); assertTrue(hit.synced)
        assertEquals(SourceKind.Lrclib, c.detect("lrclib.net").kind)
        assertTrue(runCatching { c.detect("example.com") }.isFailure)
        val viaTemplate = LyricsSource("t", "https://lrclib.net/api/get?track_name={title}&artist_name={artist}&duration={duration}", SourceKind.Template)
        assertTrue(c.find(balboa, listOf(viaTemplate))!!.synced)
        val yt = c.find(Track("4D7u5KF7SP8", "Get Lucky"), DEFAULT_SOURCES.takeLast(1)); println("yt lines=${yt?.raw?.lines()?.size}")
    }
}
