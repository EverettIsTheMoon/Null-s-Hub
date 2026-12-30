package hub.nulls.nulltone

import hub.nulls.nulltone.data.Comments
import hub.nulls.nulltone.data.Track
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class CommentsTest {
    private val seen = mutableListOf<RecordedRequest>()
    private fun serve(vararg answers: String, test: suspend (Comments) -> Unit) = MockWebServer().use { s ->
        answers.forEach { s.enqueue(MockResponse.Builder().body(it).build()) }; s.start()
        runBlocking { test(Comments(OkHttpClient(), "http://127.0.0.1:${s.port}")) }; repeat(s.requestCount) { seen += s.takeRequest() }
    }
    private fun go(token: String) = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"$token"}}}}"""
    private fun view(n: Int) = """"commentViewModel":{"commentKey":"k$n","commentId":"c$n"}"""
    private fun words(n: Int, likes: String = "0", replies: String = "", artist: Boolean = false, text: String = "Text $n") = """{"payload":{"commentEntityPayload":{"key":"k$n",
        "properties":{"commentId":"c$n","content":{"content":"$text"},"publishedTime":"2 years ago"},"author":{"displayName":"@p$n","avatarThumbnailUrl":"https://h/$n","isCreator":$artist},"toolbar":{"likeCountNotliked":"$likes","replyCount":"$replies"}}}}"""
    private val section = """{"contents":[{"itemSectionRenderer":{"sectionIdentifier":"related","contents":[${go("WRONG")}]}},{"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","contents":[${go("FIRST")}]}}]}"""

    @Test fun readsThemInOrder() = serve(section, """{"onResponseReceivedEndpoints":[
        {"reloadContinuationItemsCommand":{"continuationItems":[{"commentsHeaderRenderer":{"countText":{"runs":[{"text":"56,819"},{"text":" Comments"}]},"sortMenu":{"sortFilterSubMenuRenderer":{"subMenuItems":[
            {"title":"Top","serviceEndpoint":{"continuationCommand":{"token":"TOP"}}},{"title":"Newest","serviceEndpoint":{"continuationCommand":{"token":"NEW"}}}]}}}}]}},
        {"reloadContinuationItemsCommand":{"continuationItems":[
            {"commentThreadRenderer":{"commentViewModel":{${view(2)}},"replies":{"commentRepliesRenderer":{"contents":[${go("REPLIES")}]}}}},
            {"commentThreadRenderer":{"commentViewModel":{${view(1)}}}},{"commentThreadRenderer":{"commentViewModel":{${view(9)}}}},${go("NEXT")}]}}],
        "frameworkUpdates":{"entityBatchUpdate":{"mutations":[${words(1)},${words(2, "3.9K", "8", artist = true)}]}}}""") { c ->
        val p = c.of("vid")!!; assertEquals(listOf("c2", "c1"), p.comments.map { it.id }); assertEquals("56,819", p.count); assertEquals("TOP", p.top); assertEquals("NEW", p.newest); assertEquals("NEXT", p.next)
        p.comments[0].run { assertEquals("REPLIES", repliesToken); assertEquals("3.9K", likes); assertEquals("8", replies); assertTrue(byArtist); assertEquals("https://h/2", photo) }
        p.comments[1].run { assertNull(repliesToken); assertEquals("", likes); assertFalse(byArtist); assertEquals("Text 1", text) }
    }.also {
        assertTrue(seen[0].body!!.utf8().contains("\"videoId\":\"vid\"")); assertTrue(seen[1].body!!.utf8().contains("\"continuation\":\"FIRST\""))
        seen.forEach { assertNull("never signed in", it.headers["Cookie"]); assertNull(it.headers["Authorization"]) }
    }

    @Test fun repliesComeWithoutThreads() = serve("""{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[{${view(3)}},{${view(4)}}]}}],"mutations":[${words(3)},${words(4, text = "  ")}]}""") { c ->
        val p = c.more("REPLIES"); assertEquals(listOf("c3"), p.comments.map { it.id }); assertNull(p.next); assertNull(p.top)
    }

    @Test fun prefersTheMusicVideos() {
        val song = Track("song", "Song"); val some = """{"continuationItems":[{"commentThreadRenderer":{"commentViewModel":{${view(1)}}}}],"m":[${words(1)}]}"""
        fun ask(video: suspend (Track) -> String?, answer: (String) -> String) = MockWebServer().use { s ->
            s.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(request.body!!.utf8()).let { if (it.isEmpty()) MockResponse(500) else MockResponse.Builder().body(it).build() } }
            s.start(); runBlocking { Comments(OkHttpClient(), "http://127.0.0.1:${s.port}", video).about(song) }?.second
        }
        val open = { b: String -> if ("videoId" in b) section else some }; val closed = """{"contents":[]}"""
        assertEquals(true, ask({ "clip" }, open)); assertEquals("no video", false, ask({ null }, open)); assertEquals("it is the video", false, ask({ "song" }, open)); assertEquals("couldn't look", false, ask({ throw java.io.IOException() }, open))
        assertEquals("off on the video", false, ask({ "clip" }) { if ("clip" in it) closed else open(it) }); assertEquals("trouble with the video", false, ask({ "clip" }) { if ("clip" in it) "" else open(it) }); assertNull("off everywhere", ask({ "clip" }) { closed })
    }

    @Test fun turnedOff() = serve("""{"contents":[{"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","contents":[{"messageRenderer":{"text":{"runs":[{"text":"Comments are turned off."}]}}}]}}]}""", """{"contents":[]}""") { c -> assertNull(c.of("vid")); assertNull(c.of("gone")) }
}
