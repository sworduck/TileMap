package dev.tilemap

import kotlin.test.*
import kotlinx.coroutines.*

class TileSourceTest {
    @Test fun cacheAndMiss() = runBlocking {
        val calls = mutableListOf<TileId>()
        val original = xyzTileSource(id = "roads", revision = "v2") { tile ->
            calls.add(tile)
            if (tile.x == 0) null else byteArrayOf(2)
        }
        val source = original.intercept { tile, next ->
            if (tile.z == 0) byteArrayOf(1) else next(tile)
        }
        assertSame(original.space, source.space)
        assertEquals("roads", source.id)
        assertEquals("v2", source.revision)
        assertEquals(TileGrid(67_108_864, 67_108_864, 256, 0..18), source.space.grid)
        assertContentEquals(byteArrayOf(1), source.load(TileId(0, 0, 0)))
        assertTrue(calls.isEmpty())
        val miss = TileId(1, 0, 1)
        assertNull(source.load(miss))
        val hit = TileId(1, 1, 0)
        val bytes = source.load(hit)
        val second = source.load(hit)
        assertNotSame(bytes, second)
        assertContentEquals(byteArrayOf(2), second)
        assertEquals(listOf(miss, hit, hit), calls)
    }

    @Test fun failureAndCancellationRemainObservable() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val source = TileSource("plan", PixelSpace("floor", 512, 256, 1)) { tile ->
            if (tile.x == 0) error("unavailable")
            started.complete(Unit)
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }.intercept { tile, next -> next(tile) }
        assertFailsWith<IllegalStateException> { source.load(TileId(0, 0, 0)) }
        withTimeout(3000) {
            val request = launch { source.load(TileId(0, 1, 0)) }
            started.await()
            request.cancelAndJoin()
            assertTrue(request.isCancelled && cancelled.isCompleted)
        }
    }
}
