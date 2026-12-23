package hub.nulls.nulltone.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

enum class DownloadState { None, Queued, Done, Failed }

@Entity(tableName = "tracks")
data class TrackRow(
    @PrimaryKey val id: String,
    val title: String,
    /** JSON list of [ArtistRef]. */
    val artists: String,
    val album: String?,
    val albumId: String?,
    val durationSec: Int,
    val art: String?,
    val explicit: Boolean,
    val likedAt: Long? = null,
    val playedAt: Long? = null,
    val plays: Int = 0,
    val download: DownloadState = DownloadState.None,
    val queuedAt: Long? = null,
    val file: String? = null,
    val fileSize: Long = 0,
) {
    fun toTrack() = Track(id, title, runCatching { Json.decodeFromString<List<ArtistRef>>(artists) }.getOrDefault(emptyList()), album, albumId, durationSec, art, explicit)
}

fun Track.toRow() = TrackRow(id, title, Json.encodeToString(artists), album, albumId, durationSec, art, explicit)

@Entity(tableName = "playlists")
data class PlaylistRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long)

@Entity(tableName = "playlist_tracks", indices = [Index("playlistId"), Index("trackId")])
data class PlaylistTrackRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val playlistId: Long, val trackId: String, val position: Int)

data class PlaylistSummary(val id: Long, val name: String, val count: Int, val art: String?)

/** An album, playlist or artist bookmarked from the catalogue. */
@Entity(tableName = "saved")
data class SavedRow(@PrimaryKey val id: String, val kind: String, val title: String, val subtitle: String, val art: String?, val savedAt: Long) {
    fun toEntry(): Entry = when (kind) {
        "album" -> AlbumEntry(id, title, subtitle, art)
        "artist" -> ArtistEntry(id, title, subtitle, art)
        else -> PlaylistEntry(id, title, subtitle, art)
    }
}

@Entity(tableName = "lyrics")
data class LyricsRow(
    @PrimaryKey val trackId: String, val raw: String, val source: String, val fetchedAt: Long,
    /** Chosen or written by the user, so never replaced automatically. */
    val pinned: Boolean = false,
    val offsetMs: Int = 0,
)

@Entity(tableName = "searches")
data class SearchRow(@PrimaryKey val query: String, val at: Long)

@Dao
abstract class LibraryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun insert(row: TrackRow): Long
    @Query("UPDATE tracks SET title=:title, artists=:artists, album=COALESCE(:album,album), albumId=COALESCE(:albumId,albumId), durationSec=CASE WHEN :sec>0 THEN :sec ELSE durationSec END, art=COALESCE(:art,art) WHERE id=:id")
    protected abstract suspend fun refresh(id: String, title: String, artists: String, album: String?, albumId: String?, sec: Int, art: String?)

    /** Adds the track or freshens its details, leaving likes, plays and downloads alone. */
    @Transaction open suspend fun remember(t: Track) {
        val r = t.toRow()
        if (insert(r) == -1L && t.artists.isNotEmpty()) refresh(r.id, r.title, r.artists, r.album, r.albumId, r.durationSec, r.art)
    }

    @Query("SELECT * FROM tracks WHERE id=:id") abstract suspend fun row(id: String): TrackRow?
    @Query("SELECT * FROM tracks WHERE id=:id") abstract fun watch(id: String): Flow<TrackRow?>

    @Query("UPDATE tracks SET likedAt=:at WHERE id=:id") protected abstract suspend fun setLiked(id: String, at: Long?)
    @Transaction open suspend fun like(t: Track, liked: Boolean) { remember(t); setLiked(t.id, if (liked) System.currentTimeMillis() else null) }
    @Query("UPDATE tracks SET likedAt=:at WHERE id=:id AND likedAt IS NULL") protected abstract suspend fun likeIfNew(id: String, at: Long): Int
    /** Brings in likes made elsewhere, newest first. Returns how many weren't here yet. */
    @Transaction open suspend fun importLikes(tracks: List<Track>, newest: Long): Int { tracks.forEach { remember(it) }; return tracks.withIndex().sumOf { (i, t) -> likeIfNew(t.id, newest - i) } }
    @Query("SELECT id FROM tracks WHERE likedAt IS NOT NULL") abstract fun likedIds(): Flow<List<String>>
    @Query("SELECT * FROM tracks WHERE likedAt IS NOT NULL ORDER BY likedAt DESC") abstract fun liked(): Flow<List<TrackRow>>

    @Query("UPDATE tracks SET playedAt=:at, plays=plays+1 WHERE id=:id") protected abstract suspend fun bump(id: String, at: Long)
    @Transaction open suspend fun played(t: Track) { remember(t); bump(t.id, System.currentTimeMillis()) }
    @Query("SELECT * FROM tracks WHERE playedAt IS NOT NULL ORDER BY playedAt DESC LIMIT :n") abstract fun recent(n: Int): Flow<List<TrackRow>>
    @Query("SELECT * FROM tracks WHERE plays>1 ORDER BY plays DESC, playedAt DESC LIMIT :n") abstract fun mostPlayed(n: Int): Flow<List<TrackRow>>
    @Query("UPDATE tracks SET playedAt=NULL, plays=0") abstract suspend fun clearHistory()

    @Query("UPDATE tracks SET download=:s, queuedAt=:at WHERE id=:id AND download!='Done'") protected abstract suspend fun markQueued(id: String, s: DownloadState, at: Long)
    @Query("UPDATE tracks SET queuedAt=:at WHERE id=:id") protected abstract suspend fun retime(id: String, at: Long)
    @Transaction open suspend fun queueDownloads(tracks: List<Track>) {
        var at = System.currentTimeMillis()
        // A whole album also re-times songs that were here already, which keeps its running order.
        val album = tracks.size > 1 && tracks[0].albumId != null && tracks.all { it.albumId == tracks[0].albumId }
        tracks.forEach { remember(it); markQueued(it.id, DownloadState.Queued, at); if (album) retime(it.id, at); at++ }
    }
    @Query("SELECT * FROM tracks WHERE download='Queued' ORDER BY queuedAt LIMIT 1") abstract suspend fun nextQueued(): TrackRow?
    @Query("SELECT COUNT(*) FROM tracks WHERE download='Queued'") abstract suspend fun queuedCount(): Int
    @Query("UPDATE tracks SET download=:s, file=:file, fileSize=:size WHERE id=:id") abstract suspend fun setDownload(id: String, s: DownloadState, file: String?, size: Long)
    @Query("SELECT * FROM tracks WHERE download!='None' ORDER BY queuedAt DESC") abstract fun downloads(): Flow<List<TrackRow>>
    @Query("UPDATE tracks SET download='Queued' WHERE download='Failed'") abstract suspend fun retryFailed()

    @Query("SELECT p.id, p.name, COUNT(pt.id) AS count, (SELECT t.art FROM playlist_tracks x JOIN tracks t ON t.id=x.trackId WHERE x.playlistId=p.id ORDER BY x.position LIMIT 1) AS art FROM playlists p LEFT JOIN playlist_tracks pt ON pt.playlistId=p.id GROUP BY p.id ORDER BY p.createdAt DESC")
    abstract fun playlists(): Flow<List<PlaylistSummary>>
    @Insert abstract suspend fun addPlaylist(p: PlaylistRow): Long
    @Query("UPDATE playlists SET name=:name WHERE id=:id") abstract suspend fun rename(id: Long, name: String)
    @Query("SELECT * FROM playlists WHERE id=:id") abstract fun playlist(id: Long): Flow<PlaylistRow?>
    @Query("SELECT t.* FROM tracks t JOIN playlist_tracks pt ON pt.trackId=t.id WHERE pt.playlistId=:id ORDER BY pt.position") abstract fun playlistTracks(id: Long): Flow<List<TrackRow>>
    @Query("SELECT COALESCE(MAX(position),-1)+1 FROM playlist_tracks WHERE playlistId=:id") protected abstract suspend fun nextPosition(id: Long): Int
    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId=:id") protected abstract suspend fun members(id: Long): List<String>
    @Insert protected abstract suspend fun link(rows: List<PlaylistTrackRow>)
    /** Returns how many were actually new. */
    @Transaction open suspend fun addTo(playlist: Long, tracks: List<Track>): Int {
        val have = members(playlist).toSet()
        val fresh = tracks.distinctBy { it.id }.filter { it.id !in have }
        fresh.forEach { remember(it) }
        val at = nextPosition(playlist)
        link(fresh.mapIndexed { i, t -> PlaylistTrackRow(playlistId = playlist, trackId = t.id, position = at + i) })
        return fresh.size
    }
    @Query("DELETE FROM playlist_tracks WHERE playlistId=:playlist AND trackId=:track") abstract suspend fun removeFrom(playlist: Long, track: String)
    @Query("DELETE FROM playlist_tracks WHERE playlistId=:id") protected abstract suspend fun unlinkAll(id: Long)
    @Query("DELETE FROM playlists WHERE id=:id") protected abstract suspend fun dropPlaylist(id: Long)
    @Transaction open suspend fun deletePlaylist(id: Long) { unlinkAll(id); dropPlaylist(id) }

    @Query("DELETE FROM playlist_tracks WHERE trackId=:id") protected abstract suspend fun unlinkTrack(id: String)
    @Query("DELETE FROM tracks WHERE id=:id") protected abstract suspend fun dropTrack(id: String)
    /** Removes every trace of a song. */
    @Transaction open suspend fun forget(id: String) { unlinkTrack(id); dropLyrics(id); dropTrack(id) }

    @Upsert abstract suspend fun save(row: SavedRow)
    @Query("DELETE FROM saved WHERE id=:id") abstract suspend fun unsave(id: String)
    @Query("SELECT * FROM saved ORDER BY savedAt DESC") abstract fun saved(): Flow<List<SavedRow>>
    @Query("SELECT COUNT(*)>0 FROM saved WHERE id=:id") abstract fun isSaved(id: String): Flow<Boolean>

    @Query("SELECT * FROM lyrics WHERE trackId=:id") abstract suspend fun lyrics(id: String): LyricsRow?
    @Upsert abstract suspend fun putLyrics(row: LyricsRow)
    @Query("DELETE FROM lyrics WHERE trackId=:id") abstract suspend fun dropLyrics(id: String)
    @Query("DELETE FROM lyrics WHERE pinned=0 AND offsetMs=0 AND trackId NOT IN (SELECT id FROM tracks WHERE download='Done')") protected abstract suspend fun dropUnkept()
    @Query("UPDATE lyrics SET fetchedAt=0 WHERE pinned=0 AND offsetMs=0") protected abstract suspend fun ageRest()
    /** Looks everything up afresh, but downloads hold on to what they have until something replaces it. */
    @Transaction open suspend fun dropFetchedLyrics() { dropUnkept(); ageRest() }
    @Query("SELECT * FROM tracks WHERE download='Done' AND id NOT IN (SELECT trackId FROM lyrics WHERE raw!='')") abstract suspend fun downloadsWithoutLyrics(): List<TrackRow>
    @Query("SELECT trackId FROM lyrics WHERE raw!=''") abstract fun idsWithLyrics(): Flow<List<String>>

    @Upsert abstract suspend fun putSearch(row: SearchRow)
    @Query("DELETE FROM searches WHERE `query`=:q") abstract suspend fun dropSearch(q: String)
    @Query("SELECT `query` FROM searches ORDER BY at DESC LIMIT 12") abstract fun searches(): Flow<List<String>>
}

@Database(
    entities = [TrackRow::class, PlaylistRow::class, PlaylistTrackRow::class, SavedRow::class, LyricsRow::class, SearchRow::class],
    version = 1, exportSchema = false,
)
abstract class Db : RoomDatabase() {
    abstract fun library(): LibraryDao
    companion object { fun open(c: Context) = Room.databaseBuilder(c, Db::class.java, "library.db").build() }
}
