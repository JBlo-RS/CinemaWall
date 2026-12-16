package com.cinemawall.launcher.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/**
 * Reads YouTube video files (googlevideo.com) in pieces.
 *
 * YouTube slows down or cuts off a request that tries to download a whole
 * video file in one go, which left trailers buffering forever. It serves
 * pieces asked for with its own `range=start-end` address setting at full
 * speed, so this asks for [chunkBytes] at a time and stitches them together.
 * Any other address passes straight through.
 */
@OptIn(UnstableApi::class)
class YouTubeChunkedDataSource(
    private val upstream: DataSource,
    private val chunkBytes: Long = CHUNK_BYTES,
) : DataSource {

    private var chunked = false
    private var spec: DataSpec? = null
    private var position = 0L            // next byte (from the start of the file) to hand out
    private var remaining = UNSET        // bytes still to hand out, or UNSET if unknown
    private var chunkEnd = -1L           // last byte (inclusive) of the piece now open
    private var upstreamOpen = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host.orEmpty()
        // Only whole files (they carry their size as "clen"); HLS pieces and anything else pass through.
        chunked = host.endsWith("googlevideo.com") &&
            dataSpec.uri.getQueryParameter("clen") != null &&
            dataSpec.uri.getQueryParameter("range") == null
        if (!chunked) {
            upstreamOpen = true
            return upstream.open(dataSpec)
        }
        spec = dataSpec
        position = dataSpec.position
        // googlevideo addresses carry the file size as "clen", so the length is known up front.
        val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        remaining = when {
            dataSpec.length != UNSET -> dataSpec.length
            total != null -> (total - position).coerceAtLeast(0)
            else -> UNSET
        }
        if (remaining == 0L) return 0L
        openPiece()
        return remaining
    }

    private fun openPiece() {
        val base = spec ?: throw IllegalStateException("not opened")
        var end = position + chunkBytes - 1
        if (remaining != UNSET) end = minOf(end, position + remaining - 1)
        val uri = base.uri.buildUpon().appendQueryParameter("range", "$position-$end").build()
        upstream.open(
            base.buildUpon()
                .setUri(uri)
                .setPosition(0)
                .setLength(UNSET)
                .build()
        )
        upstreamOpen = true
        chunkEnd = end
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        while (true) {
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val want = if (remaining == UNSET) length else minOf(length.toLong(), remaining).toInt()
            val n = upstream.read(buffer, offset, want)
            if (n != C.RESULT_END_OF_INPUT) {
                position += n
                if (remaining != UNSET) remaining -= n
                return n
            }
            // This piece is used up.
            upstream.close()
            upstreamOpen = false
            if (position <= chunkEnd) return C.RESULT_END_OF_INPUT // the file ended inside this piece
            try {
                openPiece()
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                // Asking past the end of a file of unknown length: that's the end.
                if (e.responseCode == 416 && remaining == UNSET) return C.RESULT_END_OF_INPUT
                throw e
            }
        }
    }

    override fun getUri(): Uri? = upstream.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
        spec = null
    }

    /** Wraps another factory (normally DefaultHttpDataSource) so every source it makes reads in pieces. */
    class Factory(
        private val upstream: DataSource.Factory,
        private val chunkBytes: Long = CHUNK_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = YouTubeChunkedDataSource(upstream.createDataSource(), chunkBytes)
    }

    companion object {
        /** 10 MB: few enough requests to be quick, small enough that YouTube doesn't throttle. */
        const val CHUNK_BYTES = 10L * 1024 * 1024
        private val UNSET = C.LENGTH_UNSET.toLong()
    }
}
