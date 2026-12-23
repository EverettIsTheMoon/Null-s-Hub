package hub.nulls.nulltone

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import hub.nulls.nulltone.data.*
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class ProvidersTest {
    private val app get() = App.instance
    private val audio = Random(3).nextBytes(1_700_000)
    private val lrc = "[00:01.00]Hello\n[00:04.00]There"
    private val list = """{"name":"Garage","songs":[
        {"title":"One","artist":"Ada","album":"Demos","duration":100.5,"artwork":"/art/1.jpg","audio":"music/one.mp3","lyrics":"one.lrc"},
        {"title":"Two","artists":["Ada","Bo"],"album":"Demos","audio":"music/two.mp3","lyrics":"$INLINE"},
        {"title":"No audio"}, {"title":"Sneaky","audio":"file:///data/data/hub.nulls.nulltone/files/queue.json"}, 7 ]}"""
    private var body = list
    private var down = false

    @Before fun clean() = runBlocking { app.own.providers.value.forEach { app.own.remove(it) } }

    /** A plain web server: no range support at all. */
    private fun serve(test: suspend (String) -> Unit) = MockWebServer().use { s ->
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                down -> MockResponse(500)
                request.url.encodedPath == "/nulltone.json" -> MockResponse(body = body)
                request.url.encodedPath == "/one.lrc" -> MockResponse(body = lrc)
                request.url.encodedPath == "/music/one.mp3" -> MockResponse.Builder().body(Buffer().write(audio)).build()
                request.url.encodedPath == "/page" -> MockResponse(body = "<html>hi</html>")
                else -> MockResponse(404)
            }
        }
        s.start(); runBlocking { test("http://127.0.0.1:${s.port}") }
    }
    private fun read(id: String): ByteArray {
        val d = app.audio.factory.createDataSource(); d.open(DataSpec(app.audio.uri(id))); val out = ByteArrayOutputStream(); val b = ByteArray(50_000)
        while (true) { val n = d.read(b, 0, b.size); if (n < 0) break; out.write(b, 0, n) }; d.close(); return out.toByteArray()
    }
    private suspend fun refusal(what: String): String = try { app.own.connect(what); fail("accepted $what"); "" } catch (e: IOException) { e.message!! }

    @Test fun aWebListPlaysDownloadsAndHasLyrics() = serve { base ->
        val p = app.own.connect(base); assertEquals("Garage", p.name); assertEquals("only songs with web audio count", listOf("One", "Two"), p.songs.map { it.track.title })
        val (one, two) = p.songs.map { it.track }
        assertEquals("$base/art/1.jpg", one.art); assertEquals(100, one.durationSec); assertEquals("Ada, Bo", two.artistLine); assertEquals(one.albumId, two.albumId)
        assertTrue(one.isOwn); assertArrayEquals(audio, read(one.id))
        app.lyrics.load(one).let { assertTrue(it.lyrics!!.synced); assertEquals("Hello", it.lyrics!!.lines[0].text) }
        assertTrue(app.lyrics.load(two).lyrics!!.synced)
        app.db.queueDownloads(listOf(one)); app.downloads.fetch(one)
        assertArrayEquals("downloads as it is", audio, File(app.db.row(one.id)!!.file!!).readBytes())
        down = true; app.audio.clearCache(); assertArrayEquals("offline", audio, read(one.id))
    }

    @Test fun listsRefreshAndSurviveARestart() = serve { base ->
        val before = app.own.connect(base)
        assertEquals("already in the list", true, "already" in refusal(base))
        body = """[{"title":"One","audio":"music/one.mp3"},{"title":"New","audio":"music/new.mp3"}]"""
        assertEquals(emptyList<String>(), app.own.refresh()); val now = app.own.providers.value.single()
        assertEquals("Garage", now.name); assertEquals(listOf("One", "New"), now.songs.map { it.track.title }); assertEquals("same song, same id", before.songs[0].track.id, now.songs[0].track.id)
        down = true; assertEquals(listOf("Garage"), app.own.refresh()); assertEquals(2, app.own.providers.value.single().songs.size)
        assertEquals(app.own.providers.value, Own(app).providers.value)
    }

    @Test fun badAddressesSayWhy() = serve { base ->
        assertTrue(refusal("$base/page").contains("didn't answer with a song list")); assertTrue(refusal("$base/nope").contains("no song list"))
        body = """{"songs":[]}"""; assertTrue(refusal(base).contains("no songs")); assertTrue(refusal("not an address").contains("web address"))
        assertTrue(app.own.providers.value.isEmpty())
    }

    @Test fun filesBringTheirDetails() = runBlocking {
        val file = mp3("Paper Moon", "Ada", "Night Bus", lrc); val t = app.own.add(file.inputStream(), "x.mp3")!!
        assertEquals("Paper Moon", t.title); assertEquals("Ada", t.artistLine); assertEquals("Night Bus", t.album)
        assertArrayEquals(PIC, File(android.net.Uri.parse(t.art).path!!).readBytes()); assertArrayEquals(file, read(t.id))
        assertEquals("There", app.lyrics.load(t).lyrics!!.lines[1].text)
        app.own.add(file.inputStream(), "again.mp3"); assertEquals("the same file is one song", 1, app.own.providers.value.single().songs.size)
        assertNull("not audio", app.own.add("just text".byteInputStream(), "a.mp3"))
        assertEquals(listOf("Paper Moon"), app.own.search("moon ada", SearchFilter.Songs).map { it.title }); assertEquals("Night Bus", app.own.search("night", SearchFilter.Albums).single().title)
        assertTrue(app.own.collection(t.albumId!!).isAlbum); assertEquals(1, app.own.collection(app.own.providers.value.single().pageId).tracks.size)
        app.db.like(t, true); app.own.remove(t.id)
        assertNull(app.db.row(t.id)); assertTrue(app.own.providers.value.isEmpty()); assertEquals("nothing left behind", 0, app.own.folder.list()!!.size)
    }

    /** Only when this copy is built with songs in it; the public code has none. */
    @Test fun builtInSongsArriveOnce() = runBlocking {
        assumeTrue("everyday.mp3" in app.assets.list("starter").orEmpty())
        app.getSharedPreferences("starter", 0).edit().clear().commit(); app.own.start()
        val t = app.own.providers.value.flatMap { it.songs }.map { it.track }.single { it.title == "Everyday" }
        assertEquals("Limp Bizkit", t.artistLine); assertEquals("Everyday (Single)", t.album); assertTrue(File(android.net.Uri.parse(t.art).path!!).length() > 50_000)
        val l = app.lyrics.load(t).lyrics!!; assertTrue(l.synced); assertEquals(27, l.lines.size)
        app.own.remove(t.id); app.own.start(); assertTrue("removing it lasts", app.own.providers.value.isEmpty())
    }

    @Test fun lyricFramesInEveryEncoding() {
        for ((n, cs) in listOf(0 to Charsets.ISO_8859_1, 1 to Charsets.UTF_16, 2 to Charsets.UTF_16BE, 3 to Charsets.UTF_8)) {
            val gap = if (n == 1 || n == 2) byteArrayOf(0, 0) else byteArrayOf(0)
            assertEquals("Caf\u00e9\nline", Own.unpackLyrics(byteArrayOf(n.toByte()) + "eng".toByteArray() + "d".toByteArray(cs) + gap + "Caf\u00e9\r\nline".toByteArray(cs)))
        }
        assertNull(Own.unpackLyrics(byteArrayOf(1, 2)))
        assertTrue(app.own.parse("https://a.example/x/list.json".toHttpUrl(), """[{"title":"T","audio":"../t.mp3"}]""").songs[0].audio == "https://a.example/t.mp3")
    }

    companion object {
        private const val INLINE = "[00:01.00]In the list\\n[00:02.00]itself"
        val PIC = android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==", 0)
        /** A tag like the ones music programs write, followed by filler. */
        fun mp3(title: String, artist: String, album: String, words: String): ByteArray {
            fun frame(id: String, d: ByteArray) = id.toByteArray() + java.nio.ByteBuffer.allocate(4).putInt(d.size).array() + byteArrayOf(0, 0) + d
            fun text(id: String, s: String) = frame(id, byteArrayOf(1) + s.toByteArray(Charsets.UTF_16))
            val f = text("TIT2", title) + text("TPE1", artist) + text("TALB", album) + frame("APIC", byteArrayOf(0) + "image/png".toByteArray() + byteArrayOf(0, 3, 0) + PIC) +
                frame("USLT", byteArrayOf(1) + "eng".toByteArray() + "".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0) + words.toByteArray(Charsets.UTF_16))
            val n = f.size
            return "ID3".toByteArray() + byteArrayOf(3, 0, 0, (n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte()) + f + Random(5).nextBytes(20_000)
        }
    }
}
