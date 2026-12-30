package hub.nulls.nulltone

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.util.UnstableApi
import hub.nulls.nulltone.data.*
import hub.nulls.nulltone.lyrics.Line
import hub.nulls.nulltone.lyrics.LyricsParser
import hub.nulls.nulltone.player.clip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Drives the real screens. With NULLTONE_LIVE=1 they also load real pages; pictures land in build/shots. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = App::class, qualifiers = "w411dp-h891dp-xhdpi")
class ScreensTest {
    private val fake = FakePlayer()
    private val art = "https://yt3.googleusercontent.com/We6OxRKOQSVQ8OHLuUvALHgbiiDiAQ7WwksaIQCl16K2IpbRov_jRDSAgbRwt5xfWsyvysTKERkN5gwJ=w544-h544-l90-rj"
    private val cave = listOf(ArtistRef("Spilly Cave", "UCh0RKLTKbBM00745qtoN35A"))
    private val songs = listOf("UE1Vl6IY5qQ" to "Balboa", "NCd9arfglBk" to "Archfiend", "mR6A6wjSD1U" to "Deceiver", "o0oF4qL4ErE" to "Ass 2", "KcS-4hlku9o" to "Mancer")
        .map { (id, t) -> Track(id, t, cave, "Sixty-Four", "MPREb_RfjCV47rBM6", 158, art) }
    private val lines = List(24) { Line(it * 5000L, if (it % 8 == 7) "" else "This is line number $it") }
    private val live = System.getenv("NULLTONE_LIVE") == "1"
    private val app get() = App.instance

    /** Before the app opens, so it never goes looking for the real playback service. */
    @get:Rule(order = 0) val setUp = object : org.junit.rules.ExternalResource() { override fun before() { app.player.attach(fake) } }
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    @Before fun start() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware"); app.settings.edit { Prefs() }
        ui.mainClock.autoAdvance = false
        runBlocking { app.db.putLyrics(LyricsRow(songs[0].id, LyricsParser.toLrc(lines), "LRCLIB", System.currentTimeMillis(), pinned = true)) }
        pass(500)
    }

    /** Lets real work (network, disk) and animations both move along. */
    private fun pass(ms: Long) { repeat((ms / 100).toInt().coerceAtLeast(1)) { Thread.sleep(15); shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); ui.mainClock.advanceTimeBy(100) } }
    private fun until(what: String, seconds: Int = 25, ok: () -> Boolean) { val end = System.currentTimeMillis() + seconds * 1000; while (!ok()) { if (System.currentTimeMillis() > end) { shot("failed"); fail("Never saw: $what") }; pass(100) } }
    private fun shown(t: String, part: Boolean = false) = ui.onAllNodes(hasText(t, part) or hasContentDescription(t, part)).fetchSemanticsNodes().isNotEmpty()
    private fun tap(t: String, i: Int = 0) { until("$t to tap") { shown(t) }; ui.onAllNodes((hasText(t) or hasContentDescription(t)))[i].performClick(); pass(700) }
    private fun shot(name: String) {
        if (!live) return
        repeat(25) { Thread.sleep(60); pass(100) }
        val f = File("build/shots").apply { mkdirs() }.resolve("$name.png")
        val v = ui.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        // Glass is made of GPU effects, which a plain canvas leaves out.
        if (name.startsWith("glass") || name == "themes-dark") { f.outputStream().use { ui.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }; return }
        ui.runOnUiThread {
            val c = android.graphics.Canvas(b); v.draw(c)
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let { d -> c.drawColor(0x66000000); c.translate((v.width - d.width) / 2f, (v.height - d.height) / 2f); d.draw(c) }
        }; f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun play() { ui.runOnUiThread { app.player.play(songs) }; pass(800) }

    @Test fun playerFollowsTheLyrics() {
        play(); assertTrue(shown("Balboa"))
        fake.at = 10_500; pass(600); assertTrue("mini player shows the current line", shown("This is line number 2"))
        ui.runOnUiThread { }; ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500)
        until("the full player") { shown("Show Lyrics") }; shot("player")
        assertTrue("clock moves by itself", shown("0:10")); fake.at = 61_000; pass(500); assertTrue(shown("1:01"))
        tap("Show Lyrics"); pass(1500); shot("lyrics")
        ui.onNodeWithText("This is line number 13").performClick(); pass(600); assertEquals(65_000, fake.at)
    }

    @Test fun switchesBetweenAudioAndVideo() {
        play(); ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500); fake.at = 30_000
        tap("Video"); until("the way in") { shown("Sign in with Google in Settings", part = true) }; assertFalse(app.player.wantsVideo); assertNull(fake.currentMediaItem!!.clip)
        app.player.lookUp = { if (it.title == "Balboa") "vid1" else null }
        app.player.signedIn = { true }
        tap("Video"); until("the reason") { shown("You're offline", part = true) }; assertFalse(app.player.wantsVideo)
        app.getSystemService(android.net.ConnectivityManager::class.java).let { net -> val can = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance(); shadowOf(can).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); shadowOf(net).setNetworkCapabilities(net.activeNetwork, can) }
        tap("Video"); until("the video to be playing") { fake.currentMediaItem?.clip == "vid1" }
        assertEquals("Balboa", app.player.current?.title); assertEquals("same place in the song", 30_000, fake.currentPosition); assertNotNull("has a screen", fake.output); assertEquals(5, fake.mediaItemCount); shot("video")
        tap("Show Lyrics"); pass(900); assertNull("nothing to show it on", fake.output); tap("Hide Lyrics"); pass(900); assertNotNull(fake.output)
        tap("Next"); until("no video for the next one") { shown("There's no video for Archfiend") }; assertNull(fake.currentMediaItem!!.clip)
        tap("Audio"); pass(300); assertTrue("songs already passed too", (0 until fake.mediaItemCount).all { fake.getMediaItemAt(it).clip == null }); tap("Video")
        tap("Previous"); if (app.player.current?.title != "Balboa") tap("Previous"); until("back on the video") { fake.currentMediaItem?.clip == "vid1" }
        tap("Audio"); pass(500); assertNull(fake.currentMediaItem!!.clip); assertNull(fake.output); assertEquals("Balboa", app.player.current?.title)
    }

    @Test fun showsWhatPeopleSaid() = mockwebserver3.MockWebServer().use { server ->
        fun go(t: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$t"}}}}"""
        fun said(n: String, text: String, replies: String = "") = """{"commentEntityPayload":{"key":"k$n","properties":{"commentId":"$n","content":{"content":"$text"},"publishedTime":"1 year ago"},"author":{"displayName":"@someone$n"},"toolbar":{"likeCountNotliked":"12","replyCount":"$replies"}}}"""
        fun page(items: List<Pair<String, String>>, extra: String = "") = """{"continuationItems":[$extra${items.joinToString(",") { (n, _) -> """{"commentThreadRenderer":{"commentViewModel":{"commentKey":"k$n"}${if (n == "1") ""","replies":{"x":${go("REPLIES")}}""" else ""}}}""" }}${if (extra.isNotEmpty()) "," + go("MORE") else ""}],"words":[${items.joinToString(",") { (n, t) -> said(n, t, if (n == "1") "1" else "") }}]}"""
        val header = """{"commentsHeaderRenderer":{"countText":{"runs":[{"text":"37"}]},"subMenuItems":[{"continuationCommand":{"token":"TOP"}},{"continuationCommand":{"token":"NEW"}}]}},"""
        var broken = true
        server.dispatcher = object : mockwebserver3.Dispatcher() { override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse { val b = request.body!!.utf8()
            return if (broken) mockwebserver3.MockResponse(500) else mockwebserver3.MockResponse.Builder().body(when {
                "NCd9arfglBk" in b -> """{"contents":[]}"""
                "REPLIES" in b -> """{"continuationItems":[{"commentViewModel":{"commentKey":"kr"}}],"words":[${said("r", "A reply to it")}]}"""
                "MORE" in b -> page(listOf("7" to "From the next page"))
                "NEW" in b -> page(listOf("9" to "Just now"), header)
                "\"videoId\"" in b -> """{"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","contents":[${go("FIRST")}]}}"""
                else -> page(listOf("1" to "First of all", "2" to "And another"), header)
            }).build() } }
        server.start(); app.comments = Comments(okhttp3.OkHttpClient(), "http://127.0.0.1:${server.port}")
        play(); ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500); assertEquals("nothing is fetched until asked for", 0, server.requestCount)
        tap("Show Comments"); until("the trouble") { shown("Couldn't get comments") }; broken = false; tap("Try again")
        until("the first page") { shown("First of all") }; assertTrue("count", shown("37 comments")); assertTrue("likes", shown("12")); until("the next page by itself") { shown("From the next page") }; shot("comments")
        tap("1 reply"); until("the reply") { shown("A reply to it") }; tap("Hide replies"); assertFalse(shown("A reply to it"))
        tap("Newest"); until("the newest") { shown("Just now") }; assertFalse(shown("First of all"))
        tap("Next"); until("none allowed") { shown("Comments are off") }; tap("Hide Comments"); assertFalse(shown("Comments are off")); app.comments = null
    }

    @Test fun draggingTheSeekBarShowsTheWords() {
        play(); ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500)
        ui.onNodeWithContentDescription("Position").performTouchInput { down(centerLeft); moveTo(percentOffset(.2f, .5f)); moveTo(percentOffset(.4f, .5f)) }
        pass(500); assertEquals("nothing jumps while dragging", 0, fake.at); assertTrue(shown("This is line number 12")); shot("drag")
        ui.onNodeWithContentDescription("Position").performTouchInput { up() }; pass(400)
        assertEquals(63_200f, fake.at.toFloat(), 900f)
    }

    @Test fun queueCanBeReorderedShuffledAndTrimmed() {
        play(); ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500); tap("Show Up next"); pass(1000); shot("queue")
        val titles = { app.player.queue.map { it.track.title } }
        ui.onAllNodesWithContentDescription("Drag to reorder", useUnmergedTree = true)[3].performTouchInput { down(center) }
        repeat(12) { ui.onAllNodes(isRoot())[0].performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, -21f)) }; pass(100) }; shot("queue-drag")
        ui.onAllNodes(isRoot())[0].performTouchInput { up() }; pass(800)
        assertTrue("moved up: ${titles()}", titles().indexOf("Ass 2") < 3); assertEquals(5, titles().size)
        val before = titles()
        tap("Shuffle"); assertEquals("Balboa", titles()[0]); assertEquals(before.toSet(), titles().toSet())
        tap("Turn shuffle off"); assertEquals(before, titles())
        tap("Remove Deceiver"); assertFalse("Deceiver" in titles())
        tap("Clear"); assertEquals(listOf("Balboa"), titles())
    }

    @Test fun tappingAlongMakesSyncedLyrics() {
        play(); fake.at = 0; ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500); tap("Show Lyrics"); tap("Lyrics options"); pass(800); shot("lyrics-options")
        tap("Edit or re-sync"); pass(1500); shot("sync")
        until("the editor") { shown("Tap along") }; tap("Edit words")
        ui.onNode(hasSetTextAction()).performTextReplacement("Alpha\nBeta\nGamma"); pass(300); tap("Start tapping")
        for (ms in listOf(1000L, 2500L, 4000L)) { fake.at = ms; ui.onNodeWithText("Tap when this line starts").performTouchInput { down(center) }; pass(200); ui.onAllNodes(isRoot())[0].performTouchInput { up() }; pass(200) }
        until("all lines timed") { shown("Publish") }; shot("synced")
        tap("Publish"); assertTrue(shown("Publish for everyone")); shot("publish"); tap("Cancel")
        tap("Save"); pass(500)
        val saved = runBlocking { app.lyrics.load(songs[0]) }
        assertEquals(listOf(1000L, 2500L, 4000L), saved.lyrics!!.lines.map { it.startMs }); assertTrue(saved.pinned)
    }

    @Test fun libraryKeepsPlaylistsAndLikes() {
        runBlocking { app.db.like(songs[1], true) }
        // Made directly: Robolectric never settles while any text field is open in a dialog, even a bare Material one.
        val id = runBlocking { app.db.addPlaylist(PlaylistRow(name = "Road trip", createdAt = 1)) }
        tap("Library"); tap("Road trip"); until("empty playlist") { shown("This playlist is empty") }
        assertEquals(3, runBlocking { app.db.addTo(id, songs.take(3)) }); until("songs") { shown("Deceiver") }; shot("playlist")
        tap("Back"); until("library") { shown("Road trip") }; shot("library"); tap("Liked songs"); until("liked song") { shown("Archfiend") }
    }

    @Test fun downloadsOpenByAlbum() {
        val other = Track("solo", "Lone song", listOf(ArtistRef("Someone")), "Other / Record?", null, 100); val loose = Track("loose", "No album", cave)
        runBlocking {
            // One song came first on its own; downloading the album afterwards puts it back in its place.
            app.db.queueDownloads(listOf(songs[2])); app.db.setDownload(songs[2].id, DownloadState.Done, "x", 5 shl 20); Thread.sleep(5)
            app.db.queueDownloads(listOf(other, loose)); Thread.sleep(5); app.db.queueDownloads(songs)
            assertEquals("not fetched twice", DownloadState.Done, app.db.row(songs[2].id)!!.download)
            (songs.take(4) + other + loose).forEach { app.db.setDownload(it.id, DownloadState.Done, "x", 5 shl 20) }
        }
        tap("Library"); tap("Downloads"); until("songs") { shown("No album") }; tap("Albums"); until("albums") { shown("Sixty-Four") }
        assertTrue(shown("Spilly Cave • 4 of 5 songs")); assertTrue(shown("Other / Record?")); assertFalse(shown("No album")); shot("downloads-albums")
        tap("Other / Record?"); until("album without an id") { shown("Lone song") }; tap("Back")
        tap("Sixty-Four"); until("album page") { shown("Archfiend") }; assertTrue(shown("4 songs downloaded • 1 on the way", true)); shot("downloads-album")
        tap("Deceiver"); assertEquals(songs.take(4).map { it.title }, app.player.queue.map { it.track.title }); assertEquals("Deceiver", app.player.current!!.title)
        runBlocking { songs.forEach { app.db.setDownload(it.id, DownloadState.None, null, 0) } }; until("back at the albums") { !shown("Archfiend") && shown("Other / Record?") }
        assertTrue("the choice is kept", app.settings.now.downloadsByAlbum); tap("Songs"); until("songs") { shown("No album") }
    }

    @Test fun songMenuDoesWhatItSays() {
        play(); runBlocking { app.db.like(songs[4], true) }; tap("Library"); tap("Liked songs"); until("song") { shown("Mancer") }
        tap("Options for Mancer"); pass(600); shot("menu"); tap("Play next"); assertEquals("Mancer", app.player.queue[1].track.title)
    }

    @Test fun yourOwnMusicShowsUpEverywhere() {
        runBlocking { app.own.providers.value.forEach { app.own.remove(it) }
            app.own.add(ProvidersTest.mp3("Paper Moon", "Ada", "Night Bus", "[00:01.00]First line\n[00:05.00]Second line").inputStream(), "x.mp3") }
        pass(800); until("home shelf") { shown("On this phone") && shown("Paper Moon") }
        tap("Settings"); tap("Music providers"); until("providers") { shown("Choose files") && shown("YouTube Music") && shown("On this phone") }; shot("providers")
        tap("On this phone"); until("its songs") { shown("Paper Moon") }; ui.onAllNodesWithText("Paper Moon")[0].performClick(); pass(900)
        assertEquals("Paper Moon", app.player.current?.title)
        fake.at = 5_500; until("its own lyrics in the mini player") { shown("Second line") }
        tap("Back"); tap("Back"); tap("Back"); tap("Library"); until("library") { shown("Your music") && shown("Night Bus") }; shot("own-library")
    }

    @Test fun lyricsSourcesAndSettings() {
        tap("Settings"); shot("settings"); tap("Lyrics sources"); until("sources") { shown("LRCLIB") }
        ui.onNode(hasSetTextAction()).performTextInput("https://example.com/find?song={title}&by={artist}"); pass(200); tap("Check and add"); until("added") { shown("example.com") }
        assertEquals("example.com", app.settings.now.sources[0].name); shot("sources")
        tap("Remove example.com"); assertFalse(app.settings.now.sources.any { it.name == "example.com" })
    }

    @Test fun themesChangeTheWholeApp() {
        play(); tap("Settings"); tap("Themes"); shot("themes")
        tap("Dark"); assertEquals(ThemeMode.Dark, app.settings.now.theme)
        tap("Pure black"); assertTrue(app.settings.now.pureBlack); tap("Violet"); assertEquals(295f, app.settings.now.accent!!.hue)
        tap("Liquid glass"); assertTrue(app.settings.now.glass); shot("themes-dark")
        ui.onNodeWithContentDescription("Hue").performTouchInput { click(center) }; pass(300); assertEquals(180f, app.settings.now.accent!!.hue, 3f)
        tap("Nulltone"); assertNull(app.settings.now.accent)
        tap("Home"); if (live) until("home") { shown("See all") }; pass(500); shot("glass-home")
        ui.onAllNodesWithText("Balboa")[0].performClick(); pass(1500); shot("glass-player"); tap("Show Lyrics"); pass(1200); shot("glass-lyrics")
        ui.activityRule.scenario.recreate(); pass(800); assertTrue("choices are kept", app.settings.now.glass && app.settings.now.pureBlack)
    }

    @Test fun lightGlass() { app.settings.edit { it.copy(glass = true) }; play(); if (live) until("home") { shown("See all") }; ui.onAllNodes(hasScrollAction())[0].performTouchInput { swipeUp() }; pass(800); shot("glass-light") }

    @Test fun qualityIsEasyToFind() {
        tap("Settings"); assertTrue(shown("Audio quality")); assertTrue(shown("Download quality"))
        tap("On Wi-Fi"); assertEquals("streaming never claims 320", 1, ui.onAllNodesWithText("320 kbps").fetchSemanticsNodes().size); tap("Data saver"); assertEquals(Quality.Saver, app.settings.now.wifiQuality)
        tap("Download quality"); tap("Balanced")
        assertEquals(Quality.Balanced, app.settings.now.downloadQuality)
    }

    @Test fun accountIsShownAndLeavesCleanly() {
        // No cookies behind it, so nothing is ever sent to Google as this made-up person.
        ui.runOnUiThread { app.session.begin(Account("Ada Example", "@ada")) }; tap("Settings"); until("account") { shown("Ada Example") }
        tap("Sign out"); assertTrue(shown("Sign out of Google?")); ui.onAllNodesWithText("Sign out").let { it[it.fetchSemanticsNodes().size - 1] }.performClick(); pass(600)
        assertNull(app.session.account.value); assertTrue(shown("Google account")); assertTrue(shown("Sign in")); shot("settings-account")
    }

    @Test @Config(qualifiers = "+night") fun darkHome() { if (live) { until("home") { shown("See all") }; repeat(20) { Thread.sleep(150); pass(100) }; shot("home-dark") } }

    @Test fun searchAlbumArtist() {
        if (!live) return
        until("home") { shown("See all") }; shot("home")
        tap("Search"); ui.onNode(hasSetTextAction()).performTextInput("spilly cave"); until("suggestions") { shown("Edit spilly", true) || ui.onAllNodesWithContentDescription("Edit", substring = true).fetchSemanticsNodes().isNotEmpty() }; shot("suggest")
        ui.onNode(hasSetTextAction()).performImeAction(); until("results") { shown("Artist •", true) }; shot("search")
        tap("Albums"); until("album") { shown("Sixty-Four") }; tap("Sixty-Four"); until("album page") { shown("Eschatology") || shown("Overture") }; shot("album")
        tap("Spilly Cave"); until("artist page") { shown("Follow") }; shot("artist")
    }
}
