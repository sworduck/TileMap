@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap

import dev.tilemap.internal.http.RemoteTiles
import dev.tilemap.internal.http.tileClient
import dev.tilemap.internal.http.cachedClient
import dev.tilemap.internal.session.TileFailure
import io.ktor.client.HttpClient
import kotlinx.coroutines.*
import java.nio.file.Files
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/** JDK HttpsServer always writes HTTP/1.1. Write the actual status line over TLS instead. */
private class TilePeer(
    val version: String = "1.0",
    val connection: String? = null,
    val persistent: Boolean = false,
    val firstStatus: Int = 503,
    val cacheable: Boolean = false,
    val warmCount: Int = 0,
    val firstBodyDelayMillis: Long = 0,
    val heldColumn: Int? = null
) : AutoCloseable {
    private val server = TestTls.server.sslContext().serverSocketFactory
        .createServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool()
    private val allWarm = CountDownLatch(warmCount)
    private val retire = CountDownLatch(1)
    private val retired = CountDownLatch(if (heldColumn == null) warmCount else warmCount - 1)
    val releaseHeld = CountDownLatch(1)
    private val sockets = CopyOnWriteArrayList<Socket>()

    fun closeIdle() {
        retire.countDown()
        check(retired.await(5, TimeUnit.SECONDS))
    }

    val requests = CopyOnWriteArrayList<Int>()
    val url = "https://127.0.0.1:" + server.localPort + "/{z}/{x}/{y}.png"

    init {
        pool.execute {
            var index = 0
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: IOException) {
                    if (server.isClosed) break else throw e
                }
                val id = ++index
                sockets.add(socket)
                pool.execute {
                    try { socket.use { respond(it, id) } }
                    catch (_: IOException) { /* Client or test closed the connection. */ }
                }
            }
        }
    }

    private fun respond(socket: Socket, id: Int) {
        socket.soTimeout = 5000
        val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
        val out = socket.getOutputStream()
        do {
            val line = input.readLine() ?: return
            if (!line.startsWith("GET ")) return
            while (!input.readLine().isNullOrEmpty()) { }
            val code = synchronized(requests) {
                requests.add(id)
                if (requests.size == 1) firstStatus else 200
            }
            if (id <= warmCount) {
                allWarm.countDown()
                if (!allWarm.await(5, TimeUnit.SECONDS)) return
            }
            val held = heldColumn != null && line.startsWith("GET /3/$heldColumn/0.png ")
            if (held && !releaseHeld.await(10, TimeUnit.SECONDS)) return
            val body = if (code == 200) png else "busy".toByteArray()
            val reason = if (code == 200) "OK" else "Unavailable"
            val headers = buildString {
                append("HTTP/$version $code $reason\r\n")
                if (connection != null) append("Connection: $connection\r\n")
                if (cacheable && code == 200) append("Cache-Control: max-age=3600\r\n")
                append("Content-Type: image/png\r\n")
                append("Content-Length: ").append(body.size).append("\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.US_ASCII))
            if (code == 503 && firstBodyDelayMillis > 0) {
                out.flush()
                Thread.sleep(firstBodyDelayMillis)
            }
            out.write(body)
            out.flush()
            if (!held && id <= warmCount) {
                if (retire.await(10, TimeUnit.SECONDS)) {
                    socket.shutdownOutput()
                    retired.countDown()
                }
                return
            }
        } while (persistent)
    }

    override fun close() {
        releaseHeld.countDown()
        retire.countDown()
        server.close()
        sockets.forEach { it.close() }
        pool.shutdownNow()
    }
}

private fun OkHttpClient.Builder.trustPeer() =
    sslSocketFactory(TestTls.client.sslSocketFactory(), TestTls.client.trustManager)

private val address = TileId(0, 0, 0)

private suspend fun TilePeer.exercise(expected: List<Int>, automatic: Boolean = false) {
    val clients = CopyOnWriteArrayList<HttpClient>()
    val remote = RemoteTiles(url, TileHttpOptions(maxRetries = if (automatic) 1 else 0), { emptyMap() }) {
        tileClient { trustPeer() }.also { clients.add(it) }
    }
    remote.attach()
    try {
        if (firstStatus == 503 && !automatic) {
            val failure = assertFailsWith<TileFailure> { remote.load(address, 256) }
            assertEquals(503, failure.status)
            assertEquals(listOf(1), requests.toList())
        }
        repeat(expected.size - if (firstStatus == 503) 1 else 0) {
            assertContentEquals(png, remote.load(address, 256))
        }
        assertEquals(expected, requests.toList())
    } finally {
        remote.close()
    }
    assertEquals(if (version == "1.0" && !persistent) 2 else 1, clients.size)
    withTimeout(5000) { clients.forEach { it.coroutineContext.job.join() } }
}

class HttpPersistenceTest {
    @Test fun splitErrorBodyDoesNotRetireReusableHttp11Connection() = runBlocking {
        TilePeer(version = "1.1", persistent = true, firstBodyDelayMillis = 30)
            .use { it.exercise(listOf(1, 1, 1)) }
    }

    // Reserve four HTTP/1.1 connections, then retire them as one idle batch. A retry that
    // simply takes the next socket from the same pool never even reaches the server.
    private suspend fun afterIdle(policy: TileHttpOptions, cache: TileDiskCache? = null) {
        TilePeer(version = "1.1", persistent = true, firstStatus = 200, warmCount = 4,
            cacheable = cache != null).use { peer ->
            val attempts = AtomicInteger()
            val source = RemoteTiles(peer.url, policy, { attempts.incrementAndGet(); emptyMap() }) {
                if (cache == null) tileClient { trustPeer() } else cachedClient(cache, "1") { trustPeer() }
            }
            source.attach()
            try {
                coroutineScope {
                    repeat(4) { i ->
                        launch { assertContentEquals(png, source.load(TileId(3, i, 0), 256)) }
                    }
                }
                peer.closeIdle()
                val next = TileId(3, 5, 0)
                if (policy.maxRetries == 0) {
                    val failure = assertFailsWith<TileFailure> { source.load(next, 256) }
                    assertEquals(TileErrorKind.NETWORK, failure.kind)
                    assertTrue(failure.retryable)
                    assertEquals(5, attempts.get())
                    assertEquals(4, peer.requests.size)
                }
                assertContentEquals(png, source.load(next, 256))
                assertEquals(6, attempts.get())
                assertEquals(listOf(1, 2, 3, 4, 5), peer.requests.sorted())
                // The replacement connection is reusable. Clearing idle transports must not
                // evict a cached image or force HTTP/1.1 into non-persistent mode.
                if (cache != null) {
                    assertContentEquals(png, source.load(TileId(3, 0, 0), 256))
                    assertEquals(5, peer.requests.size)
                }
                assertContentEquals(png, source.load(TileId(3, 6, 0), 256))
                assertEquals(listOf(5, 5), peer.requests.takeLast(2))
            } finally {
                source.close()
            }
        }
    }

    @Test fun defaultRetryAfterIdle() = runBlocking { afterIdle(TileHttpOptions()) }
    @Test fun manualRetryAfterIdle() = runBlocking { afterIdle(TileHttpOptions(maxRetries = 0)) }

    @Test fun diskCacheSurvivesIdleRecovery() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-idle").toFile()
        try {
            afterIdle(TileHttpOptions(), TileDiskCache(dir.path, "idle"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun idleRecoveryDoesNotCancelAnActiveRequest() = runBlocking {
        TilePeer(version = "1.1", persistent = true, firstStatus = 200, warmCount = 4,
            heldColumn = 3).use { peer ->
            val source = RemoteTiles(peer.url, TileHttpOptions(), { emptyMap() }) { tileClient { trustPeer() } }
            source.attach()
            try {
                coroutineScope {
                    val loads = List(4) { x -> async { source.load(TileId(3, x, 0), 256) } }
                    try {
                        loads.take(3).awaitAll().forEach { assertContentEquals(png, it) }
                        peer.closeIdle()
                        assertContentEquals(png, source.load(TileId(3, 4, 0), 256))
                        assertFalse(loads.last().isCompleted)
                    } finally {
                        peer.releaseHeld.countDown()
                    }
                    assertContentEquals(png, loads.last().await())
                    assertEquals(listOf(1, 2, 3, 4, 5), peer.requests.sorted())
                }
            } finally {
                source.close()
            }
        }
    }

    @Test fun manualRetryAfterHttp10WithoutConnectionHeader() = runBlocking {
        TilePeer().use { it.exercise(listOf(1, 2, 3)) }
    }

    @Test fun consecutiveSuccessfulHttp10Tiles() = runBlocking {
        TilePeer(firstStatus = 200).use { it.exercise(listOf(1, 2, 3)) }
    }

    @Test fun automaticRetryGetsItsOneAllowedAttempt() = runBlocking {
        TilePeer().use { it.exercise(listOf(1, 2), automatic = true) }
    }

    @Test fun explicitlyClosedHttp10IsNotReused() = runBlocking {
        TilePeer(connection = "close").use { it.exercise(listOf(1, 2, 3)) }
    }

    @Test fun negotiatedHttp10KeepAliveIsReused() = runBlocking {
        TilePeer(connection = "Keep-Alive", persistent = true).use { it.exercise(listOf(1, 1, 1)) }
    }

    @Test fun mixedCaseConnectionTokensAllowHttp10Reuse() = runBlocking {
        TilePeer(connection = "custom, kEeP-aLiVe", persistent = true).use { it.exercise(listOf(1, 1, 1)) }
    }

    @Test fun closeOverridesKeepAliveOnHttp10() = runBlocking {
        TilePeer(connection = "keep-alive, Close").use { it.exercise(listOf(1, 2, 3)) }
    }

    @Test fun parallelLoadsAfterFirstHttp10ResponseShareOneFallbackClient() = runBlocking {
        TilePeer(firstStatus = 200).use { peer ->
            val clients = CopyOnWriteArrayList<HttpClient>()
            val source = RemoteTiles(peer.url, TileHttpOptions(maxRetries = 0), { emptyMap() }) {
                tileClient { trustPeer() }.also { clients.add(it) }
            }
            source.attach()
            try {
                assertContentEquals(png, source.load(address, 256))
                coroutineScope {
                    repeat(12) { i ->
                        launch { assertContentEquals(png, source.load(TileId(4, i, 0), 256)) }
                    }
                }
                assertEquals(13, peer.requests.size)
                assertEquals(13, peer.requests.toSet().size)
                assertEquals(2, clients.size)
            } finally {
                source.close()
            }
            withTimeout(5000) { clients.forEach { it.coroutineContext.job.join() } }
        }
    }

    @Test fun diskCacheSurvivesHttp10PoolChange() = runBlocking {
        val dir = Files.createTempDirectory("tilemap-http10").toFile()
        val cache = TileDiskCache(dir.path, "legacy")
        try {
            TilePeer(firstStatus = 200, cacheable = true).use { peer ->
                val clients = CopyOnWriteArrayList<HttpClient>()
                val source = RemoteTiles(peer.url, TileHttpOptions(maxRetries = 0), { emptyMap() }) {
                    cachedClient(cache, "1") { trustPeer() }.also { clients.add(it) }
                }
                source.attach()
                try {
                    repeat(2) { assertContentEquals(png, source.load(address, 256)) }
                    assertEquals(listOf(1), peer.requests.toList())
                    cache.clear()
                    assertContentEquals(png, source.load(address, 256))
                    assertEquals(listOf(1, 2), peer.requests.toList())
                } finally {
                    source.close()
                }
                withTimeout(5000) { clients.forEach { it.coroutineContext.job.join() } }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun defaultHttp11PersistenceIsPreserved() = runBlocking {
        TilePeer(version = "1.1", persistent = true).use { it.exercise(listOf(1, 1, 1)) }
    }
}
