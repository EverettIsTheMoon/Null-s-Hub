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

/** [likes] and [replies] are as YouTube words them, such as "3.9K", and blank when there are none. */
data class Comment(
    val id: String, val author: String, val photo: String?, val text: String, val time: String, val likes: String = "",
    val replies: String = "", val repliesToken: String? = null, val byArtist: Boolean = false, val pinned: Boolean = false,
)

/** [count] is only known on the first page; [top] and [newest] start the list again in that order. */
data class CommentPage(val comments: List<Comment>, val next: String?, val count: String = "", val top: String? = null, val newest: String? = null)

/** Reads YouTube's comments. Always as a stranger: nothing here knows about the listener's account. [videoOf] finds a song's music video. */
class Comments(private val http: OkHttpClient, private val base: String = "https://www.youtube.com", private val videoOf: suspend (Track) -> String? = { null }) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * What to show for a song, and whether it's from the music video. Album recordings rarely have more
     * than a few comments, if any are allowed, so the video's come first. Null when neither can be commented on.
     */
    suspend fun about(t: Track): Pair<CommentPage, Boolean>? {
        val video = try { videoOf(t) } catch (_: IOException) { null }
        if (video != null && video != t.id) try { of(video)?.takeIf { it.comments.isNotEmpty() }?.let { return it to true } } catch (_: IOException) {}
        return of(t.id)?.let { it to false }
    }

    /** The first page for a video, or null when its comments are turned off. */
    suspend fun of(videoId: String): CommentPage? {
        val section = ask { put("videoId", videoId) }.findAll("itemSectionRenderer").firstOrNull { it["sectionIdentifier"].str == "comment-item-section" }
        return more(token(section) ?: return null)
    }

    /** Whatever [token] leads to: the next page, another order, or the replies to a comment. */
    suspend fun more(token: String): CommentPage = withContext(Dispatchers.Default) { page(ask { put("continuation", token) }) }

    private suspend fun ask(body: JsonObjectBuilder.() -> Unit): JsonElement = withContext(Dispatchers.IO) {
        val version = LocalDate.now(ZoneOffset.UTC).minusDays(3).format(DateTimeFormatter.BASIC_ISO_DATE)
        val payload = buildJsonObject {
            putJsonObject("context") { putJsonObject("client") { put("clientName", "WEB"); put("clientVersion", "2.$version.01.00"); put("hl", "en") } }
            body()
        }
        val request = Request.Builder().url("$base/youtubei/v1/next?prettyPrint=false").header("Origin", "https://www.youtube.com").header("User-Agent", WEB_AGENT)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("YouTube returned ${r.code}")
            json.parseToJsonElement(r.body.string())
        }
    }

    private fun page(root: JsonElement): CommentPage {
        // The words arrive separately from the list that says what order they go in.
        val words = root.findAll("commentEntityPayload").associateBy { it["key"].str }
        val items = root.findAll("continuationItems").flatMap { it.list }.toList()
        val header = root.find("commentsHeaderRenderer")
        val orders = header.find("subMenuItems").list.map(::token)
        return CommentPage(
            comments = items.mapNotNull { item ->
                val thread = item["commentThreadRenderer"]
                val view = (thread ?: item)["commentViewModel"].let { it["commentViewModel"] ?: it } ?: return@mapNotNull null
                comment(words[view["commentKey"].str], token(thread["replies"]), view["pinnedText"].str != null)
            }.distinctBy { it.id },
            next = items.lastOrNull { it["continuationItemRenderer"] != null }?.let(::token),
            count = header["countText"].runs.firstOrNull()?.text.orEmpty(), top = orders.getOrNull(0), newest = orders.getOrNull(1),
        )
    }

    private fun comment(e: JsonElement?, replies: String?, pinned: Boolean): Comment? {
        val said = e["properties"]; val who = e["author"]; val bar = e["toolbar"]
        return Comment(
            id = said["commentId"].str ?: return null, author = who["displayName"].str.orEmpty(), photo = who["avatarThumbnailUrl"].str,
            text = said.at("content", "content").str?.trim()?.ifEmpty { null } ?: return null, time = said["publishedTime"].str.orEmpty(),
            likes = bar["likeCountNotliked"].str.orEmpty().trim().takeIf { it != "0" }.orEmpty(), replies = bar["replyCount"].str.orEmpty().trim().takeIf { it != "0" }.orEmpty(),
            repliesToken = replies, byArtist = who["isCreator"].str == "true" || who["isArtist"].str == "true", pinned = pinned,
        )
    }

    private fun token(e: JsonElement?): String? = e.findAll("continuationCommand").firstNotNullOfOrNull { it["token"].str }
}
