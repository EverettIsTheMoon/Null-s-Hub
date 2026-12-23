package hub.nulls.nulltone.data

import hub.nulls.nulltone.App
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Likes always live on the phone. With an account they're also kept in step with YouTube Music. */
class Likes(private val app: App) {
    private val busy = Mutex()
    private val syncing get() = app.session.active && app.settings.now.syncLikes

    suspend fun set(t: Track, liked: Boolean) {
        app.db.like(t, liked)
        if (syncing && !t.isOwn) app.scope.launch { try { app.catalog.rate(t.id, liked) } catch (e: IOException) { app.player.say("Saved here, but not on YouTube Music. ${e.message}") } }
    }

    /** Brings over likes from the account. Never removes any, and never uploads ones made before signing in. */
    suspend fun import(): Int = busy.withLock {
        if (!syncing) return 0
        val full = app.session.likesImported; val newest = System.currentTimeMillis()
        val page = app.catalog.collection("LM")
        var added = app.db.importLikes(page.tracks, newest); var seen = page.tracks.size; var next = page.continuation
        // Newest come first, so once everything is here, a page with nothing new means the rest is known.
        while (next != null && seen < 10_000 && !(full && added == 0)) {
            val at = next; val (more, after) = app.catalog.collectionMore(at)
            if (more.isEmpty()) break
            val n = app.db.importLikes(more, newest - seen); added += n; seen += more.size
            if (full && n == 0) break
            next = after.takeIf { it != at }
        }
        // An account that stopped answering mid-way would look finished; only trust it while still signed in.
        if (app.session.active) app.session.likesImported = true
        added
    }
}
