@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap.internal.http

import dev.tilemap.TileErrorKind
import dev.tilemap.internal.session.TileFailure
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.job
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

internal actual fun platformClient(): HttpClient = tileClient { }

internal fun tileClient(customize: OkHttpClient.Builder.() -> Unit): HttpClient {
    // Each client owns its pool and dispatcher, including during lazy initialization.
    val pool = ConnectionPool()
    // Track earlier responses without keeping retired connections alive.
    val responded = WeakHashMap<Connection, Unit>()
    val owned = Dispatcher().apply { maxRequestsPerHost = Int.MAX_VALUE }
    val client = HttpClient(OkHttp) {
        expectSuccess = false
        followRedirects = false
        engine {
            config {
                // Only 200 carries an image. Close other bodies here, after OkHttp has handled
                // revalidation. It can reuse HTTP/1 for a small body or retire a stalled socket
                // without Ktor streaming an unused error page or losing the HTTP status.
                addInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    if (response.code == 200) response else {
                        response.close()
                        response.newBuilder()
                            .removeHeader("Transfer-Encoding")
                            .header("Content-Length", "0")
                            .body(ByteArray(0).toResponseBody())
                            .build()
                    }
                }
                addNetworkInterceptor(TileCertificatePolicy())
                customize()
                connectionPool(pool)
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(false)
                dispatcher(owned)
                // One deadline in common code. Avoid a shorter implicit 10s timeout on custom policies.
                connectTimeout(0, TimeUnit.MILLISECONDS)
                readTimeout(0, TimeUnit.MILLISECONDS)
                addNetworkInterceptor { chain ->
                    val http1 = chain.connection()?.takeIf {
                        it.protocol() == Protocol.HTTP_1_1 || it.protocol() == Protocol.HTTP_1_0
                    }
                    val response = try {
                        chain.proceed(chain.request())
                    } catch (failure: IOException) {
                        // GET may acquire a pooled socket after the server retired every idle
                        // socket together. Do not spend the next allowed attempt on its peers.
                        // Only discard idle sockets on a reused HTTP/1 transport failure before
                        // headers. RemoteTiles still owns the attempt budget and cancellation.
                        if (http1 != null && !chain.call().isCanceled() &&
                            failure !is InterruptedIOException && failure !is SSLException &&
                            synchronized(responded) { responded.remove(http1) != null }
                        ) {
                            pool.evictAll()
                        }
                        throw failure
                    }
                    if (http1 != null) synchronized(responded) { responded[http1] = Unit }
                    val value = response.header("Retry-After")
                    // OkHttp independently repeats a 503 with Retry-After: 0 even with retries disabled.
                    if (response.code == 503 && value != null && value.all { it in '0'..'9' }) {
                        when (value.toIntOrNull()) {
                            0 -> response.newBuilder().removeHeader("Retry-After").build()
                            null -> response.newBuilder().header("Retry-After", Int.MAX_VALUE.toString()).build()
                            else -> response
                        }
                    } else response
                }
            }
        }
    }
    client.coroutineContext.job.invokeOnCompletion { owned.executorService.shutdown() }
    return client
}

internal actual fun validHttpsTemplate(expanded: String): Boolean = try {
    val parsed = URI(expanded)
    parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank() &&
        parsed.rawUserInfo == null && parsed.rawFragment == null && !parsed.rawAuthority.endsWith(':') &&
        (parsed.port == -1 || parsed.port in 1..65535)
} catch (_: java.net.URISyntaxException) {
    false
}

internal actual fun httpDateDelay(value: String): Long? {
    val parser = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT")
        isLenient = false
    }
    val pos = ParsePosition(0)
    val date = parser.parse(value, pos) ?: return null
    if (pos.index != value.length) return null
    return (date.time - System.currentTimeMillis()).coerceAtLeast(0L)
}

internal actual fun transportFailure(error: Exception): TileFailure = when (error) {
    is SocketTimeoutException -> TileFailure(TileErrorKind.TIMEOUT, retryable = true)
    is SSLException -> TileFailure(TileErrorKind.NETWORK)
    is IOException -> TileFailure(TileErrorKind.NETWORK, retryable = true)
    else -> TileFailure(TileErrorKind.PROVIDER)
}
