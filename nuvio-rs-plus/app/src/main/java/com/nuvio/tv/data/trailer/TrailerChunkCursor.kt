package com.nuvio.tv.data.trailer

/**
 * Tracks the actual bytes remaining in a bounded request, independently of
 * the HTTP transport. A chunk must never extend past the end of the resource.
 */
internal class TrailerChunkCursor(
    start: Long,
    requestedLength: Long?,
    resourceLength: Long,
    private val chunkSize: Long
) {
    init {
        require(start >= 0 && start <= resourceLength)
        require(requestedLength == null || requestedLength >= 0)
        require(chunkSize > 0)
    }

    var position: Long = start
        private set
    var remaining: Long = minOf(requestedLength ?: Long.MAX_VALUE, resourceLength - start)
        private set
    var chunkRemaining: Long = 0
        private set

    fun beginChunk(): LongRange {
        check(remaining > 0 && chunkRemaining == 0L)
        chunkRemaining = minOf(chunkSize, remaining)
        return position..(position + chunkRemaining - 1)
    }

    fun consume(count: Int) {
        require(count >= 0 && count.toLong() <= chunkRemaining)
        position += count
        remaining -= count
        chunkRemaining -= count
    }
}

internal fun trailerResourceLength(contentRange: String?): Long? =
    contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
