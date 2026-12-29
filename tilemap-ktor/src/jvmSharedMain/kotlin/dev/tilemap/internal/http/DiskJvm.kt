package dev.tilemap.internal.http

import dev.tilemap.TileDiskCache
import io.ktor.client.HttpClient
import kotlinx.coroutines.*
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest

// Keep a bounded list only for the lifetime of the shared journal. No URL scans,
// deletion of a potentially newer entry or second network attempt on a failed read.
private class RejectedEntries : DiskRecovery {
    private val pending = LinkedHashSet<String>()

    @Synchronized override fun rejected(url: String) {
        pending.add(url)
        if (pending.size > 256) pending.remove(pending.first())
    }

    @Synchronized override fun accepted(url: String) { pending.remove(url) }
    @Synchronized override fun bypass(url: String) = url in pending
    @Synchronized fun clear() = pending.clear()
}

/** One OkHttp journal per directory across concurrently mounted maps. */
private object Journals {
    class Lease(val cache: Cache, val key: File, val limit: Long, var refs: Int = 1) {
        val recovery = RejectedEntries()
    }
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
    try {
        owner.cache.evictAll()
        owner.recovery.clear()
    } finally { Journals.release(owner) }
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
                // The disk overload accepts only a User-Agent. Strip our local bypass
                // after OkHttp has selected the network so providers never receive it.
                val request = chain.request()
                val upstream = if (request.header("Cache-Control") == "no-cache")
                    request.newBuilder().removeHeader("Cache-Control").build() else request
                val response = chain.proceed(upstream)
                // Only successful images and conditional validations should survive a retry.
                if (response.code == 304 || response.code == 200 &&
                    response.header("Content-Type")?.startsWith("image/", ignoreCase = true) != false) response
                else response.newBuilder().header("Cache-Control","no-store").build()
            }
        }
        client.attributes.put(diskRecoveryKey, owner.recovery)
        client.coroutineContext.job.invokeOnCompletion { Journals.afterClientClosed(owner) }
        return client
    } catch (failure: Throwable) {
        Journals.release(owner)
        throw failure
    }
}
