package hub.nulls.nulltone.lyrics

import hub.nulls.nulltone.BuildConfig
import hub.nulls.nulltone.data.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Lrclib: any server that answers the LRCLIB API.
 * Template: any URL containing placeholders such as `{title}`; may return LRC, TTML, plain text or JSON.
 * YouTube: the unsynced lyrics YouTube Music itself shows.
 */
@Serializable
enum class SourceKind { Lrclib, Template, YouTube }

@Serializable
data class LyricsSource(val name: String, val url: String, val kind: SourceKind, val enabled: Boolean = true) {
    val id: String get() = "$kind:$url"
}

val DEFAULT_SOURCES = listOf(
    LyricsSource("LRCLIB", "https://lrclib.net", SourceKind.Lrclib),
    LyricsSource("YouTube Music", "", SourceKind.YouTube),
)

/** One candidate from a manual search. */
data class LyricsHit(
    val raw: String, val synced: Boolean, val title: String, val artist: String, val album: String,
    val durationSec: Int, val source: String, val instrumental: Boolean = false,
)

class LyricsClient(client: OkHttpClient, private val youtube: suspend (String) -> String?) {
    private val http = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val agent = "Nulltone/${BuildConfig.VERSION_NAME} (Android music player)"

    /** Tries [sources] in order. Synced lyrics from any source beat plain lyrics from an earlier one. */
    suspend fun find(track: Track, sources: List<LyricsSource>): LyricsHit? {
        var plain: LyricsHit? = null
        var failure: IOException? = null
        for (s in sources.filter { it.enabled }) {
            val hit = try { from(s, track) } catch (e: IOException) { failure = e; null }
            currentCoroutineContext().ensureActive()
            if (hit == null) continue
            if (hit.synced || hit.instrumental) return hit
            if (plain == null) plain = hit
        }
        return plain ?: failure?.let { throw it }
    }

    private suspend fun from(s: LyricsSource, t: Track): LyricsHit? = when (s.kind) {
        SourceKind.Lrclib -> lrclib(s, t)
        SourceKind.Template -> template(s, t)
        SourceKind.YouTube -> youtube(t.id)?.let { LyricsHit(it, false, t.title, t.artistLine, t.album.orEmpty(), t.durationSec, s.name) }
    }

    private suspend fun lrclib(s: LyricsSource, t: Track): LyricsHit? {
        val artist = t.artists.firstOrNull()?.name.orEmpty()
        val exact = getJson(url(s, "api/get", "track_name" to t.title, "artist_name" to t.artistLine,
            "album_name" to t.album, "duration" to t.durationSec.takeIf { it > 0 }?.toString()))?.let { hit(it, s) }
        if (exact != null && (exact.synced || exact.instrumental)) return exact
        // Titles on YouTube often carry extras such as "(Official Video)", so search with a tidied one.
        val found = searchLrclib(s, tidy(t.title, artist), artist)
        return best(found, t) ?: exact
    }

    private suspend fun searchLrclib(s: LyricsSource, title: String, artist: String): List<LyricsHit> =
        (getJson(url(s, "api/search", "track_name" to title, "artist_name" to artist)) as? JsonArray)
            ?.mapNotNull { hit(it, s) }.orEmpty()

    /** Manual search across every enabled LRCLIB-style source. */
    suspend fun search(title: String, artist: String, sources: List<LyricsSource>): List<LyricsHit> = coroutineScope {
        sources.filter { it.enabled && it.kind == SourceKind.Lrclib }
            .map { s -> async { runCatching { searchLrclib(s, title, artist) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList()) } }
            .flatMap { it.await() }.filter { !it.instrumental }.distinctBy { it.raw }.sortedByDescending { it.synced }
    }

    private suspend fun template(s: LyricsSource, t: Track): LyricsHit? {
        val body = get(fill(s.url, t)) ?: return null
        val raw = extract(body) ?: return null
        return LyricsHit(raw, LyricsParser.isSynced(raw), t.title, t.artistLine, t.album.orEmpty(), t.durationSec, s.name)
    }

    /** Digs lyrics out of whatever a custom server sends back. */
    internal fun extract(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("[") && LyricsParser.isSynced(trimmed.take(400))) return trimmed
        val root = if (trimmed[0] == '{' || trimmed[0] == '[') runCatching { json.parseToJsonElement(trimmed) }.getOrNull() else null
        if (root == null) return trimmed.takeUnless { it.contains("<html", true) || it.startsWith("<!doctype", true) }
        val strings = mutableListOf<Pair<String, String>>()
        fun walk(e: JsonElement, key: String) {
            when (e) {
                is JsonObject -> e.forEach { (k, v) -> walk(v, k) }
                is JsonArray -> e.forEach { walk(it, key) }
                is JsonPrimitive -> if (e.isString) strings += key.lowercase() to e.content
            }
        }
        walk(root, "")
        return strings.firstOrNull { LyricsParser.isSynced(it.second) }?.second
            ?: strings.firstOrNull { (k, v) -> ("lyric" in k || k == "lrc" || k == "plain" || k == "text") && v.isNotBlank() && !v.startsWith("http") }?.second
    }

    /** Works out what the user pasted: a bare domain, a base URL, or a template. Throws with a readable reason. */
    suspend fun detect(input: String): LyricsSource {
        val text = input.trim().trimEnd('/')
        val address = if ("://" in text) text else "https://$text"
        val host = address.replace(Regex("\\{\\w+\\}"), "x").toHttpUrlOrNull()?.host ?: throw IOException("That doesn't look like a web address")
        if ('{' in address) {
            if (PLACEHOLDERS.none { it in address }) throw IOException("Use at least one of: ${PLACEHOLDERS.joinToString(" ")}")
            return LyricsSource(host, address, SourceKind.Template)
        }
        val base = address.replace(Regex("/api(/(get|search).*)?$"), "")
        val probe = LyricsSource(host, base, SourceKind.Lrclib)
        if (getJson(url(probe, "api/search", "q" to "hello")) !is JsonArray)
            throw IOException("$host didn't answer like an LRCLIB server. If it works differently, add a full address with {title} and {artist} in it.")
        return probe
    }

    // --- Publishing ------------------------------------------------------------------------

    /** Publishes to an LRCLIB-style server. The server asks for a proof of work first, which takes a few seconds to minutes. */
    suspend fun publish(s: LyricsSource, title: String, artist: String, album: String, durationSec: Int, lines: List<Line>, onStage: (String) -> Unit) {
        onStage("Asking ${s.name} for permission to publish")
        val challenge = json.parseToJsonElement(post("${s.url}/api/request-challenge", "", null)) as JsonObject
        val prefix = (challenge["prefix"] as JsonPrimitive).content
        val target = (challenge["target"] as JsonPrimitive).content
        onStage("Solving the proof of work")
        val nonce = solve(prefix, target)
        onStage("Publishing")
        val body = buildJsonObject {
            put("trackName", title); put("artistName", artist); put("albumName", album); put("duration", durationSec)
            put("plainLyrics", lines.joinToString("\n") { it.text }.replace(Regex("\n{3,}"), "\n\n").trim())
            put("syncedLyrics", LyricsParser.toLrc(lines))
        }
        post("${s.url}/api/publish", body.toString(), "$prefix:$nonce")
    }

    private suspend fun post(url: String, body: String, token: String?): String = withContext(Dispatchers.IO) {
        val r = Request.Builder().url(url).header("User-Agent", agent).post(body.toRequestBody("application/json".toMediaType()))
        token?.let { r.header("X-Publish-Token", it) }
        http.newCall(r.build()).execute().use {
            val text = it.body.string()
            if (!it.isSuccessful) throw IOException(message(text) ?: "The server returned ${it.code}")
            text
        }
    }

    private fun message(body: String) = runCatching {
        ((json.parseToJsonElement(body) as JsonObject)["message"] as JsonPrimitive).content
    }.getOrNull()

    // --- HTTP ------------------------------------------------------------------------------

    private fun url(s: LyricsSource, path: String, vararg q: Pair<String, String?>): String {
        val b = "${s.url}/$path".toHttpUrlOrNull()?.newBuilder() ?: throw IOException("${s.name} has an invalid address")
        q.forEach { (k, v) -> if (!v.isNullOrBlank()) b.addQueryParameter(k, v) }
        return b.build().toString()
    }

    private suspend fun getJson(url: String): JsonElement? = get(url)?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }

    /** Null when the server simply has nothing; throws when it can't be reached or is struggling. */
    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        val host = url.toHttpUrlOrNull()?.host ?: throw IOException("Invalid address")
        val wait = (pausedUntil[host] ?: 0) - System.currentTimeMillis()
        if (wait > 0) throw IOException("$host asked us to slow down. Try again in ${wait / 1000 + 1} seconds.")
        http.newCall(Request.Builder().url(url).header("User-Agent", agent).build()).execute().use {
            if (it.code == 429) {
                pausedUntil[host] = System.currentTimeMillis() + (it.header("Retry-After")?.toLongOrNull() ?: 30) * 1300
                throw IOException("$host is receiving too many requests")
            }
            if (it.code >= 500) throw IOException("$host is having trouble (${it.code})")
            if (it.isSuccessful) it.body.string() else null
        }
    }
    private val pausedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun hit(e: JsonElement, s: LyricsSource): LyricsHit? {
        val o = e as? JsonObject ?: return null
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifBlank { null }
        val synced = str("syncedLyrics"); val plain = str("plainLyrics")
        val instrumental = (o["instrumental"] as? JsonPrimitive)?.content == "true"
        val raw = synced ?: plain ?: if (instrumental) "" else return null
        return LyricsHit(raw, synced != null, str("trackName") ?: str("name").orEmpty(), str("artistName").orEmpty(), str("albumName").orEmpty(),
            (o["duration"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0, s.name, instrumental)
    }

    companion object {
        val PLACEHOLDERS = listOf("{title}", "{artist}", "{album}", "{duration}", "{videoId}")

        fun fill(template: String, t: Track): String {
            fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
            return template.replace("{title}", enc(t.title)).replace("{artist}", enc(t.artistLine))
                .replace("{album}", enc(t.album.orEmpty())).replace("{duration}", t.durationSec.toString()).replace("{videoId}", t.id)
        }

        private val EXTRAS = Regex("""\s*[(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|remaster(ed)?|hd|4k|mv|feat\.?|ft\.?|with)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

        fun tidy(title: String, artist: String): String =
            title.replace(EXTRAS, "").removePrefix("$artist - ").replace(Regex("""\s+(feat|ft)\.? .*$""", RegexOption.IGNORE_CASE), "").trim().ifEmpty { title }

        /** Synced lyrics must belong to the same recording, so the length has to agree closely. */
        fun best(hits: List<LyricsHit>, t: Track): LyricsHit? {
            fun gap(h: LyricsHit) = if (t.durationSec == 0 || h.durationSec == 0) 2 else abs(h.durationSec - t.durationSec)
            return hits.filter { it.synced && gap(it) <= 3 }.minByOrNull(::gap)
                ?: hits.filter { !it.synced && !it.instrumental && gap(it) <= 15 }.minByOrNull(::gap)
        }

        /** Finds a nonce whose SHA-256 with [prefix] is at or below [target], using every core. */
        suspend fun solve(prefix: String, target: String): Long = coroutineScope {
            val goal = ByteArray(32) { target.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
            val racers = (0 until cores).map { n ->
                async(Dispatchers.Default) {
                    val sha = MessageDigest.getInstance("SHA-256"); val head = prefix.toByteArray()
                    var i = n.toLong()
                    while (true) {
                        sha.update(head)
                        if (atMost(sha.digest(i.toString().toByteArray()), goal)) return@async i
                        i += cores
                        if (i and 0xFFFF < cores) ensureActive()
                    }
                    @Suppress("UNREACHABLE_CODE") 0L
                }
            }
            select { racers.forEach { r -> r.onAwait { it } } }.also { racers.forEach { r -> r.cancel() } }
        }

        internal fun atMost(hash: ByteArray, goal: ByteArray): Boolean {
            for (i in hash.indices) {
                val a = hash[i].toInt() and 255; val b = goal[i].toInt() and 255
                if (a != b) return a < b
            }
            return true
        }
    }
}
