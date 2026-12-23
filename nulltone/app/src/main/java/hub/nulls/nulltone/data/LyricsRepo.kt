package hub.nulls.nulltone.data

import hub.nulls.nulltone.lyrics.Line
import hub.nulls.nulltone.lyrics.Lyrics
import hub.nulls.nulltone.lyrics.LyricsClient
import hub.nulls.nulltone.lyrics.LyricsHit
import hub.nulls.nulltone.lyrics.LyricsParser
import hub.nulls.nulltone.lyrics.SourceKind
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.TimeUnit

/** Keeps lyrics on the device so they work offline and don't get requested twice. */
class LyricsRepo(private val dao: LibraryDao, val client: LyricsClient, private val settings: Settings, private val own: suspend (Track) -> LyricsHit? = { null }) {
    data class Loaded(val lyrics: Lyrics?, val offsetMs: Int, val pinned: Boolean)

    /** Emits a track id whenever its stored lyrics change. */
    val changes = MutableSharedFlow<String>(extraBufferCapacity = 8)

    suspend fun load(track: Track): Loaded {
        val row = dao.lyrics(track.id)
        if (row != null && (row.pinned || !stale(row))) return row.loaded()
        val hit = try { find(track) } catch (e: java.io.IOException) { if (row != null) return row.loaded() else throw e }
        // Finding nothing now is no reason to lose what was found before.
        if (hit == null && row != null && row.raw.isNotBlank()) { dao.putLyrics(row.copy(fetchedAt = System.currentTimeMillis())); return row.loaded() }
        // An empty result is remembered too, so a song without lyrics isn't looked up on every play.
        val fresh = LyricsRow(track.id, hit?.raw.orEmpty(), hit?.source.orEmpty(), System.currentTimeMillis(), offsetMs = row?.offsetMs ?: 0)
        dao.putLyrics(fresh)
        return fresh.loaded()
    }

    /** A song's own lyrics come first, unless they're plain and someone else has them synced. */
    private suspend fun find(track: Track): LyricsHit? {
        if (!track.isOwn) return client.find(track, settings.now.sources)
        val mine = try { own(track) } catch (_: java.io.IOException) { null }
        if (mine?.synced == true) return mine
        // Its id means nothing to YouTube, so that source is left out.
        val other = try { client.find(track, settings.now.sources.filter { it.kind != SourceKind.YouTube }) } catch (e: java.io.IOException) { mine ?: throw e }
        return other?.takeIf { it.synced || mine == null } ?: mine
    }

    private fun stale(r: LyricsRow): Boolean {
        val age = System.currentTimeMillis() - r.fetchedAt
        return when {
            r.raw.isBlank() -> age > TimeUnit.HOURS.toMillis(12)
            r.fetchedAt == 0L -> true // The sources have changed since.
            !LyricsParser.isSynced(r.raw) -> age > TimeUnit.DAYS.toMillis(3) // Someone may have synced it since.
            else -> false
        }
    }

    private fun LyricsRow.loaded(): Loaded = Loaded(LyricsParser.parse(raw, source), offsetMs, pinned)

    suspend fun choose(track: Track, hit: LyricsHit) = put(track, hit.raw, hit.source)
    suspend fun write(track: Track, lines: List<Line>) = put(track, LyricsParser.toLrc(lines), "Synced by you")
    private suspend fun put(track: Track, raw: String, source: String) {
        dao.putLyrics(LyricsRow(track.id, raw, source, System.currentTimeMillis(), pinned = true)); changes.emit(track.id)
    }

    suspend fun setOffset(track: Track, ms: Int) {
        val row = dao.lyrics(track.id) ?: return
        dao.putLyrics(row.copy(offsetMs = ms)); changes.emit(track.id)
    }

    /** Forget what is stored and look again. */
    suspend fun refetch(track: Track) { dao.dropLyrics(track.id); changes.emit(track.id) }
    suspend fun sourcesChanged() = dao.dropFetchedLyrics()
}
