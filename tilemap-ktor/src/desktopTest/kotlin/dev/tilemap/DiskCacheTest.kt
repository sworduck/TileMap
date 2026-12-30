@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap

import dev.tilemap.internal.http.RemoteTiles
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

class DiskCacheTest {
    @Test fun explicitRetryRepairsOnlyTheCorruptTile() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-repair").toFile()
        val cache = TileDiskCache(dir.path, "repair")
        val bypassLeaked = java.util.concurrent.atomic.AtomicBoolean()
        try {
            Server { attempt ->
                if (requestHeaders.getFirst("Cache-Control") == "no-cache") bypassLeaked.set(true)
                responseHeaders.add("Content-Type", "image/png")
                responseHeaders.add("Cache-Control", "max-age=3600")
                reply(bytes = if (attempt == 1) "invalid".encodeToByteArray() else png)
            }.use { server ->
                val source = RemoteTiles(server.url, TileHttpOptions(maxRetries = 0), { emptyMap() }) {
                    server.cached(cache, "1")
                }
                source.attach()
                try {
                    val broken = TileId(2, 0, 0)
                    val neighbour = TileId(2, 1, 0)
                    val error = assertFailsWith<dev.tilemap.internal.session.TileFailure> {
                        source.load(broken, 256)
                    }
                    assertEquals(TileErrorKind.INVALID_IMAGE, error.kind)
                    assertEquals(1, server.requests.size)
                    assertContentEquals(png, source.load(neighbour, 256))
                    assertContentEquals(png, source.load(broken, 256))
                    repeat(2) {
                        assertContentEquals(png, source.load(broken, 256))
                        assertContentEquals(png, source.load(neighbour, 256))
                    }
                    assertEquals(3, server.requests.size)
                    assertFalse(bypassLeaked.get())
                } finally { source.close() }
            }
        } finally {
            delay(200)
            dir.deleteRecursively()
        }
    }

    @Test fun reopenShareClearReviseAndNoStore() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-test").toFile()
        val cache = TileDiskCache(dir.path,"osm",1024*1024L)
        assertFailsWith<IllegalArgumentException> { cache.copy(namespace = "../") }
        Server {
            responseHeaders.add("Content-Type","image/png")
            responseHeaders.add("Cache-Control", if (requestURI.path.endsWith("1.png")) "no-store" else "max-age=600")
            reply()
        }.use { server ->
            suspend fun read(y: Int = 0, revision: String = "1") {
                val remote = RemoteTiles(server.url.substringBefore('?'), TileHttpOptions(), { emptyMap() }) {
                    server.cached(cache,revision)
                }
                remote.attach()
                try { assertContentEquals(png,remote.load(TileId(2,1,y),256)) }
                finally { remote.close() }
            }
            read(); read()
            assertEquals(1,server.requests.size)
            read(revision = "2")
            assertEquals(2,server.requests.size)
            cache.clear()
            read()
            assertEquals(3,server.requests.size)
            read(1); read(1)
            assertEquals(5,server.requests.size)
        }
        delay(200)
        dir.deleteRecursively()
        Unit
    }

    @Test fun agedTileRevalidatesAfterAnOutageWhileFreshNeighbourStaysLocal() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-age").toFile()
        val cache = TileDiskCache(dir.path, "age")
        val fresh = TileId(2, 1, 0)
        val aged = TileId(2, 1, 1)
        try {
            Server { attempt ->
                responseHeaders.add("Cache-Control", "max-age=600")
                responseHeaders.add("ETag", "\"v1\"")
                when {
                    attempt <= 2 -> {
                        responseHeaders.add("Age", if (attempt == 1) "30" else "900")
                        reply()
                    }
                    requestHeaders.getFirst("If-None-Match") != "\"v1\"" -> reply(412)
                    attempt == 3 -> reply(503)
                    else -> reply(304)
                }
            }.use { server ->
                fun open() = RemoteTiles(server.url, TileHttpOptions(maxRetries = 0), { emptyMap() }) {
                    server.cached(cache, "1")
                }.also { it.attach() }
                val first = open()
                try {
                    assertContentEquals(png, first.load(fresh, 256))
                    assertContentEquals(png, first.load(aged, 256))
                } finally { first.close() }
                val reopened = open()
                try {
                    assertContentEquals(png, reopened.load(fresh, 256))
                    val error = assertFailsWith<dev.tilemap.internal.session.TileFailure> {
                        reopened.load(aged, 256)
                    }
                    assertEquals(503, error.status)
                    assertTrue(error.retryable)
                    assertContentEquals(png, reopened.load(aged, 256))
                    assertContentEquals(png, reopened.load(fresh, 256))
                    assertEquals(listOf("/2/1/0.png", "/2/1/1.png", "/2/1/1.png", "/2/1/1.png"),
                        server.requests.map { it.path })
                } finally { reopened.close() }
            }
        } finally {
            delay(200)
            dir.deleteRecursively()
        }
    }

    @Test fun conditional304ReusesTheBody() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-validation").toFile()
        val cache = TileDiskCache(dir.path,"streets")
        val validated = java.util.concurrent.atomic.AtomicBoolean()
        Server {
            responseHeaders.add("Cache-Control","max-age=0")
            responseHeaders.add("ETag","\"v1\"")
            if (requestHeaders.getFirst("If-None-Match") == "\"v1\"") {
                validated.set(true)
                reply(304)
            } else reply()
        }.use { server ->
            val source = RemoteTiles(server.url,TileHttpOptions(),{ emptyMap() }) { server.cached(cache,"1") }
            source.attach()
            try { repeat(2) { assertContentEquals(png,source.load(TileId(1,1,0),256)) } }
            finally { source.close() }
            assertTrue(validated.get())
        }
        delay(200)
        dir.deleteRecursively()
        Unit
    }
}
