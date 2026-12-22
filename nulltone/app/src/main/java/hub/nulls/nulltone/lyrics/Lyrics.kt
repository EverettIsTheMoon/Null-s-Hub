package hub.nulls.nulltone.lyrics

import java.util.Locale

data class Word(val startMs: Long, val text: String)

/** A blank [text] marks an instrumental gap. */
data class Line(val startMs: Long, val text: String, val words: List<Word> = emptyList())

data class Lyrics(val lines: List<Line>, val synced: Boolean, val source: String) {
    val plain: String get() = lines.joinToString("\n") { it.text }

    /** Index of the line being sung at [ms], or -1 before the first one. */
    fun indexAt(ms: Long): Int {
        if (!synced) return -1
        var lo = 0; var hi = lines.size - 1; var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= ms) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** How long line [i] lasts: until the next one, or a few seconds for the last. */
    fun endOf(i: Int): Long = lines.getOrNull(i + 1)?.startMs ?: (lines[i].startMs + 6000)
}

object LyricsParser {
    private val STAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val WORD = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val OFFSET = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val P = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val SPAN = Regex("""<span\b([^>]*)>([^<]*)</span>(\s*)""", RegexOption.IGNORE_CASE)
    private val BEGIN = Regex("""\bbegin="([^"]+)"""")

    fun isSynced(raw: String) = STAMP.containsMatchIn(raw) || isTtml(raw)
    private fun isTtml(raw: String) = raw.contains("<tt", true) && raw.contains("<p ", true)

    fun parse(raw: String, source: String): Lyrics? {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim('\n')
        if (text.isBlank()) return null
        if (isTtml(text)) return ttml(text, source)
        if (!STAMP.containsMatchIn(text)) return Lyrics(text.split('\n').map { Line(0, it.trim()) }, false, source)
        // A positive LRC offset means lyrics should appear sooner.
        val shift = OFFSET.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val lines = text.lineSequence().flatMap { row ->
            val stamps = mutableListOf<Long>(); var at = 0
            while (true) {
                val m = STAMP.matchAt(row, at) ?: break
                stamps += ms(m); at = m.range.last + 1
                while (at < row.length && row[at] == ' ') at++
            }
            val body = row.substring(at)
            val first = stamps.firstOrNull() ?: return@flatMap emptySequence()
            val words = words(body, shift)
            val clean = if (words.isEmpty()) body.trim() else words.joinToString("") { it.text }.trim()
            stamps.asSequence().map { s ->
                Line((s - shift).coerceAtLeast(0), clean, words.map { it.copy(startMs = it.startMs + s - first) })
            }
        }.sortedBy { it.startMs }.toList()
        return if (lines.none { it.text.isNotBlank() }) null else Lyrics(lines, true, source)
    }

    private fun words(body: String, shift: Long): List<Word> {
        val marks = WORD.findAll(body).toList()
        if (marks.isEmpty()) return emptyList()
        return marks.mapIndexedNotNull { i, m ->
            val t = body.substring(m.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: body.length)
            if (t.isBlank()) null else Word((ms(m) - shift).coerceAtLeast(0), if (t.endsWith(' ') || i == marks.lastIndex) t.trimStart() else t)
        }
    }

    private fun ms(m: MatchResult): Long {
        val (min, sec, frac) = m.destructured
        return min.toLong() * 60_000 + sec.toLong() * 1000 + if (frac.isEmpty()) 0 else frac.padEnd(3, '0').toLong()
    }

    private fun ttml(text: String, source: String): Lyrics? {
        val lines = P.findAll(text).mapNotNull { m ->
            val start = BEGIN.find(m.groupValues[1])?.let { clock(it.groupValues[1]) } ?: return@mapNotNull null
            val words = SPAN.findAll(m.groupValues[2]).mapNotNull { s ->
                BEGIN.find(s.groupValues[1])?.let { b -> clock(b.groupValues[1])?.let { Word(it, unescape(s.groupValues[2] + s.groupValues[3].take(1))) } }
            }.toList()
            Line(start, unescape(m.groupValues[2].replace(Regex("<[^>]+>"), "")).replace(Regex("\\s+"), " ").trim(), words)
        }.sortedBy { it.startMs }.toList()
        return if (lines.isEmpty()) null else Lyrics(lines, true, source)
    }

    private fun clock(v: String): Long? {
        v.removeSuffix("s").toDoubleOrNull()?.let { return (it * 1000).toLong() }
        val parts = v.split(':').map { it.toDoubleOrNull() ?: return null }
        return (parts.fold(0.0) { a, p -> a * 60 + p } * 1000).toLong()
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    fun stamp(ms: Long): String {
        val cs = ((ms + 5) / 10).coerceAtLeast(0)
        return String.format(Locale.ROOT, "[%02d:%02d.%02d]", cs / 6000, cs / 100 % 60, cs % 100)
    }

    fun toLrc(lines: List<Line>): String = lines.joinToString("\n") { stamp(it.startMs) + it.text }
}
