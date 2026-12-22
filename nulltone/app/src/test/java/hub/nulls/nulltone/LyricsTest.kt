package hub.nulls.nulltone

import hub.nulls.nulltone.data.ArtistRef
import hub.nulls.nulltone.data.Track
import hub.nulls.nulltone.lyrics.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class LyricsTest {
    private val client = LyricsClient(OkHttpClient()) { null }
    private val song = Track("abc", "Song & Dance (Official Video)", listOf(ArtistRef("The A")), "Rec", durationSec = 180)

    @Test fun readsLrcWithGapsRepeatsAndOffset() {
        val l = LyricsParser.parse("[ar:x]\n[offset:+500]\n[00:10.50]One\r\n[00:12.5][01:00.123]Twice\n[00:20.00]\nstray", "t")!!
        assertTrue(l.synced)
        assertEquals(listOf(10_000L to "One", 12_000L to "Twice", 19_500L to "", 59_623L to "Twice"), l.lines.map { it.startMs to it.text })
        assertEquals(-1, l.indexAt(9_999)); assertEquals(0, l.indexAt(10_000)); assertEquals(2, l.indexAt(30_000)); assertEquals(3, l.indexAt(999_999))
    }

    @Test fun readsWordTimings() {
        val l = LyricsParser.parse("[00:01.00]<00:01.00>Hey <00:01.50>you<00:02.00>", "t")!!.lines.single()
        assertEquals("Hey you", l.text); assertEquals(listOf(1000L, 1500L), l.words.map { it.startMs })
    }

    @Test fun readsTtml() {
        val l = LyricsParser.parse("""<tt><body><p begin="0:01.500" end="3"><span begin="1.5s">It&apos;s</span> <span begin="2.0s">on</span></p></body></tt>""", "t")!!
        assertEquals("It's on", l.lines.single().text); assertEquals(1500, l.lines.single().startMs)
        assertEquals(2, l.lines.single().words.size)
    }

    @Test fun plainTextIsNotSynced() = assertFalse(LyricsParser.parse("a\nb", "t")!!.synced)

    @Test fun lrcRoundTrips() {
        val raw = "[00:01.82]A\n[01:05.92]B\n[02:07.50]"
        assertEquals(raw, LyricsParser.toLrc(LyricsParser.parse(raw, "t")!!.lines))
    }

    @Test fun digsLyricsOutOfAnyJsonShape() {
        assertEquals("[00:01.00]x", client.extract("""{"data":[{"title":"t","lrc":"[00:01.00]x"}]}"""))
        assertEquals("la la", client.extract("""{"ok":true,"lyrics":"la la"}"""))
        assertEquals("[00:01.00]x", client.extract("[00:01.00]x"))
        assertNull(client.extract("<!DOCTYPE html><html></html>")); assertNull(client.extract("""{"error":"nope"}"""))
    }

    @Test fun fillsTemplates() = assertEquals("https://x.io/a%26b/The%20A?d=180&v=abc",
        LyricsClient.fill("https://x.io/{title}/{artist}?d={duration}&v={videoId}", song.copy(title = "a&b")))

    @Test fun tidiesTitles() {
        assertEquals("Song & Dance", LyricsClient.tidy(song.title, "The A"))
        assertEquals("Hit", LyricsClient.tidy("The A - Hit (feat. B) [4K]", "The A"))
        assertEquals("Without You (Live)", LyricsClient.tidy("Without You (Live)", "Z"))
    }

    @Test fun rejectsSyncedLyricsForADifferentLengthRecording() {
        fun h(sec: Int, synced: Boolean) = LyricsHit("r$sec", synced, "", "", "", sec, "s")
        assertEquals("r181", LyricsClient.best(listOf(h(200, true), h(181, true), h(180, false)), song)!!.raw)
        assertEquals("r180", LyricsClient.best(listOf(h(200, true), h(180, false)), song)!!.raw)
    }

    @Test fun proofOfWorkMeetsTarget() = runBlocking {
        val target = "0000FF" + "0".repeat(58)
        val n = LyricsClient.solve("prefix", target)
        val hex = MessageDigest.getInstance("SHA-256").digest("prefix$n".toByteArray()).joinToString("") { "%02X".format(it) }
        assertTrue(hex <= target)
    }
}
