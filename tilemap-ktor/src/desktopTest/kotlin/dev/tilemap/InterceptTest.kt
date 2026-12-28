package dev.tilemap

import kotlin.test.*

class InterceptTest {
    @Test fun interceptRetainsKeysAndWrapsInReverseOrder() = kotlinx.coroutines.runBlocking {
        val calls = mutableListOf<String>()
        val base = xyzTileSource("a", revision = "v2") { calls += "load"; null }
        val decorated = base.intercept { tile, next -> calls += "a"; next(tile) }
            .intercept { tile, next -> calls += "b"; next(tile) }
        assertSame(base.space, decorated.space)
        assertEquals(base.id, decorated.id)
        assertEquals("v2", decorated.revision)
        assertNull(decorated.load(TileId(0, 0, 0)))
        assertEquals(listOf("b","a","load"), calls)
    }
}
