package dev.tilemap

import org.junit.Assert.*
import org.junit.Test

class ArchiveSearchTest {
    @Test fun normalArchiveDoesNotFetchAnotherPage() {
        var calls = 0
        val first = sampleAddresses(3..6) { _, backwards ->
            calls++
            assertFalse(backwards)
            List(8) { TileId(3, it, 0) }
        }.first()
        assertEquals(TileId(3, 0, 0), first)
        assertEquals(1, calls)
    }

    @Test fun mixedArchiveFindsOtherEndAndKeepsAReadBudget() {
        val rows = (3..22).flatMap { z -> List(8) { TileId(z, it, 0) } }
        var calls = 0
        fun read(range: IntRange, backwards: Boolean): List<TileId> {
            calls++
            val data = rows.filter { it.z in range }
            return if (backwards) data.takeLast(4).reversed() else data.take(8)
        }
        val good = sampleAddresses(3..22, ::read).first { it.z == 22 }
        assertEquals(22, good.z)
        assertEquals(2, calls)
        calls = 0
        val addresses = sampleAddresses(3..22, ::read).toList()
        assertEquals(5, calls)
        assertEquals(24, addresses.size)
        assertEquals(addresses.toSet().size, addresses.size)
        assertTrue(sampleAddresses(4..4, ::read).all { it.z == 4 })
        assertEquals(MbTilesError.Empty, assertThrows(MbTilesException::class.java) {
            sampleAddresses(0..0, ::read).first()
        }.reason)
    }

    @Test fun providerClassificationKeepsLocalReasonAndBounds() {
        assertTrue(MbTilesException(MbTilesError.ReadFailed).failure.retryable)
        val size = MbTilesException(MbTilesError.TileTooLarge)
        assertFalse(size.failure.retryable)
        assertEquals(TileErrorKind.RESPONSE_TOO_LARGE, size.failure.kind)
        assertEquals("TileTooLarge", size.message)
        assertFalse(size.sampleExhausted)
    }

    @Test fun pageBoundariesByteBudgetAndStoredOrder() {
        val rows = List(320) { ArchiveCandidate(TileId(9, 1, it), if (it == 16) 64L else 2L) }
        var calls = 0
        val seen = (0..7).map { TileId(9, 1, 511 - it) }.toSet()
        fun sample(search: MbTilesSearch) = recoveryAddresses(search, MbTilesOptions(), 9..9, seen) { last, limit ->
            calls++
            assertTrue(limit in 1..64)
            rows.drop((last?.y ?: -1) + 1).take(limit)
        }
        assertTrue(sample(MbTilesSearch.Quick).none())
        assertEquals(0, calls)
        assertEquals(503, sample(MbTilesSearch.Default).first().y)
        assertEquals(1, calls)
        assertEquals(256, sample(MbTilesSearch.Default).count())
        assertEquals(312, sample(MbTilesSearch.Exhaustive).count())
        assertEquals(192, sample(MbTilesSearch.Exhaustive).last().y)
        assertEquals(494, sample(MbTilesSearch(null, 18)).last().y)
        assertEquals(8, sample(MbTilesSearch(9, 18)).count())
        assertThrows(IllegalArgumentException::class.java) { MbTilesSearch(-1) }
        assertThrows(IllegalArgumentException::class.java) { MbTilesSearch(maxAdditionalBytes = -1) }
    }
}
