package hub.nulls.nulltone.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ApicFrame
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.Id3Decoder
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import hub.nulls.nulltone.App
import hub.nulls.nulltone.lyrics.LyricsHit
import hub.nulls.nulltone.lyrics.LyricsParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

private const val OWN = "own."
private const val PHONE = "phone"
fun isOwn(id: String) = id.startsWith(OWN)
val Track.isOwn: Boolean get() = isOwn(id)

/** [audio] is a file name in the app's own folder, or a web address. [lyrics] is the words themselves, or a web address. */
@Serializable
data class OwnSong(val track: Track, val audio: String, val lyrics: String? = null) { val onPhone get() = "://" !in audio }

/** Somewhere music comes from besides YouTube Music. [url] is null for files kept on this phone. */
@Serializable
data class MusicProvider(val id: String, val name: String, val url: String? = null, val songs: List<OwnSong> = emptyList()) { val pageId get() = "${OWN}provider.$id" }

/**
 * Music the listener added: files from the phone, and song lists on the web.
 * Everything here has an id starting with "own.", which is never sent to YouTube.
 */
class Own(private val app: App) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val store = AtomicFile(File(app.filesDir, "providers.json"))
    val folder: File get() = File(app.filesDir, "own").apply { mkdirs() }
    private val busy = Mutex()

    private val state = MutableStateFlow(load())
    val providers = state.asStateFlow()
    @Volatile private var index = indexOf(state.value)

    private fun load(): List<MusicProvider> = runCatching { json.decodeFromString<List<MusicProvider>>(store.readFully().decodeToString()) }.getOrDefault(emptyList())
        // Files aren't part of a cloud backup, so after a restore they may be gone.
        .map { p -> p.copy(songs = p.songs.filter { !it.onPhone || File(folder, it.audio).exists() }) }.filter { it.url != null || it.songs.isNotEmpty() }
    private fun indexOf(l: List<MusicProvider>) = l.flatMap { it.songs }.associateBy { it.track.id }

    private fun set(l: List<MusicProvider>) {
        index = indexOf(l); state.value = l
        val out = store.startWrite()
        try { out.write(json.encodeToString(l).toByteArray()); store.finishWrite(out) } catch (e: IOException) { store.failWrite(out); throw e }
    }

    fun song(id: String): OwnSong? = index[id]
    fun onPhone(id: String) = index[id]?.onPhone == true
    fun file(s: OwnSong) = File(folder, s.audio)
    /** What to play or download. Throws when the song has been taken out since. */
    fun source(id: String): OwnSong = index[id] ?: throw IOException("This song was removed from its provider")
    fun providerOf(id: String) = state.value.firstOrNull { p -> p.songs.any { it.track.id == id } }

    // --- Browsing --------------------------------------------------------------------------

    fun search(query: String, filter: SearchFilter): List<Entry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }; if (words.isEmpty()) return emptyList()
        fun hit(vararg s: String?) = s.joinToString(" ") { it.orEmpty() }.lowercase().let { all -> words.all { it in all } }
        val songs = if (filter == SearchFilter.All || filter == SearchFilter.Songs) index.values.map { it.track }.filter { hit(it.title, it.artistLine, it.album) }.map(::SongEntry) else emptyList()
        val albums = if (filter == SearchFilter.All || filter == SearchFilter.Albums) state.value.flatMap(::albums).filter { hit(it.title, it.subtitle) } else emptyList()
        return (songs + albums).take(30)
    }

    fun albums(p: MusicProvider): List<AlbumEntry> = p.songs.map { it.track }.filter { it.albumId != null }.groupBy { it.albumId!! }
        .map { (id, l) -> AlbumEntry(id, l[0].album!!, lead(l), l.firstNotNullOfOrNull { it.art }) }

    private fun lead(l: List<Track>) = l.map { it.artistLine }.distinct().singleOrNull() ?: "Various artists"

    /** An album or a whole provider, in the same shape as anything from YouTube Music. */
    fun collection(id: String): CollectionPage {
        val p = state.value.firstOrNull { it.pageId == id }
        val tracks = (p?.songs ?: index.values.filter { it.track.albumId == id }).map { it.track }
        if (tracks.isEmpty()) throw IOException("This music isn't here anymore")
        val sec = tracks.sumOf { it.durationSec }
        return CollectionPage(id, p == null, p?.name ?: tracks[0].album!!, if (p == null) lead(tracks) else "", null,
            (if (tracks.size == 1) "1 song" else "${tracks.size} songs") + if (sec >= 60) " • ${sec / 60} min" else "", tracks.firstNotNullOfOrNull { it.art }, tracks)
    }

    suspend fun lyrics(t: Track): LyricsHit? {
        val s = song(t.id) ?: return null
        val raw = s.lyrics?.let { if (it.isAddress()) get(it) else it }?.takeIf { it.isNotBlank() } ?: return null
        return LyricsHit(raw, LyricsParser.isSynced(raw), t.title, t.artistLine, t.album.orEmpty(), t.durationSec, providerOf(t.id)?.name ?: "Your music")
    }

    // --- Files on the phone ----------------------------------------------------------------

    /** Copies songs in, so they keep working if the original is moved. A .lrc file with the same name as a song becomes its lyrics. */
    suspend fun import(uris: List<Uri>): List<Track> = withContext(Dispatchers.IO) {
        val named = uris.map { it to nameOf(it) }
        val (words, audio) = named.partition { it.second.substringAfterLast('.').lowercase() in setOf("lrc", "txt") }
        val lyrics = words.associate { (u, n) -> n.substringBeforeLast('.') to runCatching { open(u).use { it.readNBytesCompat(1 shl 20).decodeToString().removePrefix("\uFEFF") } }.getOrNull() }
        // Each new song goes to the top of the list, so go backwards to leave an album in order.
        audio.sortedByDescending { it.second.lowercase() }.mapNotNull { (u, n) -> try { add(open(u), n, lyrics[n.substringBeforeLast('.')]) } catch (e: IOException) { null } catch (e: SecurityException) { null } }
    }

    private fun open(u: Uri): InputStream = app.contentResolver.openInputStream(u) ?: throw IOException("Couldn't open the file")
    private fun nameOf(u: Uri): String = runCatching { app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "Song"

    /** Adds one song, reading its details from inside the file. The same file added twice stays one song. */
    internal suspend fun add(from: InputStream, name: String, words: String? = null): Track? {
        val temp = File.createTempFile("import", null, app.cacheDir)
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            from.use { i -> temp.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); sha.update(b, 0, n) } } }
            val key = sha.digest().hex(); val id = "$OWN$PHONE.$key"; val file = "$key.audio"
            val about = describe(temp) ?: return null
            val art = about.art?.let { pic -> File(folder, "$key.art").apply { writeBytes(pic) }.let { Uri.fromFile(it).toString() } }
            val artist = about.artist ?: "Unknown artist"
            val track = Track(id, about.title ?: name.substringBeforeLast('.'), listOf(ArtistRef(artist)), about.album, about.album?.let { albumId(PHONE, it, about.albumArtist ?: artist) }, about.seconds, art)
            temp.copyTo(File(folder, file), overwrite = true)
            busy.withLock {
                val phone = state.value.firstOrNull { it.id == PHONE } ?: MusicProvider(PHONE, "On this phone")
                val next = phone.copy(songs = listOf(OwnSong(track, file, words ?: about.lyrics)) + phone.songs.filter { it.track.id != id })
                set(listOf(next) + state.value.filter { it.id != PHONE })
            }
            app.db.remember(track)
            return track
        } finally { temp.delete() }
    }

    internal class About(val title: String?, val artist: String?, val albumArtist: String?, val album: String?, val seconds: Int, val art: ByteArray?, val lyrics: String?)

    /** Null when the file isn't audio. */
    private fun describe(f: File): About? {
        val tag = runCatching { id3(f) }.getOrNull()
        val r = MediaMetadataRetriever()
        try {
            val opened = runCatching { r.setDataSource(f.path) }.isSuccess
            fun get(k: Int) = if (opened) runCatching { r.extractMetadata(k) }.getOrNull()?.trim()?.ifEmpty { null } else null
            if (tag == null && get(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") return null
            return About(tag?.title ?: get(MediaMetadataRetriever.METADATA_KEY_TITLE), tag?.artist ?: get(MediaMetadataRetriever.METADATA_KEY_ARTIST), tag?.albumArtist ?: get(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                tag?.album ?: get(MediaMetadataRetriever.METADATA_KEY_ALBUM), ((get(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000).toInt(),
                tag?.art ?: if (opened) runCatching { r.embeddedPicture }.getOrNull() else null, tag?.lyrics)
        } finally { runCatching { r.release() } }
    }

    /** Reads an MP3's tag directly, since Android's own reader leaves out lyrics. */
    @OptIn(UnstableApi::class)
    internal fun id3(f: File): About? = f.inputStream().use { i ->
        val head = i.readNBytesCompat(10)
        if (head.size < 10 || head.copyOf(3).decodeToString() != "ID3") return null
        val size = (0..3).fold(0) { n, k -> (n shl 7) or (head[6 + k].toInt() and 127) }
        if (size > 24 shl 20) return null
        val all = head + i.readNBytesCompat(size); val tag = Id3Decoder().decode(all, all.size) ?: return null
        val frames = (0 until tag.length()).map { tag[it] }
        fun text(id: String) = frames.filterIsInstance<TextInformationFrame>().firstOrNull { it.id == id }?.values?.firstOrNull()?.trim()?.ifEmpty { null }
        val pics = frames.filterIsInstance<ApicFrame>()
        About(text("TIT2"), text("TPE1"), text("TPE2"), text("TALB"), 0, (pics.firstOrNull { it.pictureType == 3 } ?: pics.firstOrNull())?.pictureData,
            frames.filterIsInstance<BinaryFrame>().firstOrNull { it.id == "USLT" }?.let { unpackLyrics(it.data) })
    }

    // --- Song lists on the web -------------------------------------------------------------

    /** Adds the list at an address, or on a domain as /nulltone.json. Throws with a readable reason. */
    suspend fun connect(input: String): MusicProvider {
        val text = input.trim(); val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: throw IOException("That doesn't look like a web address")
        val address = if (url.encodedPath == "/" && url.query == null) url.newBuilder().addPathSegment("nulltone.json").build() else url
        if (state.value.any { it.url == address.toString() }) throw IOException("That one is already in the list")
        val p = fetch(address, null)
        busy.withLock { set(state.value.filter { it.id != p.id } + p) }
        return p
    }

    /** Reads every web list again. One that can't be reached keeps the songs it had. Returns the names of those. */
    suspend fun refresh(): List<String> {
        val failed = mutableListOf<String>()
        for (old in state.value.filter { it.url != null }) {
            val new = try { fetch(old.url!!.toHttpUrlOrNull() ?: continue, old.name) } catch (e: IOException) { failed += old.name; continue }
            if (new != old) busy.withLock { set(state.value.map { if (it.id == old.id) new else it }) }
        }
        return failed
    }

    private suspend fun fetch(url: HttpUrl, known: String?): MusicProvider {
        val body = get(url.toString()) ?: throw IOException("There's no song list at $url")
        return withContext(Dispatchers.Default) { parse(url, body, known) }
    }

    internal fun parse(url: HttpUrl, body: String, known: String? = null): MusicProvider {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
        val list = (root as? JsonArray) ?: (root as? JsonObject)?.let { it["songs"] ?: it["tracks"] } as? JsonArray ?: throw IOException("${url.host} didn't answer with a song list")
        val key = url.toString().hash()
        // Only web addresses: a list must never be able to point at files on the phone.
        fun link(s: String?) = s?.let { url.resolve(it)?.toString() }
        val songs = list.take(5000).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun str(vararg k: String) = k.firstNotNullOfOrNull { (o[it] as? JsonPrimitive)?.takeIf { v -> v !is kotlinx.serialization.json.JsonNull }?.content?.trim()?.ifEmpty { null } }
            val audio = link(str("audio", "url", "src")) ?: return@mapNotNull null
            val artists = ((o["artists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: listOfNotNull(str("artist"))).ifEmpty { listOf("Unknown artist") }
            val album = str("album")
            val lyrics = str("lyrics", "lrc")?.let { l -> if ('\n' in l || l.startsWith("[")) l else link(l) }
            OwnSong(Track("$OWN$key.${(str("id") ?: audio).hash()}", str("title", "name") ?: audio.substringAfterLast('/').substringBeforeLast('.'), artists.map { ArtistRef(it) }, album,
                album?.let { albumId(key, it, str("albumArtist") ?: artists[0]) }, str("duration")?.toDoubleOrNull()?.toInt() ?: 0, link(str("artwork", "art", "cover", "image")), str("explicit") == "true"), audio, lyrics)
        }.distinctBy { it.track.id }
        if (songs.isEmpty()) throw IOException("The list at ${url.host} has no songs in it")
        return MusicProvider(key, ((root as? JsonObject)?.get("name") as? JsonPrimitive)?.content?.ifBlank { null } ?: known ?: url.host, url.toString(), songs)
    }

    /** Null when the address has nothing. */
    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        try {
            app.http.newCall(Request.Builder().url(url).header("User-Agent", "Nulltone (Android music player)").build()).execute().use { r ->
                if (r.code == 404 || r.code == 410) return@withContext null
                if (!r.isSuccessful) throw IOException("${r.request.url.host} answered with an error (${r.code})")
                if (r.body.contentLength() > MAX) throw IOException("The list is too big")
                r.body.byteStream().readNBytesCompat(MAX).decodeToString().removePrefix("\uFEFF")
            }
        } catch (e: java.net.UnknownHostException) { throw IOException(if (app.online()) "Couldn't find that server" else "You're offline", e) }
    }

    // --- Taking things out -----------------------------------------------------------------

    suspend fun remove(p: MusicProvider) { busy.withLock { set(state.value.filter { it.id != p.id }) }; forget(p.songs) }
    suspend fun remove(id: String) {
        val s = song(id) ?: return
        busy.withLock { set(state.value.map { p -> p.copy(songs = p.songs.filter { it.track.id != id }) }.filter { it.url != null || it.songs.isNotEmpty() }) }
        forget(listOf(s))
    }
    private suspend fun forget(songs: List<OwnSong>) {
        for (s in songs) {
            app.downloads.remove(s.track.id); app.db.forget(s.track.id)
            if (s.onPhone) withContext(Dispatchers.IO) { file(s).delete(); File(folder, s.audio.replace(".audio", ".art")).delete() }
        }
    }

    // --- Starting up -----------------------------------------------------------------------

    /** Brings in any songs this copy of the app was built with. Each only once, so removing one lasts. */
    suspend fun start() {
        val seen = app.getSharedPreferences("starter", Context.MODE_PRIVATE)
        withContext(Dispatchers.IO) {
            for (n in app.assets.list("starter").orEmpty()) if (!seen.getBoolean(n, false)) try {
                if (add(app.assets.open("starter/$n"), n) != null) seen.edit().putBoolean(n, true).apply()
            } catch (e: CancellationException) { throw e } catch (e: IOException) { android.util.Log.w("Nulltone", "Couldn't add $n", e) }
        }
        if (app.online()) refresh()
    }

    private fun albumId(provider: String, album: String, artist: String) = "${OWN}album.${"$provider|$album|$artist".hash()}"

    companion object {
        private const val MAX = 8 shl 20
        private fun String.isAddress() = '\n' !in this && (startsWith("https://") || startsWith("http://"))
        private fun ByteArray.hex() = take(10).joinToString("") { "%02x".format(it) }
        private fun String.hash() = MessageDigest.getInstance("SHA-256").digest(toByteArray()).hex()
        /** readNBytes only exists from Android 13. Reads up to [n] bytes. */
        private fun InputStream.readNBytesCompat(n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(minOf(n, 1 shl 16)); val b = ByteArray(1 shl 14); var left = n
            while (left > 0) { val k = read(b, 0, minOf(b.size, left)); if (k < 0) break; out.write(b, 0, k); left -= k }
            return out.toByteArray()
        }

        /** The body of an ID3 lyrics frame: encoding, language, a description, then the words. */
        internal fun unpackLyrics(d: ByteArray): String? {
            if (d.size < 5) return null
            val wide = d[0].toInt() == 1 || d[0].toInt() == 2
            val charset = when (d[0].toInt()) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
            var i = 4
            if (wide) { while (i + 1 < d.size && (d[i].toInt() != 0 || d[i + 1].toInt() != 0)) i += 2; i += 2 } else { while (i < d.size && d[i].toInt() != 0) i++; i++ }
            if (i >= d.size) return null
            return String(d, i, d.size - i, charset).trim('\u0000', '\uFEFF', ' ', '\n', '\r').replace("\r\n", "\n").replace('\r', '\n').ifEmpty { null }
        }
    }
}
