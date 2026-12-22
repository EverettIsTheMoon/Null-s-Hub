package hub.nulls.nulltone.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * Streams a file as a series of short range requests that read as one.
 * YouTube sometimes refuses "from here to the end" requests with a 403, but serves bounded ones.
 */
@UnstableApi
class PiecewiseSource(private val http: HttpDataSource, private val link: (DataSpec) -> Uri) : DataSource {
    private lateinit var spec: DataSpec
    private var at = 0L
    private var end = 0L
    private var pieceLeft = 0L

    override fun addTransferListener(l: TransferListener) = http.addTransferListener(l)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec; at = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) at + dataSpec.length else Long.MAX_VALUE
        openPiece()
        val total = http.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
            ?.substringAfterLast('/')?.toLongOrNull()
        end = if (total != null) minOf(end, total) else at + pieceLeft
        return end - at
    }

    private fun openPiece() {
        val piece = spec.buildUpon().setUri(link(spec)).setPosition(at).setLength(minOf(SIZE, end - at)).build()
        val got = http.open(piece)
        pieceLeft = if (got == C.LENGTH_UNSET.toLong()) piece.length else got
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (at >= end) return C.RESULT_END_OF_INPUT
        if (pieceLeft <= 0) { http.close(); openPiece() }
        val n = http.read(buffer, offset, minOf(length.toLong(), pieceLeft).toInt())
        // The last piece is asked for in full even when the file ends sooner.
        if (n == C.RESULT_END_OF_INPUT) { at = end; return n }
        at += n; pieceLeft -= n
        return n
    }

    override fun getUri(): Uri? = http.uri
    override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders
    override fun close() = http.close()

    private companion object { const val SIZE = 1024 * 1024L }
}
