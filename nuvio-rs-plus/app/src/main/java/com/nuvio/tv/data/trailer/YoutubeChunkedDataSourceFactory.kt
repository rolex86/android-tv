package com.nuvio.tv.data.trailer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.nuvio.tv.core.diagnostics.RemoteDebugConsole
import java.io.EOFException

/**
 * Fetches direct YouTube adaptive streams in bounded chunks. YouTube can reject
 * ranges beyond the end of a file (notably short audio tracks) with HTTP 403.
 * Other hosts and already-ranged URLs retain standard HTTP behavior.
 */
@UnstableApi
class YoutubeChunkedDataSourceFactory(
    private val chunkSizeBytes: Long = CHUNK_SIZE
) : DataSource.Factory {

    init {
        require(chunkSizeBytes > 0)
    }

    companion object {
        private const val CHUNK_SIZE = 10L * 1024 * 1024
    }

    override fun createDataSource(): DataSource {
        val upstream = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
            .createDataSource()
        return YoutubeChunkedDataSource(upstream, chunkSizeBytes)
    }

    private class YoutubeChunkedDataSource(
        private val upstream: DefaultHttpDataSource,
        private val chunkSize: Long
    ) : DataSource {

        private var originalDataSpec: DataSpec? = null
        private var cursor: TrailerChunkCursor? = null
        private var chunkOpen = false

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            originalDataSpec = dataSpec
            cursor = null
            chunkOpen = false
            val uri = dataSpec.uri
            val host = uri.host.orEmpty().lowercase()
            if ((host != "googlevideo.com" && !host.endsWith(".googlevideo.com")) ||
                dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET ||
                uri.getQueryParameter("range") != null
            ) {
                return upstream.open(dataSpec)
            }

            try {
                // Prefer the resource length in the original signed URL. If absent,
                // a one-byte standard HTTP range exposes the total via Content-Range.
                val resourceLength = uri.getQueryParameter("clen")
                    ?.toLongOrNull()?.takeIf { it > 0 }
                    ?: probeResourceLength(dataSpec)

                // Without a trustworthy size, do not manufacture a potentially
                // out-of-bounds query range; preserve ordinary HTTP DataSource behavior.
                if (resourceLength == null) {
                    RemoteDebugConsole.record("TRAILER", "Length unavailable; using standard HTTP source")
                    return upstream.open(dataSpec)
                }

                if (dataSpec.position > resourceLength) {
                    throw EOFException("Trailer position beyond resource length")
                }
                val state = TrailerChunkCursor(
                    start = dataSpec.position,
                    requestedLength = dataSpec.length.takeIf { it != C.LENGTH_UNSET.toLong() },
                    resourceLength = resourceLength,
                    chunkSize = chunkSize
                )
                cursor = state
                val resultLength = state.remaining
                RemoteDebugConsole.record("TRAILER", "Bounded stream length=$resourceLength start=${state.position} remaining=$resultLength")
                if (resultLength > 0) openNextChunk(state)
                return resultLength
            } catch (e: Exception) {
                recordFailure("open", e)
                throw e
            }
        }

        private fun probeResourceLength(spec: DataSpec): Long? {
            val probe = spec.buildUpon().setPosition(0).setLength(1).build()
            return try {
                upstream.open(probe)
                val responseHeaders = upstream.responseHeaders
                fun header(name: String): String? =
                    responseHeaders.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
                        ?.value?.firstOrNull()
                trailerResourceLength(header("Content-Range"))
                    ?: if (upstream.responseCode == 200) {
                        header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                    } else null
            } finally {
                upstream.close()
            }
        }

        private fun openNextChunk(state: TrailerChunkCursor) {
            val spec = checkNotNull(originalDataSpec)
            val range = state.beginChunk()
            val rangedUri = spec.uri.buildUpon()
                .appendQueryParameter("range", "${range.first}-${range.last}")
                .build()
            val chunkSpec = spec.buildUpon()
                .setUri(rangedUri)
                .setPosition(0)
                .setLength(C.LENGTH_UNSET.toLong())
                .build()
            // The query parameter already selects the range; do not add a second
            // HTTP Range via DataSpec.length.
            upstream.open(chunkSpec)
            chunkOpen = true
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val state = cursor ?: return upstream.read(buffer, offset, length)
            if (state.remaining == 0L) return C.RESULT_END_OF_INPUT

            try {
                if (state.chunkRemaining == 0L) {
                    if (chunkOpen) {
                        upstream.close()
                        chunkOpen = false
                    }
                    openNextChunk(state)
                }
                val count = upstream.read(buffer, offset, minOf(length.toLong(), state.chunkRemaining).toInt())
                if (count == C.RESULT_END_OF_INPUT) {
                    // A truncated chunk is a transport error, not a successful EOF.
                    throw EOFException("Trailer chunk ended before its requested length")
                }
                state.consume(count)
                return count
            } catch (e: Exception) {
                recordFailure("read", e)
                throw e
            }
        }

        private fun recordFailure(stage: String, e: Exception) {
            val code = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            RemoteDebugConsole.record("TRAILER", "Chunk $stage failed: ${e.javaClass.simpleName} HTTP=${code ?: "-"}")
        }

        override fun getUri(): Uri? = upstream.uri ?: originalDataSpec?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun close() {
            try {
                upstream.close()
            } finally {
                originalDataSpec = null
                cursor = null
                chunkOpen = false
            }
        }
    }
}
