package dev.tilemap

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import dev.tilemap.internal.http.tileClient
import io.ktor.client.HttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.io.IOException
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

internal val png = checkNotNull(TileId::class.java.getResourceAsStream("/A/0/0/0.png")).use { it.readBytes() }
internal val jpg by lazy {
    ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB), "jpg", it)
    }.toByteArray()
}

internal object TestTls {
    val certificate = HeldCertificate.Builder().commonName("localhost")
        .addSubjectAlternativeName("127.0.0.1").build()
    val server = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    val client = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
}

internal data class Request(val path: String, val auth: String?, val time: Long)

internal class Server(private val respond: HttpExchange.(Int) -> Unit) : AutoCloseable {
    val requests = CopyOnWriteArrayList<Request>()
    val peak = AtomicInteger()
    private val busy = AtomicInteger()
    private val pool = Executors.newCachedThreadPool()
    private val http = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        httpsConfigurator = HttpsConfigurator(TestTls.server.sslContext())
        executor = pool
        createContext("/") { exchange ->
            exchange.use {
                val number = synchronized(requests) {
                    requests.add(Request(it.requestURI.path, it.requestHeaders.getFirst("Authorization"), System.nanoTime()))
                    requests.size
                }
                peak.accumulateAndGet(busy.incrementAndGet(), ::maxOf)
                try {
                    it.respond(number)
                } catch (_: IOException) {
                    // Expected when the client stops reading or cancels a request.
                } catch (_: InterruptedException) {
                    // Server shutdown interrupts handlers simulating a stalled response.
                } finally {
                    busy.decrementAndGet()
                }
            }
        }
        start()
    }
    val url = "https://127.0.0.1:${http.address.port}/{z}/{x}/{y}.png?private=secret"
    fun cached(cache: TileDiskCache, revision: String) =
        dev.tilemap.internal.http.cachedClient(cache,revision) {
            sslSocketFactory(TestTls.client.sslSocketFactory(), TestTls.client.trustManager)
        }
    fun applicationClient() = okhttp3.OkHttpClient.Builder()
        .sslSocketFactory(TestTls.client.sslSocketFactory(), TestTls.client.trustManager)
        .build()

    fun client(): HttpClient = tileClient {
        sslSocketFactory(TestTls.client.sslSocketFactory(), TestTls.client.trustManager)
    }
    override fun close() {
        http.stop(0)
        pool.shutdownNow()
    }
}

internal fun HttpExchange.reply(status: Int = 200, bytes: ByteArray = png, chunked: Boolean = false) {
    sendResponseHeaders(status, if (status != 200) -1L else if (chunked) 0L else bytes.size.toLong())
    if (status == 200) responseBody.use { it.write(bytes) }
}
