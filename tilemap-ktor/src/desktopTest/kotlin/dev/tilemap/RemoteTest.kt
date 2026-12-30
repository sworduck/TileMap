@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap

import dev.tilemap.internal.http.*
import dev.tilemap.internal.session.TileFailure
import kotlinx.coroutines.*
import kotlin.test.*
import java.util.concurrent.atomic.AtomicInteger

private val id = TileId(3, 5, 2)
private val once = TileHttpOptions(maxRetries = 0)
private suspend fun RemoteTiles.read() = load(id, 256)
private suspend fun RemoteTiles.failure(kind: TileErrorKind, code: Int? = null) =
    assertFailsWith<TileFailure> { read() }.also {
        assertEquals(kind, it.kind)
        assertEquals(code, it.status)
        assertNull(it.cause)
        assertFalse(it.toString().contains("secret"))
    }

internal suspend fun <T> Server.usingSource(
    policy: TileHttpOptions = once,
    block: suspend RemoteTiles.() -> T
): T {
    val remote = RemoteTiles(url, policy, { emptyMap() }, ::client)
    remote.attach()
    return try { remote.block() } finally { remote.close() }
}

class RemoteTest {
    @Test fun errorStatusDoesNotDependOnReadingAStalledOrOversizedBody() = runBlocking {
        for (length in listOf(4L, 32L * 1024 * 1024)) {
            val release = java.util.concurrent.CountDownLatch(1)
            Server { attempt ->
                if (attempt == 1) {
                    sendResponseHeaders(503, length)
                    responseBody.flush()
                    release.await(8, java.util.concurrent.TimeUnit.SECONDS)
                } else reply()
            }.use { server ->
                server.usingSource(TileHttpOptions(timeoutMillis = 3_000, maxRetries = 0, maxConcurrentRequests = 1)) {
                    try {
                        assertTrue(failure(TileErrorKind.HTTP_STATUS, 503).retryable)
                        assertContentEquals(png, read())
                        assertEquals(2, server.requests.size)
                    } finally {
                        release.countDown()
                    }
                }
            }
        }
    }

    @Test fun blockedPeerStopsBeforeHeadersAndDoesNotRetry() = runBlocking {
        Server { reply() }.use { server ->
            val pin = okhttp3.CertificatePinner.pin(TestTls.certificate.certificate)
            val remote = RemoteTiles(server.url, TileHttpOptions(maxRetries = 2),
                { mapOf("Authorization" to "secret") }) {
                tileClient {
                    sslSocketFactory(TestTls.client.sslSocketFactory(), TestTls.client.trustManager)
                    addNetworkInterceptor(TileCertificatePolicy(setOf(pin)))
                }
            }
            remote.attach()
            try {
                assertFalse(remote.failure(TileErrorKind.NETWORK).retryable)
                assertTrue(server.requests.isEmpty())
            } finally { remote.close() }
            // A different client with the same valid test CA still works.
            server.usingSource { assertContentEquals(png, read()) }
            assertEquals(1, server.requests.size)
        }
    }

    @Test fun platformTrustIsStillRequired() = runBlocking {
        Server { reply() }.use { server ->
            val remote = RemoteTiles(server.url, once, { emptyMap() }, ::platformClient)
            remote.attach()
            try {
                assertFalse(remote.failure(TileErrorKind.NETWORK).retryable)
                assertTrue(server.requests.isEmpty())
            } finally { remote.close() }
        }
    }

    @Test fun closingOneMapKeepsTheOtherMapAndAppClientUsable() = runBlocking {
        Server { reply() }.use { server ->
            val app = server.applicationClient()
            val request = okhttp3.Request.Builder().url(server.url.substringBefore("/{z}") + "/app.png").build()
            val a = RemoteTiles(server.url, once, { emptyMap() }, server::client)
            val b = RemoteTiles(server.url, once, { emptyMap() }, server::client)
            a.attach()
            b.attach()
            try {
                coroutineScope {
                    val left = async { a.read() }
                    val right = async { b.read() }
                    assertContentEquals(png, left.await())
                    assertContentEquals(png, right.await())
                }
                a.close()
                assertContentEquals(png, b.read())
                b.close()
                assertFalse(app.dispatcher.executorService.isShutdown)
                app.newCall(request).execute().use { assertEquals(200, it.code) }
                assertEquals(4, server.requests.size)
            } finally {
                a.close()
                b.close()
                app.dispatcher.executorService.shutdown()
                app.connectionPool.evictAll()
            }
        }
    }

    @Test fun closeWhileCreatingFirstClientDoesNotStartAnHttpCall() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val transports = AtomicInteger()
        val remote = RemoteTiles("https://127.0.0.1:1/{z}/{x}/{y}.png", once, { emptyMap() }) {
            entered.complete(Unit)
            release.await(5, java.util.concurrent.TimeUnit.SECONDS)
            tileClient {
                transports.incrementAndGet()
                addInterceptor { throw java.io.IOException("unexpected HTTP request") }
            }
        }
        remote.attach()
        try {
            val load = launch { remote.read() }
            withTimeout(5_000) { entered.await() }
            remote.close()
            release.countDown()
            withTimeout(5_000) { load.join() }
            assertTrue(load.isCancelled)
            assertEquals(0, transports.get(), "OkHttp initialized after the source was closed")
        } finally {
            release.countDown()
            remote.close()
        }
    }


    @Test fun disposedSourceReleasesItsHttpWorkers() = runBlocking {
        val workers = java.util.concurrent.ConcurrentHashMap.newKeySet<Thread>()
        val entered = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val remote = RemoteTiles("https://127.0.0.1:1/{z}/{x}/{y}.png", once, { emptyMap() }) {
            tileClient {
                addInterceptor {
                    workers.add(Thread.currentThread())
                    entered.complete(Unit)
                    release.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    throw java.io.IOException("offline")
                }
            }
        }
        remote.attach()
        try {
            val load = launch { remote.read() }
            withTimeout(5_000) { entered.await() }
            remote.close()
            release.countDown()
            withTimeout(5_000) { load.join() }
            assertTrue(load.isCancelled)
            assertTrue(workers.isNotEmpty())
            assertTrue(withTimeoutOrNull(4_000) {
                while (workers.any { it.isAlive }) delay(20)
                true
            } == true, "Map-owned HTTP worker still alive after disposal")
        } finally {
            release.countDown()
            remote.close()
        }
    }

    @Test fun imagesEmptyForbiddenRedirectAndCorruption() = runBlocking {
        Server { n ->
            when (n) {
                1 -> reply()
                2 -> reply(bytes = jpg, chunked = true)
                3 -> reply(204)
                4 -> reply(404)
                5 -> reply(401)
                6 -> reply(403)
                7 -> { responseHeaders.add("Location", "/other"); reply(302) }
                8 -> reply(bytes = "<html>secret</html>".encodeToByteArray())
                9 -> reply(bytes = png.copyOf().apply { this[19] = 1 })
                10 -> reply(bytes = jpg)
                else -> reply(500)
            }
        }.use { server ->
            server.usingSource(TileHttpOptions()) {
                assertContentEquals(png, read())
                assertContentEquals(jpg, read())
                assertNull(read())
                assertNull(read())
                for (status in listOf(401, 403, 302)) {
                    assertFalse(failure(TileErrorKind.HTTP_STATUS, status).retryable)
                }
                repeat(2) { failure(TileErrorKind.INVALID_IMAGE) }
                assertEquals(TileErrorKind.INVALID_IMAGE, assertFailsWith<TileFailure> { load(id, 512) }.kind)
                failure(TileErrorKind.HTTP_STATUS, 500)
                assertEquals(11, server.requests.size)
                assertTrue(server.requests.all { it.path == "/3/5/2.png" })
            }
        }
    }

    @Test fun declaredAndChunkedLimitsStopBeforeEndOfStream() = runBlocking {
        Server { n ->
            when (n) {
                1 -> reply(bytes = png, chunked = true)
                2 -> reply(bytes = png + 0.toByte())
                else -> {
                    sendResponseHeaders(200, 0)
                    responseBody.write(png + 0.toByte())
                    responseBody.flush()
                    Thread.sleep(6000)
                }
            }
        }.use { server ->
            server.usingSource(TileHttpOptions(maxResponseBytes = png.size, timeoutMillis = 2600)) {
                assertContentEquals(png, read())
                repeat(2) { failure(TileErrorKind.RESPONSE_TOO_LARGE) }
                assertEquals(3, server.requests.size)
            }
        }
    }

    @Test fun retriesRefreshAuthAndRespectServerPause() = runBlocking {
        Server { n ->
            when (n) {
                1 -> { responseHeaders.add("Retry-After", "1"); reply(503) }
                2 -> reply(502)
                3 -> reply()
                4 -> { responseHeaders.add("Retry-After", "0"); reply(503) }
                else -> reply()
            }
        }.use { server ->
            val policy = TileHttpOptions(maxRetries = 2)
            server.usingSource(policy) {
                val counter = AtomicInteger()
                configure(policy) { mapOf("Authorization" to "credential-${counter.incrementAndGet()}") }
                assertContentEquals(png, read())
                assertEquals(listOf("credential-1","credential-2","credential-3"), server.requests.map { it.auth })
                assertTrue(server.requests[1].time - server.requests[0].time >= 990_000_000L)
                assertTrue(server.requests[2].time - server.requests[1].time >= 240_000_000L)
                configure(once) { emptyMap() }
                failure(TileErrorKind.HTTP_STATUS, 503)
                assertEquals(4, server.requests.size)
            }
        }
    }

    @Test fun noRetryFor429AndIndependentQuotas() = runBlocking {
        Server { n ->
            if (n == 1) { responseHeaders.add("Retry-After", "invalid"); reply(429) } else reply()
        }.use { server ->
            server.usingSource(TileHttpOptions()) {
                failure(TileErrorKind.HTTP_STATUS, 429)
                assertEquals(1, server.requests.size)
                server.usingSource { assertContentEquals(png, read()) }
                assertContentEquals(png, read())
                assertEquals(3, server.requests.size)
                assertTrue(server.requests.last().time - server.requests.first().time >= 990_000_000L)
            }
        }
    }

    @Test fun excessiveRetryAfterRefusesNextTileWithoutIO() = runBlocking {
        for (code in listOf(429, 503)) {
            Server { responseHeaders.add("Retry-After", "120"); reply(code) }.use { server ->
                server.usingSource(TileHttpOptions()) {
                    withTimeout(5000) {
                        repeat(2) { failure(TileErrorKind.HTTP_STATUS, code) }
                    }
                    assertEquals(1, server.requests.size)
                }
            }
        }
    }

    @Test fun credentialsAndTransportDetailsNeverEscapeInErrors() = runBlocking {
        Server { reply() }.use { server ->
            server.usingSource {
                configure(once) { error("secret") }
                assertFalse(failure(TileErrorKind.PROVIDER).retryable)
            }
            val untrusted = RemoteTiles(server.url, TileHttpOptions(), { emptyMap() }, ::platformClient)
            untrusted.attach()
            try {
                assertFalse(untrusted.failure(TileErrorKind.NETWORK).retryable)
            } finally { untrusted.close() }
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test fun cancellationDuringBodyReadAndReuseOfPermit() = runBlocking {
        val started = CompletableDeferred<Unit>()
        Server { n ->
            if (n == 1) {
                sendResponseHeaders(200, 0)
                responseBody.write(png, 0, 10)
                responseBody.flush()
                started.complete(Unit)
                Thread.sleep(7000)
            } else reply()
        }.use { server ->
            server.usingSource(once.copy(maxConcurrentRequests = 1)) {
                val first = async { read() }
                withTimeout(5000) { started.await() }
                delay(80)
                withTimeout(2500) {
                    first.cancelAndJoin()
                    assertContentEquals(png, read())
                }
                assertTrue(first.isCancelled)
                assertEquals(2, server.requests.size)
            }
        }
    }

    @Test fun droppedBodyAndDelayedHeadersRecover() = runBlocking {
        Server { n ->
            when (n) {
                1 -> {
                    sendResponseHeaders(200, png.size.toLong())
                    responseBody.write(png, 0, 15)
                    responseBody.flush()
                }
                3 -> { Thread.sleep(2000); reply() }
                else -> reply()
            }
        }.use { server ->
            server.usingSource(TileHttpOptions(timeoutMillis = 1200)) {
                assertContentEquals(png, read())
                configure(TileHttpOptions(timeoutMillis = 500)) { emptyMap() }
                assertContentEquals(png, read())
                assertEquals(4, server.requests.size)
            }
        }
    }

    @Test fun parallelRequestsRespectTwoFourAndEight() = runBlocking {
        for (limit in listOf(2, 4, 8)) {
            val release = java.util.concurrent.CountDownLatch(1)
            Server { release.await(6, java.util.concurrent.TimeUnit.SECONDS); reply() }.use { server ->
                server.usingSource(once.copy(maxConcurrentRequests = limit)) {
                    coroutineScope {
                        val tasks = List(12) { async { read() } }
                        try {
                            withTimeout(5000) { while (server.requests.size < limit) delay(5) }
                            delay(100)
                            assertEquals(limit, server.requests.size)
                            configure(once.copy(maxConcurrentRequests = 1)) { emptyMap() }
                        } finally { release.countDown() }
                        tasks.awaitAll().forEach { assertContentEquals(png, it) }
                    }
                    assertEquals(12, server.requests.size)
                    assertEquals(limit, server.peak.get())
                }
            }
        }
    }

    @Test fun ownerCancellationStopsQueueAndRetry() = runBlocking {
        Server { reply(503) }.use { server ->
            server.usingSource(TileHttpOptions(maxConcurrentRequests = 1)) {
                val task = async { read() }
                withTimeout(5000) { while (server.requests.isEmpty()) delay(5) }
                delay(70)
                close()
                assertFailsWith<CancellationException> { task.await() }
                delay(550)
                assertEquals(1, server.requests.size)
            }
        }
    }

    @Test fun timeoutAtHeadersIsClassifiedAndCloseCancelsAllWaiters() = runBlocking {
        Server { reply() }.use { server ->
            server.usingSource {
                configure(once.copy(timeoutMillis = 100)) { awaitCancellation() }
                assertTrue(failure(TileErrorKind.TIMEOUT).retryable)
                val started = CompletableDeferred<Unit>()
                configure(once.copy(maxConcurrentRequests = 1)) { started.complete(Unit); awaitCancellation() }
                val tasks = List(5) { async { read() } }
                started.await()
                close()
                for (task in tasks) assertFailsWith<CancellationException> { task.await() }
                assertTrue(server.requests.isEmpty())
            }
        }
    }
}
