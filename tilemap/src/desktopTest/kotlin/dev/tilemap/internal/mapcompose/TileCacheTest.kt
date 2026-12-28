package dev.tilemap.internal.mapcompose

import dev.tilemap.*
import kotlinx.coroutines.*
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

class TileCacheTest {
    private val a = TileId(2,0,0)
    private val b = TileId(2,1,0)
    private val c = TileId(2,2,0)

    @Test fun reuseScopeIsolationAndPolicies() = runBlocking {
        val cache = TileMemoryCache()
        var calls = 0
        fun source(id: String = "id", revision: String = "A", tileSize: Int = 256) =
            xyzTileSource(id, tileSize = tileSize, revision = revision) { byteArrayOf((++calls).toByte()) }
        val s = source()
        assertNull(s.cached(cache, TileCachePolicy.CacheOnly).load(a))
        assertEquals(0,calls)
        val bytes = s.cached(cache).load(a)
        assertContentEquals(bytes, source().cached(cache).load(a))
        assertEquals(1,calls)
        source("other").cached(cache).load(a)
        source(revision = "B").cached(cache).load(a)
        source(tileSize = 512).cached(cache).load(a)
        assertEquals(4,calls)
        s.cached(cache, TileCachePolicy.Disabled).load(a)
        assertContentEquals(bytes, s.cached(cache, TileCachePolicy.CacheOnly).load(a))
        val next = s.cached(cache, TileCachePolicy.Refresh).load(a)
        assertEquals(6,calls)
        assertContentEquals(next,s.cached(cache).load(a))
        cache.clear()
        assertNull(s.cached(cache, TileCachePolicy.CacheOnly).load(a))
    }

    @Test fun lruAgesOutAndAvoidsOversizedEntries() = runBlocking {
        var calls = 0
        val source = xyzTileSource("a") { calls++; byteArrayOf(1,2) }
        val cache = TileMemoryCache(4)
        val local = source.cached(cache)
        for (tile in listOf(a,b,a,c,a,b)) local.load(tile)
        assertEquals(4,calls)
        val small = source.cached(TileMemoryCache(1))
        repeat(2) { small.load(a) }
        assertEquals(6,calls)
        val ttl = source.cached(TileMemoryCache(ttl = 10.milliseconds))
        ttl.load(a)
        delay(30)
        ttl.load(a)
        assertEquals(8,calls)
    }

    @Test fun missesCancellationAndFailuresDoNotPoisonAnEntry() = runBlocking {
        var n = 0
        val s = xyzTileSource("x") {
            when (++n) {
                1 -> null
                2 -> byteArrayOf()
                3 -> throw CancellationException()
                4 -> error("temporary failure")
                else -> byteArrayOf(8)
            }
        }.cached(TileMemoryCache())
        assertNull(s.load(a))
        assertEquals(0,s.load(a)?.size)
        assertFailsWith<CancellationException> { s.load(a) }
        assertFailsWith<IllegalStateException> { s.load(a) }
        repeat(2) { assertContentEquals(byteArrayOf(8),s.load(a)) }
        assertEquals(5,n)
    }
}
