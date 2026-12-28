package dev.tilemap

import androidx.compose.runtime.*
import dev.tilemap.internal.http.*

/**
 * Opt-in HTTP cache for public, non-secret URLs in app-private storage. Use a different
 * namespace per dataset. OkHttp persists response metadata and URLs, including the query.
 * Use one process per directory. Storage is opened on first use.
 *
 * @property directory Application-private parent directory for the cache.
 * @property namespace Dataset name of 1 to 80 ASCII letters, digits, underscores or hyphens.
 * @property maxBytes Positive storage budget in bytes. Defaults to 64 MiB.
 */
data class TileDiskCache(
    val directory: String,
    val namespace: String,
    val maxBytes: Long = 64L * 1024 * 1024
) {
    init {
        require(directory.isNotBlank())
        require(namespace.matches(Regex("[a-zA-Z0-9_-]{1,80}"))) { "Invalid cache namespace" }
        require(maxBytes > 0)
    }
    /** Clear this namespace for the supplied dataset [revision]. In-memory rendered tiles are unaffected. */
    suspend fun clear(revision: String = "1") = clearDisk(this,revision)
}

/**
 * Use a public URL and a non-secret user agent. For authenticated sources use the headers overload.
 *
 * @param template HTTPS XYZ template with a fixed host and `{z}`, `{x}`, `{y}` placeholders.
 * @param diskCache Storage for public tiles. URLs including query strings can be persisted.
 * @param zoomRange Inclusive range of absolute XYZ levels served by the provider.
 * @param tileSize Expected tile edge length in physical pixels.
 * @param revision Dataset version. Change it when the tile contents change.
 * @param http Per-source request limits, deadline and retry policy.
 * @param userAgent Optional public User-Agent value sent with tile requests.
 */
@Composable
fun rememberUrlTileSource(
    template: String,
    diskCache: TileDiskCache,
    zoomRange: IntRange = 0..18,
    tileSize: Int = 256,
    revision: String = "1",
    http: TileHttpOptions = TileHttpOptions(),
    userAgent: String? = null
): TileSource<GeoPoint> {
    val factory = remember(diskCache,revision) { { diskClient(diskCache,revision) } }
    return urlSource(template, zoomRange, tileSize, revision, http, factory) {
            if (userAgent == null) emptyMap() else mapOf("User-Agent" to userAgent)
    }
}
