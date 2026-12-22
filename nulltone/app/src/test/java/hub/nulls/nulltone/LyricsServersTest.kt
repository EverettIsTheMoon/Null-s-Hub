package hub.nulls.nulltone

import hub.nulls.nulltone.data.ArtistRef
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.lyrics.*
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.MessageDigest

/** Adding, using and publishing to servers other than lrclib.net, against a stand-in that follows LRCLIB's documented rules. */
class LyricsServersTest {
    private val server = MockWebServer()
    private val client = LyricsClient(OkHttpClient()) { null }
    private val song = Track("vid123", "Blue Door", listOf(ArtistRef("Ada")), album = "Rooms", durationSec = 100)
    private val synced = "[00:01.00]one\\n[00:05.50]two"
    private val target = "000FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"
    private var published: String? = null
    private var handler: (RecordedRequest) -> MockResponse = ::lrclib

    private fun reply(code: Int, body: String) = MockResponse(code = code, body = body)
    private fun lrclib(r: RecordedRequest): MockResponse {
        val item = """{"id":1,"trackName":"Blue Door","artistName":"Ada","albumName":"Rooms","duration":100,"instrumental":false,"plainLyrics":"one\ntwo","syncedLyrics":"$synced"}"""
        return when (r.url.encodedPath) {
            "/api/get", "/api/get-cached" -> reply(200, item)
            "/api/search" -> reply(200, "[$item]")
            "/api/request-challenge" -> reply(200, """{"prefix":"abc","target":"$target"}""")
            "/api/publish" -> {
                val (prefix, nonce) = r.headers["X-Publish-Token"]!!.split(":")
                val hash = MessageDigest.getInstance("SHA-256").digest((prefix + nonce).toByteArray()).joinToString("") { "%02X".format(it) }
                if (prefix != "abc" || hash > target) reply(400, """{"message":"The provided publish token is incorrect"}""")
                else { published = r.body!!.utf8(); reply(201, "") }
            }
            else -> reply(404, """{"message":"nope"}""")
        }
    }

    @Before fun up() { server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = handler(request) }; server.start() }
    @After fun down() = server.close()
    private val address get() = "http://127.0.0.1:${server.port}"

    @Test fun addsAnLrclibLikeServerByAddressAndUsesIt() = runBlocking {
        val s = client.detect(address)
        assertEquals(SourceKind.Lrclib, s.kind)
        assertEquals(address, client.detect("$address/api/").url)
        val l = LyricsParser.parse(client.find(song, listOf(s))!!.raw, "t")!!
        assertTrue(l.synced); assertEquals(listOf(1000L, 5500L), l.lines.map { it.startMs })
    }

    @Test fun refusesAServerThatIsSomethingElse() = runBlocking {
        handler = { reply(200, "<html>hello</html>") }
        try { client.detect(address); fail("accepted a web page") } catch (e: IOException) { println(e.message) }
    }

    @Test fun usesAnAddressTemplate() = runBlocking {
        handler = { r -> if (r.url.queryParameter("song") == "Blue Door" && r.url.queryParameter("by") == "Ada" && r.url.queryParameter("len") == "100") reply(200, """{"data":{"lrc":"$synced"}}""") else reply(404, "") }
        val s = client.detect("$address/find?song={title}&by={artist}&len={duration}")
        assertEquals(SourceKind.Template, s.kind)
        assertTrue(LyricsParser.parse(client.find(song, listOf(s))!!.raw, "t")!!.synced)
    }

    @Test fun aBrokenServerDoesNotHideAWorkingOne() = runBlocking {
        val good = client.detect(address)
        val bad = LyricsSource("bad", "http://127.0.0.1:1", SourceKind.Lrclib)
        assertNotNull(client.find(song, listOf(bad, good)))
    }

    @Test fun skipsSourcesThatAreTurnedOff() = runBlocking {
        assertNull(client.find(song, listOf(client.detect(address).copy(enabled = false))))
    }

    @Test fun publishesWithAValidProofOfWork() = runBlocking {
        client.publish(client.detect(address), "Blue Door", "Ada", "Rooms", 100, listOf(Line(1000, "one"), Line(5500, "two"))) {}
        assertTrue(published!!, "\"trackName\":\"Blue Door\"" in published!! && "[00:01.00]" in published!! && "\"duration\":100" in published!!)
    }

    @Test fun reportsWhatTheServerSaidWhenPublishingFails() = runBlocking {
        val s = client.detect(address)
        handler = { r -> if (r.url.encodedPath == "/api/publish") reply(400, """{"message":"Album is required"}""") else lrclib(r) }
        try { client.publish(s, "a", "b", "", 1, listOf(Line(0, "x"))) {}; fail() } catch (e: IOException) { assertEquals("Album is required", e.message) }
    }
}
