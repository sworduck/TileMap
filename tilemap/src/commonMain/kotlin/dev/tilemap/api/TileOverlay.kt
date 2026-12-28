package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.tilemap.internal.scene.RasterLayers
import dev.tilemap.internal.scene.RasterSpec
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Draws independently loaded image tiles above the base map and below lines and markers.
 * Prepare the source and optional [rememberTileOverlayState] in composition before the map.
 * Import `dev.tilemap.tileOverlay` to call this extension inside [MapScope].
 * Missing images are transparent by default. The base map determines the camera limits.
 * The overlay uses the base map's absolute tile zoom and is blank outside its own zoom range.
 * Each source remains responsible for caching and the app must provide any required attribution.
 *
 * @param P Coordinate type shared with the base map.
 * @param id Stable, non-blank object ID unique in this map. Keep it stable when reordering layers.
 * @param source Tiles in the same space and aligned grid. XYZ sources may differ in zoom range
 *     and pixel density. Change the source ID or revision to replace the images.
 * @param opacity Draw opacity from 0 to 1. Changing it keeps loaded tiles and ongoing requests.
 * @param visible Set to false to release images and cancel requests, just like omitting the layer.
 * @param zIndex Higher values draw above other rasters. Later declarations win ties.
 * @param state Optional handle for progress, failures and reloading just this overlay.
 * @param placeholders Optional painters for this overlay only. The base painters are never inherited.
 * @param onTileError UI-thread notification for this overlay only, with repeated failures coalesced.
 */
fun <P : Any> MapScope<P>.tileOverlay(
    id: String,
    source: TileSource<P>,
    opacity: Float = 1f,
    visible: Boolean = true,
    zIndex: Float = 0f,
    state: TileOverlayState? = null,
    placeholders: TilePlaceholders? = null,
    onTileError: ((TileError) -> Unit)? = null
) {
    val layers = this as? RasterLayers ?: error("Use tileOverlay inside TileMap content")
    layers.addRaster(RasterSpec(id, source, opacity, zIndex, state, placeholders, onTileError), visible)
}

/** Remembers a handle for one visible [tileOverlay]. Its images and errors are transient. */
@Composable
fun rememberTileOverlayState(): TileOverlayState = remember { TileOverlayState() }

/** Observable state of one [tileOverlay]. Use a separate instance for each visible overlay. */
@Stable
class TileOverlayState internal constructor() {
    private var owner by mutableStateOf<OverlayOwner?>(null)

    /** True while this overlay is mounted, including when the camera is outside its zoom range. */
    val isAttached: Boolean get() = owner != null

    /** Current visible tiles. The counts are zero while detached or outside the source range. */
    val loadState: TileLoadState get() = owner?.loadState ?: TileLoadState()

    /** Most recent undismissed failure for this overlay. Cleared on reload or detach. */
    val tileError: TileError? get() = owner?.tileError

    /**
     * Retry failed cells in the current visible overlay once. Call on the UI thread. No-op when detached.
     * Use [loadState] to enable retry when its failed count is positive. Dismissing [tileError]
     * does not remove failures. Loaded, missing and pending tiles are left alone. Cache policies
     * still apply. Use [reloadTiles] to refresh the entire layer.
     *
     * @param predicate Called on the UI thread for each visible failure. Defaults to all failures,
     *     including invalid images. Use `{ it.retryable }` or `{ it.tile == address }` to narrow it.
     */
    fun retryFailedTiles(predicate: (TileError) -> Boolean = { true }) {
        checkUiThread()
        owner?.retry(predicate)
    }

    /**
     * Ask this layer to retry visible failures that match [predicate] on the UI thread.
     * Returns false while detached or unready. True means the command was accepted, even
     * if no address matches. Observe [loadState] for completion. Does not bypass caches.
     */
    fun tryRetryFailedTiles(predicate: (TileError) -> Boolean = { true }): Boolean {
        if (!isAttached) return false
        retryFailedTiles(predicate)
        return true
    }

    /** Retry the visible overlay on the UI thread. Source caches still apply. No-op when detached. */
    fun reloadTiles() {
        checkUiThread()
        owner?.reload()
    }

    /**
     * Request a full layer reload on the UI thread if the overlay is attached.
     * Returns true when accepted, even if the layer currently has no visible cells.
     * Caches still apply. Use [tryRetryFailedTiles] to retry only visible failures.
     */
    fun tryReloadTiles(): Boolean {
        if (!isAttached) return false
        reloadTiles()
        return true
    }

    /** Clear this overlay's current error on the UI thread without reloading. */
    fun dismissTileError() {
        checkUiThread()
        owner?.dismiss()
    }

    private fun checkUiThread() {
        check(!Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)) {
            "Call TileOverlayState methods on the UI thread"
        }
    }

    internal fun attach(layer: OverlayOwner) {
        check(owner == null) { "Use a separate TileOverlayState for each visible overlay" }
        owner = layer
    }

    internal fun detach(layer: OverlayOwner) {
        if (owner === layer) owner = null
    }
}

internal interface OverlayOwner {
    val loadState: TileLoadState
    val tileError: TileError?
    fun retry(predicate: (TileError) -> Boolean)
    fun reload()
    fun dismiss()
}
