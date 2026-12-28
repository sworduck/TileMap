package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * The caller must partition sourceId or revision by content and access scope, never by a secret.
 *
 * @property sourceId Source identity partitioned by access scope.
 * @property revision Content version for cache invalidation.
 * @property spaceId Coordinate reference identifier.
 * @property grid Grid defining the tile address.
 * @property tile Absolute address within that grid.
 */
data class TileCacheKey(
    val sourceId: String, val revision: String, val spaceId: String, val grid: TileGrid, val tile: TileId
)

/** Concurrent calls are allowed. Implementations own expiration and eviction. Treat byte arrays as immutable. */
interface TileCache {
    /** Return immutable bytes for [key] or null. Use [onTileDecodeFailure] for conditional eviction. */
    suspend fun get(key: TileCacheKey): ByteArray?
    /** Store immutable [bytes] for [key]. Track this exact write if implementing decode recovery. */
    suspend fun put(key: TileCacheKey, bytes: ByteArray)
}

/**
 * Register [discard] from a custom cache read or write for these exact [bytes].
 * Only matching bytes rejected by [withImageLimits] or the decoder trigger this callback. Check your
 * entry's generation before removing it so a stale rejection cannot erase a newer write.
 * Capture only the key and generation, never a screen. Outside a map request or [withImageLimits] this is a no-op.
 */
suspend fun onTileDecodeFailure(bytes: ByteArray, discard: suspend () -> Unit) {
    currentCoroutineContext()[TileCacheRead]?.record(bytes, discard)
}

/** How [cached] consults a cache. A policy change affects subsequent requests. */
enum class TileCachePolicy {
    /** Use fresh entries and store successful misses. */
    ReadWrite,
    /** Never call the wrapped loader. */
    CacheOnly,
    /** Skip lookup and replace a cached entry on a successful load. */
    Refresh,
    /** Bypass this cache in both directions. */
    Disabled
}

/**
 * Bounded LRU of encoded bytes. Age is measured from insertion, not the last read.
 *
 * @param maxBytes Positive capacity in encoded bytes.
 * @param ttl Positive maximum age from insertion.
 */
class TileMemoryCache(
    private val maxBytes: Int = 8 * 1024 * 1024,
    private val ttl: Duration = 10.minutes
) : TileCache {
    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(ttl.isPositive()) { "ttl must be positive" }
    }
    private class Entry(val data: ByteArray, val created: TimeSource.Monotonic.ValueTimeMark)
    private val mutex = Mutex()
    private val items = linkedMapOf<TileCacheKey, Entry>()
    private var size = 0

    /** Read [key] and promote a hit. Returns null for expired or missing entries. */
    override suspend fun get(key: TileCacheKey): ByteArray? = mutex.withLock {
        val entry = items.remove(key) ?: return@withLock null
        if (entry.created.elapsedNow() >= ttl) {
            size -= entry.data.size
            return@withLock null
        }
        items[key] = entry
        track(key, entry)
        entry.data
    }

    /** Store immutable [bytes] under [key]. Empty or oversized data removes the previous entry. */
    override suspend fun put(key: TileCacheKey, bytes: ByteArray) {
        mutex.withLock {
            size -= items.remove(key)?.data?.size ?: 0
            if (bytes.isEmpty() || bytes.size > maxBytes) return@withLock
            val iterator = items.values.iterator()
            while (size > maxBytes - bytes.size) {
                size -= iterator.next().data.size
                iterator.remove()
            }
            val entry = Entry(bytes, TimeSource.Monotonic.markNow())
            items[key] = entry
            track(key, entry)
            size += bytes.size
        }
    }

    // The entry object is a generation token even when put() reuses an immutable ByteArray.
    private suspend fun track(key: TileCacheKey, entry: Entry) {
        onTileDecodeFailure(entry.data) {
            mutex.withLock {
                if (items[key] === entry) {
                    items.remove(key)
                    size -= entry.data.size
                }
            }
        }
    }

    /** Evict all encoded tiles from this cache. Visible images remain on the map. */
    suspend fun clear() = mutex.withLock {
        items.clear()
        size = 0
    }
}

/**
 * Keep this at the desired owner level. For multiple screens, share a cache above navigation.
 *
 * @param maxBytes Encoded byte budget. Changing it starts an empty cache.
 * @param ttl Maximum age from insertion. Changing it starts an empty cache.
 */
@Composable
fun rememberTileMemoryCache(
    maxBytes: Int = 8 * 1024 * 1024,
    ttl: Duration = 10.minutes
): TileMemoryCache = remember(maxBytes, ttl) { TileMemoryCache(maxBytes, ttl) }

/**
 * Decorate any tile source. Missing, failed and empty loads are never inserted.
 * If TileMap cannot decode the returned bytes, [TileMemoryCache] discards just that entry.
 * Custom caches own eviction. Direct calls to [TileSource.load] do not decode or validate images.
 * Keep the same cache for the intended lifetime. Switching policies affects subsequent loads.
 * To re-read the visible area, call state.reloadTiles() after the new policy is applied.
 *
 * @param cache Cache shared by the intended consumers.
 * @param policy Read, refresh, cache-only or bypass mode.
 */
fun <P : Any> TileSource<P>.cached(
    cache: TileCache,
    policy: TileCachePolicy = TileCachePolicy.ReadWrite
): TileSource<P> {
    if (policy == TileCachePolicy.Disabled) return this
    return intercept { tile, next ->
        val key = TileCacheKey(id, revision, space.id, space.grid, tile)
        if (policy != TileCachePolicy.Refresh) {
            val cached = cache.get(key)
            if (cached != null && cached.isNotEmpty()) return@intercept cached
            if (policy == TileCachePolicy.CacheOnly) return@intercept null
        }
        val bytes = next(tile)
        if (bytes != null && bytes.isNotEmpty()) cache.put(key, bytes)
        bytes
    }
}
