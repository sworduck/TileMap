@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap.internal.http

import dev.tilemap.*
import dev.tilemap.internal.session.TileFailure
import io.ktor.client.HttpClient
import io.ktor.util.AttributeKey
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.random.Random
import kotlin.time.TimeSource

// Only disk-backed clients install this hook. A failed decode must not trigger a new
// request by itself. The next caller may explicitly retry the rejected URL.
internal val diskRecoveryKey = AttributeKey<DiskRecovery>("TileMap.DiskRecovery")

internal interface DiskRecovery {
    fun rejected(url: String)
    fun accepted(url: String)
    fun bypass(url: String): Boolean
}

private typealias HeadersForTile = suspend (TileId) -> Map<String, String>
private data class Settings(val options: TileHttpOptions, val headers: HeadersForTile)
private data class Reply(val bytes: ByteArray?)
private data class Pause(val status: Int, val start: TimeSource.Monotonic.ValueTimeMark, val millis: Long) {
    fun remaining() = millis - start.elapsedNow().inWholeMilliseconds
}

private fun String.expand(tile: TileId) = replace("{z}", tile.z.toString())
    .replace("{x}", tile.x.toString()).replace("{y}", tile.y.toString())

internal fun matchesTemplate(template: String): Boolean {
    val authority = template.substringAfter("://").substringBefore('/').substringBefore('?')
    return '{' !in authority && listOf("{z}", "{x}", "{y}").all { it in template } &&
        validHttpsTemplate(template.expand(TileId(0, 0, 0)))
}

internal fun validateTemplate(template: String) {
    require(matchesTemplate(template)) {
        "Expected an absolute HTTPS tile template with one fixed host and {z}, {x}, {y} in the path or query"
    }
}

internal fun retryAfter(value: String?): Long? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (text.all { it in '0'..'9' }) {
        val seconds = text.toLongOrNull() ?: return Long.MAX_VALUE
        return if (seconds > Long.MAX_VALUE / 1000) Long.MAX_VALUE else seconds * 1000
    }
    return httpDateDelay(text)
}

/** One fixed origin per owner. Resizing the limit keeps the existing requests in the count. */
private class Gate(initial: Int) {
    private data class State(val limit: Int, val busy: Int = 0, val pause: Pause? = null)
    private val state = MutableStateFlow(State(initial))

    fun resize(limit: Int) = state.update { it.copy(limit = limit) }

    fun pause(status: Int, millis: Long) {
        if (millis <= 0) return
        val next = Pause(status, TimeSource.Monotonic.markNow(), millis)
        state.update { if ((it.pause?.remaining() ?: 0) < millis) it.copy(pause = next) else it }
    }

    fun rejectLongPause(budget: Long) {
        val pause = state.value.pause ?: return
        if (pause.remaining() > budget) throw TileFailure(TileErrorKind.HTTP_STATUS, pause.status, retryable = true)
    }

    suspend fun acquire(budget: Long) {
        val start = TimeSource.Monotonic.markNow()
        while (true) {
            currentCoroutineContext().ensureActive()
            val s = state.value
            val wait = s.pause?.remaining() ?: 0L
            when {
                wait > 0 -> {
                    if (wait > budget - start.elapsedNow().inWholeMilliseconds) {
                        throw TileFailure(TileErrorKind.HTTP_STATUS, s.pause?.status, retryable = true)
                    }
                    delay(wait)
                }
                s.busy >= s.limit -> state.first { it.busy < it.limit || it.pause != s.pause }
                state.compareAndSet(s, s.copy(busy = s.busy + 1)) -> return
            }
        }
    }

    fun release() = state.update { it.copy(busy = it.busy - 1) }
}

internal class RemoteTiles(
    private val template: String,
    options: TileHttpOptions,
    headers: HeadersForTile,
    createClient: () -> HttpClient
) {
    init { validateTemplate(template) }

    private val lifetime = Job()
    private val attached = MutableStateFlow(false)
    private val settings = MutableStateFlow(Settings(options, headers))
    private val gate = Gate(options.maxConcurrentRequests)
    private fun ownedClient(factory: () -> HttpClient) = lazy {
        factory().also { opened -> lifetime.invokeOnCompletion { opened.close() } }
    }
    private val pooled by ownedClient(createClient)
    private val nonPersistent by ownedClient(createClient)
    private val closeConnections = MutableStateFlow(false)

    fun attach() { attached.value = true }
    fun close() { lifetime.cancel() }

    fun configure(options: TileHttpOptions, headers: HeadersForTile) {
        gate.resize(options.maxConcurrentRequests)
        settings.value = Settings(options, headers)
    }

    suspend fun load(tile: TileId, side: Int): ByteArray? = withContext(Dispatchers.IO) {
        check(attached.value) { "Use the URL source after composition has committed" }
        val request = coroutineContext.job
        val handle = lifetime.invokeOnCompletion { request.cancel() }
        try {
            ensureActive()
            fetch(tile, side, settings.value.options)
        } finally {
            handle.dispose()
        }
    }

    private suspend fun fetch(tile: TileId, side: Int, policy: TileHttpOptions): ByteArray? {
        var retries = 0
        while (true) {
            gate.acquire(policy.timeoutMillis)
            val failure = try {
                val result = withTimeoutOrNull(policy.timeoutMillis) { attempt(tile, side, policy) }
                if (result != null) return result.bytes
                TileFailure(TileErrorKind.TIMEOUT, retryable = true)
            } catch (cancel: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (cancel !is TimeoutCancellationException) throw cancel
                TileFailure(TileErrorKind.TIMEOUT, retryable = true)
            } catch (failure: TileFailure) {
                failure
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                transportFailure(error)
            } finally {
                gate.release()
            }
            currentCoroutineContext().ensureActive()
            if (!failure.retryable || failure.status == 429 || retries >= policy.maxRetries) throw failure
            gate.rejectLongPause(policy.timeoutMillis)
            retries++
            delay(Random.nextLong(250L, 501L))
        }
    }

    private suspend fun attempt(tile: TileId, side: Int, policy: TileHttpOptions): Reply {
        val values = try {
            settings.value.headers(tile)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw TileFailure(TileErrorKind.PROVIDER)
        }
        currentCoroutineContext().ensureActive()
        // One fixed origin per source. A new pool avoids the already retired connection.
        // Other in-flight loads keep their client until the source is disposed.
        val close = closeConnections.value
        val client = if (close) nonPersistent else pooled
        val url = template.expand(tile)
        val recovery = client.attributes.getOrNull(diskRecoveryKey)
        val bypass = recovery?.bypass(url) == true
        return client.prepareGet(url) {
            for ((name, value) in values) headers.append(name, value)
            if (close) headers[HttpHeaders.Connection] = "close"
            if (bypass) headers[HttpHeaders.CacheControl] = "no-cache"
        }.execute { response ->
            currentCoroutineContext().ensureActive()
            if (!close && response.version == HttpProtocolVersion.HTTP_1_0 && !response.canPersistHttp10()) {
                closeConnections.value = true
            }
            val code = response.status.value
            when (code) {
                200 -> {
                    val bytes = try {
                        response.tileBytes(policy.maxResponseBytes, side)
                    } catch (failure: TileFailure) {
                        if (failure.kind == TileErrorKind.INVALID_IMAGE) recovery?.rejected(url)
                        throw failure
                    }
                    if (recovery != null) {
                        if (bypass) recovery.accepted(url)
                        onTileDecodeFailure(bytes) { recovery.rejected(url) }
                    }
                    Reply(bytes)
                }
                204, 404 -> Reply(null)
                else -> {
                    val wait = if (code == 429 || code in 502..504) {
                        retryAfter(response.headers[HttpHeaders.RetryAfter]) ?: if (code == 429) 1000L else 0L
                    } else 0L
                    gate.pause(code, wait)
                    throw TileFailure(TileErrorKind.HTTP_STATUS, code,
                        retryable = code == 429 || code in 502..504)
                }
            }
        }
    }
}

// RFC 9112 §9.3. HTTP/1.0 requires explicit opt-in, and close takes precedence.
private fun HttpResponse.canPersistHttp10(): Boolean {
    var keepAlive = false
    for (line in headers.getAll(HttpHeaders.Connection).orEmpty()) {
        for (token in line.split(',')) {
            when (token.trim().lowercase()) {
                "close" -> return false
                "keep-alive" -> keepAlive = true
            }
        }
    }
    return keepAlive
}

private suspend fun HttpResponse.tileBytes(limit: Int, side: Int): ByteArray {
    val declared = contentLength()
    if (declared != null && declared > limit) throw TileFailure(TileErrorKind.RESPONSE_TOO_LARGE)
    val stream = bodyAsChannel()
    val bytes = Buffer()
    val scratch = ByteArray(minOf(8192, limit))
    while (true) {
        currentCoroutineContext().ensureActive()
        val allowed = minOf(scratch.size.toLong(), limit.toLong() - bytes.size + 1).toInt()
        val count = stream.readAvailable(scratch, 0, allowed)
        if (count == -1) break
        if (bytes.size + count > limit) throw TileFailure(TileErrorKind.RESPONSE_TOO_LARGE)
        bytes.write(scratch, 0, count)
    }
    stream.closedCause?.let { throw it }
    if (declared != null && declared != bytes.size) throw TileFailure(TileErrorKind.NETWORK, retryable = true)
    return bytes.readByteArray().also {
        if (!it.isTileImage(side)) throw TileFailure(TileErrorKind.INVALID_IMAGE)
    }
}
