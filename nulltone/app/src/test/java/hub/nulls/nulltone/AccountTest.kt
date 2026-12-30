package hub.nulls.nulltone

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import hub.nulls.nulltone.data.*
import hub.nulls.nulltone.ui.accountFrom
import hub.nulls.nulltone.ui.onBlack
import hub.nulls.nulltone.ui.schemeOf
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class AccountTest {
    private val jar = object : Cookies { var all: String? = "SID=a; SAPISID=secret/1; X=y"; val kept = mutableListOf<String>(); override fun get() = all; override fun put(cookie: String) { kept += cookie }; override fun clear() { all = null } }
    private val session = Session(App.instance, jar)
    private val me = Account("Ada", "@ada", authUser = "1", channel = "chan", agent = "Agent")
    private val seen = mutableListOf<RecordedRequest>()

    private fun serve(answer: (path: String, body: String, signed: Boolean) -> MockResponse, test: suspend (Catalog) -> Unit) = MockWebServer().use { s ->
        s.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { synchronized(seen) { seen += request }; return answer(request.url.encodedPath.removePrefix("/youtubei/v1/"), request.body!!.utf8(), request.headers["Cookie"] != null) } }
        s.start(); runBlocking { test(Catalog(OkHttpClient(), session, "http://127.0.0.1:${s.port}")) }
    }
    private fun ok(json: String) = MockResponse(200, okhttp3.Headers.headersOf("Set-Cookie", "SIDCC=new; Path=/"), json)
    private fun tile(id: String, type: String, title: String) = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[{"text":"sub"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}}"""
    private fun song(id: String) = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song $id"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Someone"}]}}}]}}"""

    @Test fun signsTheWayTheSiteDoes() {
        val b = okhttp3.Request.Builder().url(MUSIC); assertTrue(session.sign(b, me, 1_700_000_000)); val r = b.build()
        val want = java.security.MessageDigest.getInstance("SHA-1").digest("1700000000 secret/1 https://music.youtube.com".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("SAPISIDHASH 1700000000_$want", r.header("Authorization")); assertEquals("1", r.header("X-Goog-AuthUser")); assertEquals("chan", r.header("X-Goog-PageId")); assertEquals("Agent", r.header("User-Agent"))
        assertEquals("b", Session.secret("__Secure-3PAPISID=b")); jar.all = "SID=a"; assertFalse(session.sign(okhttp3.Request.Builder().url(MUSIC), me)); assertFalse(session.hasCookies())
    }

    @Test fun readsWhoThePageOpenedAs() {
        assertEquals("2" to "c9", accountFrom("\"{\\\"user\\\":\\\"2\\\",\\\"channel\\\":\\\"c9\\\"}\"", "A").let { it.authUser to it.channel })
        assertEquals("0" to null, accountFrom("null", "A").let { it.authUser to it.channel }); assertNull(accountFrom("\"{\\\"user\\\":\\\"0\\\",\\\"channel\\\":null}\"", "A").channel)
    }

    @Test fun identifiesAndLoadsTheLibrary() = serve({ path, body, signed -> assertTrue(signed); when {
        path == "account/account_menu" -> ok("""{"x":{"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"Ada L"}]},"channelHandle":{"runs":[{"text":"@adal"}]},"accountPhoto":{"thumbnails":[{"url":"//h/p"}]}}}}""")
        "\"continuation\":\"T1\"" in body -> ok("""{"items":[${tile("VLPL2", "MUSIC_PAGE_TYPE_PLAYLIST", "Second")}]}""")
        "FEmusic_liked_playlists" in body -> ok("""{"items":[{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"New playlist"}]}}},${tile("VLLM", "MUSIC_PAGE_TYPE_PLAYLIST", "Liked")},${tile("VLPL1", "MUSIC_PAGE_TYPE_PLAYLIST", "First")}],"continuations":[{"nextContinuationData":{"continuation":"T1"}}]}""")
        "FEmusic_liked_albums" in body -> ok("""{"items":[${tile("MPRE1", "MUSIC_PAGE_TYPE_ALBUM", "Album")}]}""")
        else -> ok("""{"items":[${tile("UC1", "MUSIC_PAGE_TYPE_ARTIST", "Artist")}]}""")
    } }) { c ->
        val a = c.identify(me); assertEquals("Ada L", a.name); assertEquals("https://h/p", a.photo); session.begin(a)
        val l = c.library(); assertEquals(listOf("First", "Second"), l.playlists.map { it.title }); assertTrue(l.albums[0] is AlbumEntry); assertTrue(l.artists[0] is ArtistEntry)
        assertTrue(seen.last().body!!.utf8().contains("\"onBehalfOfUser\":\"chan\"")); assertTrue(jar.kept.any { it.startsWith("SIDCC=new") })
        c.rate("vid", true); assertEquals("/youtubei/v1/like/like", seen.last().url.encodedPath); c.rate("vid", false); assertEquals("/youtubei/v1/like/removelike", seen.last().url.encodedPath)
    }

    private val home = """{"contents":[{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Public"}]}}},"contents":[${tile("MPRE1", "MUSIC_PAGE_TYPE_ALBUM", "Album")}]}}]}"""
    @Test fun carriesOnWithoutAnEndedSignIn() {
        for (refusal in listOf(MockResponse(401), ok("""{"responseContext":{"serviceTrackingParams":[{"params":[{"key":"logged_in","value":"0"}]}]}}"""))) {
            session.begin(me); seen.clear()
            serve({ _, _, signed -> if (signed) refusal else ok(home) }) { c ->
                assertEquals("Public", c.home()[0].title); assertTrue(session.expired.value); assertNull("nothing private in the retry", seen.last().headers["Authorization"]); c.home(); assertEquals("not tried again", 3, seen.size)
                try { c.library(); fail() } catch (_: SignedOut) {}
            }
        }
    }

    @Test fun neverCarriesTheSignInElsewhere() { session.begin(me); MockWebServer().use { other -> other.start(); serve({ _, _, _ -> MockResponse(302, okhttp3.Headers.headersOf("Location", other.url("/").toString())) }) { c -> try { c.home(); fail() } catch (_: java.io.IOException) {}; assertEquals(0, other.requestCount) } } }

    @Test fun likesComeOverOnceNewestFirst() = runBlocking {
        val db = App.instance.db; fun t(n: Int) = Track("L$n", "Song $n", listOf(ArtistRef("X")))
        assertEquals(3, db.importLikes(listOf(t(1), t(2), t(3)), 1000)); assertEquals(1, db.importLikes(listOf(t(0), t(1)), 2000))
        assertEquals(1000L, db.row("L1")!!.likedAt); assertEquals(2000L, db.row("L0")!!.likedAt); db.like(t(2), false); assertNull(db.row("L2")!!.likedAt)
    }

    private fun panel(id: String, type: String) = """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"T"}]},"navigationEndpoint":{"watchEndpoint":{"musicVideoType":"MUSIC_VIDEO_TYPE_$type"}}}}"""
    private fun hit(id: String, title: String, by: String, type: String) = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"overlay":{"watchEndpoint":{"videoId":"$id","musicVideoType":"MUSIC_VIDEO_TYPE_$type"}},
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$by"},{"text":" • "},{"text":"1M views"},{"text":" • "},{"text":"3:20"}]}}}]}}"""

    @Test fun findsTheVideoForASong() {
        val song = Track("song", "Blue (feat. Bo)", listOf(ArtistRef("Ada")))
        fun ask(next: String, search: String = "{}") = run { var got: String? = null; serve({ path, _, signed -> assertTrue("asked as the listener", signed); ok(if ("search" in path) search else next) }) { got = it.videoFor(song) }; got }
        session.begin(me)
        assertEquals("paired by YouTube Music", "vid", ask("""{"contents":[{"playlistPanelVideoWrapperRenderer":{"primaryRenderer":${panel("song", "ATV")},"counterpart":[{"counterpartRenderer":${panel("vid", "OMV")}}]}}]}"""))
        assertEquals("already a video", "song", ask(panel("song", "OMV")))
        val others = listOf(hit("a", "Ada - Blue", "Someone", "UGC"), hit("b", "Blue (Live)", "Ada", "OMV"), hit("c", "Blue Sky", "Ada", "OMV"), hit("d", "Blue", "Bob", "OMV"))
        assertNull("nothing close enough", ask(panel("song", "ATV"), "[${others.joinToString()}]"))
        assertEquals("official one", "e", ask(panel("song", "ATV"), "[${(others + hit("e", "Blue (Official Video)", "Ada", "OMV")).joinToString()}]"))
        session.end(); serve({ _, _, _ -> fail("asked while signed out"); ok("{}") }) { c -> try { c.videoFor(song); fail() } catch (_: SignedOut) {} }
    }

    private fun listed(id: String, title: String, type: String, time: String = "3:00") = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title","navigationEndpoint":{"watchEndpoint":{"videoId":"$id","watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"MUSIC_VIDEO_TYPE_$type"}}}}}]}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$time"}]}}}]}}"""
    private fun album(vararg rows: String) = """{"contents":[{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Album"}]}}},{"musicShelfRenderer":{"contents":[${rows.joinToString(",")}]}}],"microformat":{"microformatDataRenderer":{"urlCanonical":"https://music.youtube.com/playlist?list=OLAK5uy_x"}}}"""
    @Test fun albumsPlayTheRecordingAndNotTheVideo() {
        var list: () -> MockResponse = { ok("""{"musicPlaylistShelfRenderer":{"contents":[${listed("songAAAAAAA", "Intro", "ATV")},${listed("songBBBBBBB", "Hit", "ATV", "2:46")},${listed("songCCCCCCC", "Intro", "ATV")},${listed("vidDDDDDDDD", "Only a video", "OMV")}]}}""") }
        var page = album(listed("songAAAAAAA", "Intro", "ATV"), listed("vidBBBBBBBB", "Hit", "OMV", "4:20"), listed("vidCCCCCCCC", "Intro", "OMV"), listed("vidDDDDDDDD", "Only a video", "OMV"))
        serve({ _, body, _ -> if ("VLOLAK5uy_x" in body) list() else ok(page) }) { c ->
            val t = c.collection("MPREabc").tracks
            assertEquals(listOf("songAAAAAAA", "songBBBBBBB", "songCCCCCCC", "vidDDDDDDDD"), t.map { it.id }); assertEquals("the recording's length", 166, t[1].durationSec); assertEquals("Album", t[1].album)
            list = { MockResponse(500) }; assertEquals("still opens", listOf("songAAAAAAA", "vidBBBBBBBB", "vidCCCCCCCC", "vidDDDDDDDD"), c.collection("MPREabc").tracks.map { it.id })
            page = album(listed("songAAAAAAA", "Intro", "ATV")); seen.clear(); assertEquals(1, c.collection("MPREabc").tracks.size); assertEquals("nothing to replace, so nothing more to load", 1, seen.size)
        }
    }

    @Test fun signingOutForgetsEverything() { session.begin(me); session.likesImported = true; session.end(); assertNull(jar.all); assertNull(Session(App.instance, jar).account.value); assertFalse(session.likesImported) }

    @Test fun everyColourStaysReadable() {
        fun ratio(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }
        for (hue in 0 until 360 step 5) for (vivid in listOf(0f, .5f, 1f)) for (dark in listOf(true, false)) for (black in listOf(false, true)) {
            var s = schemeOf(Accent(hue.toFloat(), vivid), dark, if (dark) darkColorScheme() else lightColorScheme()); if (black && dark) { s = s.onBlack(); assertEquals(Color.Black, s.background) }
            for ((name, fg, bg) in listOf(Triple("text", s.onBackground, s.background), Triple("quiet text", s.onSurfaceVariant, s.background), Triple("quiet on card", s.onSurfaceVariant, s.surfaceContainerHighest), Triple("accent", s.primary, s.background), Triple("button", s.onPrimary, s.primary), Triple("tonal", s.onSecondaryContainer, s.secondaryContainer)))
                assertTrue("$name at $hue/$vivid dark=$dark: ${ratio(fg, bg)}", ratio(fg, bg) >= if (name == "quiet on card") 4f else 4.5f)
        }
    }
}
