package com.cottoloed.tesmcomposemap

import dev.tilemap.TileId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val OSM_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
internal const val MAX_CALLS = 64
private const val WEEK = 7L * 24 * 60 * 60 * 1000

internal data class Traffic(
    val attempts: Int = 0, val hits: Int = 0, val bytes: Long = 0,
    val paused: Boolean = false, val cacheFailed: Boolean = false,
    val busy: Boolean = false, val blocked: Int = 0, val empty: Int = 0,
    val cancelled: Int = 0, val failures: Int = 0, val repeated: Int = 0
)

// One instance per explicit connection. No polling, prefetch loop or automatic retry.
internal class RequestBudget(
    private val osmCache: File?,
    private val limit: Int = MAX_CALLS,
    private val spacingMs: Long = 500
) {
    private val gate = Mutex()
    private val progress = MutableStateFlow(Traffic())
    val traffic = progress.asStateFlow()
    private var previousNs: Long? = null
    private var cleaned = false
    @Volatile private var stopped = false

    // Diagnostic for the first provider lookup, including a disk hit. Never exported.
    @Volatile var firstLookup: TileId? = null
        private set
    private val requested = mutableSetOf<TileId>()
    private val frozen = MutableStateFlow(false)
    val cacheOnly = frozen.asStateFlow()

    // Linearize the switch with admission, without waiting on the UI thread for HTTP or disk.
    @Synchronized fun freeze() { frozen.value = true }
    @Synchronized fun stop() { stopped = true }

    private fun blocked(): Boolean {
        val t = progress.value
        if (stopped || frozen.value || t.paused || t.attempts >= limit) {
            progress.value = t.copy(blocked = t.blocked + 1)
            return true
        }
        return false
    }

    @Synchronized private fun admit(id: TileId): Boolean {
        if (blocked()) return false
        val t = progress.value
        previousNs = System.nanoTime()
        progress.value = t.copy(
            attempts = t.attempts + 1, busy = true,
            repeated = t.repeated + if (requested.add(id)) 0 else 1
        )
        return true
    }

    suspend fun resume() = gate.withLock {
        if (!stopped && !frozen.value && progress.value.attempts < limit) {
            progress.value = progress.value.copy(paused = false)
        }
    }

    suspend fun load(id: TileId, next: suspend (TileId) -> ByteArray?): ByteArray? =
        withContext(Dispatchers.IO) {
            gate.withLock {
                if (stopped) return@withLock null
                if (firstLookup == null) firstLookup = id
                if (!cleaned && osmCache != null) {
                    cleaned = true
                    val cutoff = System.currentTimeMillis() - WEEK
                    osmCache.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
                }
                val file = osmCache?.let { File(it, "${id.z}-${id.x}-${id.y}.png") }
                if (file != null && file.isFile && System.currentTimeMillis() - file.lastModified() in 0 until WEEK) {
                    val cached = try { file.readBytes() } catch (_: IOException) { null }
                    if (cached != null && cached.isNotEmpty()) {
                        progress.value = progress.value.copy(hits = progress.value.hits + 1)
                        return@withLock cached
                    }
                }
                if (blocked()) return@withLock null
                previousNs?.let { stamp ->
                    val wait = spacingMs - (System.nanoTime() - stamp) / 1_000_000
                    if (wait > 0) delay(wait)
                }
                currentCoroutineContext().ensureActive()
                if (!admit(id)) return@withLock null
                try {
                    val bytes = next(id)
                    if (bytes == null) {
                        progress.value = progress.value.copy(empty = progress.value.empty + 1)
                        return@withLock null
                    }
                    progress.value = progress.value.copy(bytes = progress.value.bytes + bytes.size)
                    if (file != null) store(file, bytes)
                    bytes
                } catch (cancel: CancellationException) {
                    progress.value = progress.value.copy(cancelled = progress.value.cancelled + 1)
                    throw cancel
                } catch (failure: Exception) {
                    progress.value = progress.value.copy(paused = true, failures = progress.value.failures + 1)
                    throw failure
                } finally {
                    progress.value = progress.value.copy(busy = false)
                }
            }
        }

    private fun store(file: File, bytes: ByteArray) {
        val dir = checkNotNull(file.parentFile)
        try {
            dir.mkdirs()
            val tmp = File.createTempFile("tile", ".part", dir)
            try {
                tmp.writeBytes(bytes)
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
        } catch (_: IOException) {
            // Stop consuming the public service if the cache cannot be used.
            stopped = true
            progress.value = progress.value.copy(cacheFailed = true)
            throw IOException("Tile cache unavailable")
        }
    }
}
