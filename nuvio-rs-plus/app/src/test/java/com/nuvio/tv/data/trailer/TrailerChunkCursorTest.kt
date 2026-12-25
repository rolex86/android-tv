package com.nuvio.tv.data.trailer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrailerChunkCursorTest {
    private val chunk = 10L * 1024 * 1024

    @Test fun shortAudioIsBoundedToActualLength() {
        val cursor = TrailerChunkCursor(0, null, 2_382_959, chunk)
        assertEquals(2_382_959L, cursor.remaining)
        assertEquals(0L..2_382_958L, cursor.beginChunk())
        cursor.consume(2_382_959)
        assertEquals(0L, cursor.remaining)
        assertEquals(0L, cursor.chunkRemaining)
    }

    @Test fun videoChunksAreContiguousAndFinalChunkIsBounded() {
        val cursor = TrailerChunkCursor(0, null, 30_701_100, chunk)
        assertEquals(0L..(chunk - 1), cursor.beginChunk())
        cursor.consume(chunk.toInt())
        assertEquals(chunk..(2 * chunk - 1), cursor.beginChunk())
        cursor.consume(1234)
        cursor.consume((chunk - 1234).toInt())
        assertEquals((2 * chunk)..30_701_099L, cursor.beginChunk())
        cursor.consume(cursor.chunkRemaining.toInt())
        assertEquals(30_701_100L, cursor.position)
        assertEquals(0L, cursor.remaining)
    }

    @Test fun seekAndExplicitLengthRespectResourceEnd() {
        val cursor = TrailerChunkCursor(2_000_000, 10_000_000, 2_382_959, chunk)
        assertEquals(382_959L, cursor.remaining)
        assertEquals(2_000_000L..2_382_958L, cursor.beginChunk())
        val bounded = TrailerChunkCursor(100, 200, 1_000, chunk)
        assertEquals(100L..299L, bounded.beginChunk())
    }

    @Test fun exactEndIsEofWithoutOpeningAnotherChunk() {
        val cursor = TrailerChunkCursor(chunk, null, chunk, chunk)
        assertEquals(0L, cursor.remaining)
    }

    @Test fun parsesTotalRatherThanProbeLength() {
        assertEquals(2_382_959L, trailerResourceLength("bytes 0-0/2382959"))
        assertNull(trailerResourceLength("bytes 0-0/*"))
        assertNull(trailerResourceLength(null))
    }
}
