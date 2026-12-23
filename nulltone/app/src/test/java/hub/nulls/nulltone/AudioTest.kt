package hub.nulls.nulltone

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import hub.nulls.nulltone.data.*
import hub.nulls.nulltone.player.PiecewiseSource
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class AudioTest {
    private val song = Random(1).nextBytes(2_500_000)
    private var asked = 0

    /** Like YouTube on a bad day: refuses open-ended requests, serves bounded ones. */
    private fun serve(test: (String) -> Unit) = MockWebServer().use { server ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked++
                val (from, to) = Regex("bytes=(\\d+)-(\\d*)").find(request.headers["Range"].orEmpty())?.destructured ?: return MockResponse(403)
                if (to.isEmpty()) return MockResponse(403)
                if (from.toInt() >= song.size) return MockResponse(416)
                val end = minOf(to.toInt(), song.size - 1)
                return MockResponse.Builder().code(206).setHeader("Content-Range", "bytes $from-$end/${song.size}").body(Buffer().write(song, from.toInt(), end - from.toInt() + 1)).build()
            }
        }
        server.start(); test("http://127.0.0.1:${server.port}/a")
    }

    private fun read(url: String, from: Long, length: Long = C.LENGTH_UNSET.toLong()): ByteArray {
        val source = PiecewiseSource(OkHttpDataSource.Factory(OkHttpClient()).createDataSource()) { Uri.parse(url) }
        val promised = source.open(DataSpec.Builder().setUri("nulltone:x").setPosition(from).setLength(length).build())
        val out = ByteArrayOutputStream(); val b = ByteArray(30_000)
        while (true) { val n = source.read(b, 0, b.size); if (n == C.RESULT_END_OF_INPUT) break; out.write(b, 0, n) }
        source.close(); assertEquals("length known up front", promised, out.size().toLong()); return out.toByteArray()
    }

    @Test fun picksAPictureThePhoneCanShow() {
        val all = listOf(VideoSource("a", 1080, "avc1.64"), VideoSource("b", 720, "avc1.4d"), VideoSource("c", 480, "avc1.4d"), VideoSource("d", 720, "av01.0"), VideoSource("e", 720, "vp9"))
        assertEquals("b", Streams.pickVideo(all, 720)!!.url); assertEquals("c", Streams.pickVideo(all, 480)!!.url); assertEquals("e", Streams.pickVideo(all.drop(3), 720)!!.url); assertEquals("smallest if all are too big", "c", Streams.pickVideo(all, 100)!!.url); assertNull(Streams.pickVideo(emptyList(), 720))
    }

    @Test fun readsAWholeSongInPieces() = serve { url -> assertArrayEquals(song, read(url, 0)); assertEquals(3, asked) }
    @Test fun startsAnywhere() = serve { url -> assertArrayEquals(song.copyOfRange(1_300_000, song.size), read(url, 1_300_000)) }
    @Test fun readsJustAPart() = serve { url -> assertArrayEquals(song.copyOfRange(1_000_000, 2_200_000), read(url, 1_000_000, 1_200_000)) }
    @Test fun reportsARefusal() = MockWebServer().use { s -> s.start(); s.enqueue(MockResponse(403))
        try { read("http://127.0.0.1:${s.port}/", 0); fail() } catch (e: HttpDataSource.InvalidResponseCodeException) { assertEquals(403, e.responseCode) } }

    private val track = Track("local", "Local", listOf(ArtistRef("Ada")), durationSec = 100)
    private fun link(url: String, itag: Int, kbps: Int) = AudioSource(url, itag, kbps, "Opus", System.currentTimeMillis() + 3_600_000)
    private fun play(from: Long): ByteArray {
        val d = App.instance.audio.factory.createDataSource(); d.open(DataSpec.Builder().setUri(App.instance.audio.uri("local")).setPosition(from).build())
        val out = ByteArrayOutputStream(); val b = ByteArray(50_000); while (true) { val n = d.read(b, 0, b.size); if (n < 0) break; out.write(b, 0, n) }; d.close(); return out.toByteArray()
    }

    @Test fun streamsThenPlaysFromCacheThenFromTheDownload() = serve { url -> runBlocking {
        val app = App.instance; app.streams.put("local", listOf(link(url, 251, 160), link("$url/low", 249, 50)))
        assertArrayEquals(song, play(0)); val after = asked
        assertArrayEquals(song.copyOfRange(700_000, song.size), play(700_000)); assertEquals("second listen uses no data", after, asked)

        app.db.putLyrics(LyricsRow("local", "[00:01.00]hi", "t", System.currentTimeMillis(), pinned = true)); app.db.queueDownloads(listOf(track))
        app.downloads.fetch(track)
        val row = app.db.row("local")!!; assertEquals(DownloadState.Done, row.download); assertArrayEquals(song, File(row.file!!).readBytes())
        app.audio.clearCache(); val done = asked; assertArrayEquals(song, play(0)); assertEquals("downloads need no network", done, asked)
        app.downloads.remove("local"); assertFalse(File(row.file!!).exists())
    } }

    @Test fun downloadsKeepTheirLyrics() = MockWebServer().use { server -> runBlocking {
        val app = App.instance; var up = true; var words = "[00:01.00]kept"
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = if (!up) MockResponse(500) else if (words.isEmpty()) MockResponse(404) else MockResponse(200, okhttp3.Headers.headersOf(), words) }
        server.start(); val source = hub.nulls.nulltone.lyrics.LyricsSource("Test", "http://127.0.0.1:${server.port}/{title}", hub.nulls.nulltone.lyrics.SourceKind.Template)
        app.settings.edit { it.copy(sources = listOf(source)) }
        app.db.remember(track); app.db.setDownload("local", DownloadState.Done, "x", 1); app.db.remember(track.copy(id = "streamed"))
        assertEquals(listOf("local"), app.db.downloadsWithoutLyrics().map { it.id })
        up = false; try { app.lyrics.load(track); fail() } catch (_: java.io.IOException) {}
        // The pretend phone starts out with no connection.
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java); val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        up = true; app.downloads.fillLyrics(); assertTrue("found on a later try", app.db.downloadsWithoutLyrics().isEmpty())
        app.lyrics.load(track.copy(id = "streamed"))

        app.lyrics.sourcesChanged(); assertNull(app.db.lyrics("streamed")); assertEquals("[00:01.00]kept", app.db.lyrics("local")!!.raw)
        up = false; assertEquals("kept", app.lyrics.load(track).lyrics!!.lines[0].text)
        up = true; words = ""; assertEquals("kept", app.lyrics.load(track).lyrics!!.lines[0].text)
        app.lyrics.sourcesChanged(); words = "[00:02.00]newer"; assertEquals("newer", app.lyrics.load(track).lyrics!!.lines[0].text)
    } }

    @Test fun downloadsARealSong() = runBlocking {
        assumeTrue(System.getenv("NULLTONE_LIVE") == "1")
        val app = App.instance; val t = Track("UE1Vl6IY5qQ", "Balboa", listOf(ArtistRef("Spilly Cave")), album = "Sixty-Four", durationSec = 158)
        app.db.queueDownloads(listOf(t))
        try { app.downloads.fetch(t) } catch (e: NetworkRefused) { println("SKIPPED: ${e.message}"); assumeTrue(false) }
        val row = app.db.row(t.id)!!; val file = File(row.file!!)
        println("downloaded ${row.fileSize} bytes, header ${file.inputStream().use { it.readNBytes(4) }.joinToString("") { "%02x".format(it) }}")
        assertEquals(DownloadState.Done, row.download); assertEquals(row.fileSize, file.length()); assertTrue(file.length() > 1_000_000)
        assertTrue("lyrics come along", app.db.lyrics(t.id)!!.raw.contains("[0"))
        file.copyTo(File("build/balboa.audio"), true)
        app.downloads.remove(t.id); assertFalse(file.exists())
    }
}
