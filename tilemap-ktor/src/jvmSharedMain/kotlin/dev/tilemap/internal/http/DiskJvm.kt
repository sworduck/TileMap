package dev.tilemap.internal.http

import dev.tilemap.TileDiskCache
import io.ktor.client.HttpClient
import kotlinx.coroutines.*
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest

/** One OkHttp journal per directory across concurrently mounted maps. */
private object Journals {
    class Lease(val cache: Cache, val key: File, val limit: Long, var refs: Int = 1)
    private val live = mutableMapOf<File,Lease>()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Synchronized fun acquire(config: TileDiskCache, revision: String): Lease {
        val digest = MessageDigest.getInstance("SHA-256").digest(revision.toByteArray())
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
        val dir = File(config.directory, "tilemap-v1-${config.namespace}-$digest").canonicalFile
        return live[dir]?.also {
            require(it.limit == config.maxBytes) { "Share the same disk budget within a namespace" }
            it.refs++
        } ?: Lease(Cache(dir,config.maxBytes), dir, config.maxBytes).also { live[dir] = it }
    }
    @Synchronized fun release(owner: Lease) {
        if (--owner.refs == 0) {
            live.remove(owner.key)
            try { owner.cache.close() } catch (_: java.io.IOException) { }
        }
    }
    fun afterClientClosed(owner: Lease) { cleanup.launch { release(owner) } }
}

internal actual suspend fun clearDisk(config: TileDiskCache, revision: String): Unit = withContext(Dispatchers.IO) {
    val owner = Journals.acquire(config,revision)
    try { owner.cache.evictAll() } finally { Journals.release(owner) }
}

internal actual fun diskClient(config: TileDiskCache, revision: String): HttpClient =
    cachedClient(config,revision) {}

internal fun cachedClient(config: TileDiskCache, revision: String, customize: OkHttpClient.Builder.() -> Unit): HttpClient {
    val owner = Journals.acquire(config,revision)
    try {
        val client = tileClient {
            customize()
            cache(owner.cache)
            addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                // Only successful images and conditional validations should survive a retry.
                if (response.code == 304 || response.code == 200 &&
                    response.header("Content-Type")?.startsWith("image/", ignoreCase = true) != false) response
                else response.newBuilder().header("Cache-Control","no-store").build()
            }
        }
        client.coroutineContext.job.invokeOnCompletion { Journals.afterClientClosed(owner) }
        return client
    } catch (failure: Throwable) {
        Journals.release(owner)
        throw failure
    }
}
