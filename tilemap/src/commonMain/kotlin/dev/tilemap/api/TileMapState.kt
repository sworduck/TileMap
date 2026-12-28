package dev.tilemap

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.camera.Geometry
import dev.tilemap.internal.camera.SavedCamera
import dev.tilemap.internal.session.MapSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Remembers a saveable camera for one map. Initial values are read once. A saved
 * camera is restored once its coordinate space is known. To update a visible map,
 * call [TileMapState.moveTo] or [TileMapState.animateTo] after [TileMapState.isReady].
 *
 * @param P Coordinate type of the tile source.
 * @param center Initial center in source coordinates.
 * @param zoom Initial display zoom. Fractional values are supported and clamped to the map limits.
 */
@Composable
fun <P : Any> rememberTileMapState(center: P, zoom: Double): TileMapState<P> =
    rememberCamera(center, zoom, false)

/**
 * Remember a geographic overview without choosing an initial center or zoom.
 * Use with a Web Mercator map, including the URL and OSM shortcuts. The first layout
 * fits the available area within the source limits. Restored camera values take priority.
 * Use a separate state per visible map and a new composition key for a different user.
 */
@Composable
fun rememberTileMapState(): TileMapState<GeoPoint> =
    rememberCamera(GeoPoint(0.0, 0.0), 0.0, overview = true)

/**
 * Remember the same overview as a map with no explicit state, including local image plans.
 * Replacing tiles in the same coordinate space keeps the camera. Changing the space ID
 * creates a new state. Use a new composition key when switching accounts or documents.
 *
 * @param P Coordinate type inferred from the source.
 * @param tileSource Supplies the coordinate space and initial grid. No tiles are requested here.
 */
@Composable
fun <P : Any> rememberTileMapState(tileSource: TileSource<P>): TileMapState<P> {
    val space = tileSource.space
    return key(space.id) {
        val center = remember(space) { space.unproject(UnitPoint(0.5, 0.5)) }
        rememberCamera(center, space.grid.zoomRange.first.toDouble(), overview = true)
    }
}

/**
 * Remember a camera with an explicit saved-state policy.
 *
 * @param center Initial position in source coordinates.
 * @param zoom Initial display zoom.
 * @param saveCamera When false, keep the camera only during this composition. Never register
 *     its center or zoom with the saved-state registry or read a restored camera. Switching
 *     this option starts a new camera. Recreate the screen on an account change as well.
 */
@Composable
fun <P : Any> rememberTileMapState(center: P, zoom: Double, saveCamera: Boolean): TileMapState<P> =
    if (saveCamera) rememberTileMapState(center, zoom)
    else remember { TileMapState(center, zoom) }

/**
 * Remember a geographic overview with optional state restoration.
 *
 * @param saveCamera False keeps the center and zoom out of saved state. Switching the
 *     option resets the camera. It does not change tile caches or location permissions.
 */
@Composable
fun rememberTileMapState(saveCamera: Boolean): TileMapState<GeoPoint> =
    if (saveCamera) rememberTileMapState()
    else remember { TileMapState(GeoPoint(0.0, 0.0), 0.0, overview = true) }

/**
 * Remember an overview for [tileSource], including local image plans.
 *
 * @param tileSource Source defining the coordinate space and initial grid.
 * @param saveCamera False keeps this camera in memory only for the current composition.
 *     A new coordinate space ID or a change of this option starts a new camera.
 */
@Composable
fun <P : Any> rememberTileMapState(tileSource: TileSource<P>, saveCamera: Boolean): TileMapState<P> {
    if (saveCamera) return rememberTileMapState(tileSource)
    val space = tileSource.space
    return remember(space.id) {
        TileMapState(space.unproject(UnitPoint(0.5, 0.5)), space.grid.zoomRange.first.toDouble(), overview = true)
    }
}

@Composable
internal fun <P : Any> rememberCamera(center: P, zoom: Double, overview: Boolean): TileMapState<P> =
    rememberSaveable(saver = listSaver<TileMapState<P>, Any>(
        save = { it.saved?.encode().orEmpty() },
        restore = { values ->
            SavedCamera.decode(values)?.let { TileMapState(center, zoom, overview, it) }
        }
    )) { TileMapState(center, zoom, overview) }

/**
 * Own a separate state for each visible map. Check [isReady] before positioning or reloading.
 * Use [isViewportSettled] for camera stability and [loadState] for tile completion.
 * A newer command or gesture cancels an animated command with CancellationException.
 */
class TileMapState<P : Any> internal constructor(
    internal val initialCenter: P,
    internal val initialZoom: Double,
    internal val overview: Boolean = false,
    saved: SavedCamera? = null
) {
    init { require(initialZoom.isFinite()) { "Zoom must be finite" } }

    private var owner by mutableStateOf<MapSession<P>?>(null)
    /** Observable in Compose or snapshotFlow. The last published render list, before fade-in. */
    val loadState: TileLoadState get() = if (isReady) owner?.adapter?.loadState ?: TileLoadState()
        else TileLoadState()
    /**
     * Observable preview between release and single-tap confirmation. Null during navigation,
     * after cancellation and for actions that fire immediately. Never saved with the camera.
     * Use [TileTap.lineId] to highlight a pending road. Commit changes in the click handler.
     */
    var pendingTap: TileTap<P>? by mutableStateOf(null)
        private set

    /** ID of the circle or polygon awaiting tap confirmation. Null for lines and background. */
    var pendingShapeId: String? by mutableStateOf(null)
        private set

    internal fun preview(session: MapSession<P>, value: TileTap<P>?, shapeId: String? = null) {
        if (owner === session) {
            pendingTap = value
            pendingShapeId = shapeId
        }
    }

    private var spaceId: String? = null
    internal var saved = saved
        private set

    private data class View<P : Any>(
        val space: MapSpace<P>, val geometry: Geometry, val viewport: MapViewport<P>
    )
    private var view by mutableStateOf<View<P>?>(null)
    private var lastCenter by mutableStateOf(initialCenter)
    private var lastZoom by mutableDoubleStateOf(initialZoom)
    /**
     * Most recent tile failure for this layer, observable in composition. A different tile loading
     * successfully does not hide it. Cleared on full reload, replacement, detach, dismissal or
     * a non-error result (including a normal miss) for that tile. [retryFailedTiles] selects
     * visible errors independently of this message. Not persisted with the camera.
     * Use onTileError for individual notifications. This value is not a connectivity indicator.
     */
    var tileError: TileError? by mutableStateOf(null)
        private set

    /** Hide the current failure without triggering a load. Call on the UI thread. */
    fun dismissTileError() {
        check(!Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)) {
            "Call dismissTileError() on the UI thread"
        }
        owner?.dismissError(tileError ?: return)
        tileError = null
    }

    internal fun publishError(session: MapSession<P>, value: TileError?) {
        if (owner === session) tileError = value
    }

    internal var gestureSerial by mutableLongStateOf(0)
        private set
    internal fun userGesture() { gestureSerial++ }

    /**
     * Most recent camera center, or the initial value before the first viewport.
     */
    val center: P get() = lastCenter
    /**
     * Current display zoom, including fractional levels.
     */
    val zoom: Double get() = lastZoom
    /** Active coordinate system, or null before layout and while detached. */
    val currentSpace: MapSpace<P>? get() = view?.space

    /**
     * Full drawing surface in normalized projection coordinates, clipped to the map.
     * Includes the area behind content padding. Returns null without a usable viewport.
     *
     * @param margin Extra distance beyond each edge, in dp. Must be finite and non-negative.
     */
    fun projectedCanvasBounds(margin: Dp = 0.dp): MapBounds<UnitPoint>? {
        require(margin.value.isFinite() && margin.value >= 0f)
        val g = view?.geometry ?: return null
        val extra = margin.value.toDouble() * g.frame.insets.density
        val dx = (g.frame.size.width / 2.0 + extra) / g.sx
        val dy = (g.frame.size.height / 2.0 + extra) / g.sy
        return MapBounds(
            UnitPoint((g.position.x - dx).coerceIn(0.0, 1.0), (g.position.y - dy).coerceIn(0.0, 1.0)),
            UnitPoint((g.position.x + dx).coerceIn(0.0, 1.0), (g.position.y + dy).coerceIn(0.0, 1.0))
        )
    }
    internal val geometry: Geometry? get() = view?.geometry
    /**
     * Current camera and visible bounds. Null while the map has no usable viewport.
     */
    val viewport: MapViewport<P>? get() = view?.viewport
    /**
     * Visible area in map coordinates after padding and clipping.
     */
    val visibleBounds: MapBounds<P>? get() = viewport?.bounds
    private val ready = derivedStateOf { view != null }
    /**
     * True when the map has a usable viewport and accepts camera and reload commands.
     */
    val isReady: Boolean get() = ready.value
    /**
     * True after the idle delay. Check [loadState] separately for tile progress.
     */
    var isViewportSettled by mutableStateOf(false)
        private set

    /**
     * Projects a map point into local physical pixels, including the padded area.
     *
     * @param point Position in source coordinates.
     * @return The projected offset, or null when the viewport is unavailable.
     */
    fun pointToScreen(point: P): Offset? = view?.let { it.geometry.project(it.space.project(point)) }
    /**
     * Converts a local screen offset into a map coordinate.
     *
     * @param offset Physical pixels from the top left of the map container.
     * @return The map point, or null when the position cannot be projected.
     */
    fun screenToPoint(offset: Offset): P? = view?.let { it.geometry.unproject(offset)?.let(it.space::unproject) }

    private fun session(): MapSession<P> {
        check(isReady) { "Wait for TileMapState.isReady before issuing a camera command or requesting tiles" }
        return checkNotNull(owner)
    }

    /**
     * Moves the camera immediately once [isReady] is true.
     *
     * @param center Target center in map coordinates.
     * @param zoom Desired display zoom. Omit to retain the current zoom.
     */
    suspend fun moveTo(center: P, zoom: Double = this.zoom): Unit = withContext(Dispatchers.Main.immediate) {
        session().camera.move(center, zoom, animated = false)
    }
    /**
     * Animates the camera to a target after [isReady]. In a tap callback, launch this suspend
     * function in a scope obtained from `rememberCoroutineScope()` before the map.
     * A gesture or a newer command can cancel the animation.
     *
     * @param center Target center in map coordinates.
     * @param zoom Desired display zoom. Omit to retain the current zoom.
     */
    suspend fun animateTo(center: P, zoom: Double = this.zoom): Unit = withContext(Dispatchers.Main.immediate) {
        session().camera.move(center, zoom, animated = true)
    }
    /**
     * Zooms in by [TileMapBehavior.zoomStep] within the display limits.
     */
    suspend fun zoomIn(): Unit = withContext(Dispatchers.Main.immediate) { session().camera.step(1) }
    /**
     * Zooms out by [TileMapBehavior.zoomStep] within the display limits.
     */
    suspend fun zoomOut(): Unit = withContext(Dispatchers.Main.immediate) { session().camera.step(-1) }
    /**
     * Moves the camera to show a region within the available viewport. For a route, call
     * [routeBounds] on [currentSpace] once [isReady] is true. Use a coroutine keyed by the
     * route and projection rather than the moving viewport.
     *
     * @param bounds Opposite corners in the source coordinate space.
     * @param padding Additional space in dp on each side inside the map content padding.
     *     Leave positive width and height after applying both insets.
     */
    suspend fun fitBounds(bounds: MapBounds<P>, padding: Dp = 0.dp): Unit = withContext(Dispatchers.Main.immediate) {
        session().camera.fit(bounds, padding)
    }
    /**
     * Stops the current camera animation if the map is ready.
     */
    suspend fun stop(): Unit = withContext(Dispatchers.Main.immediate) {
        if (isReady) session().camera.stop()
    }

    /**
     * Retry failed cells in the current visible base layer once. Call on the UI thread when [isReady] is true.
     * Use [loadState] to enable retry when its failed count is positive. Dismissing [tileError]
     * does not remove failures. Loaded, missing and pending tiles are left alone. Cache policies
     * still apply. Use [reloadTiles] to refresh the entire layer.
     *
     * @param predicate Called on the UI thread for each visible failure. Defaults to all failures,
     *     including invalid images. Use `{ it.retryable }` or `{ it.tile == address }` to narrow it.
     */
    fun retryFailedTiles(predicate: (TileError) -> Boolean = { true }) {
        check(!Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)) {
            "Call retryFailedTiles() on the UI thread"
        }
        session().adapter.retryFailedTiles(predicate)
    }

    /**
     * Ask this layer to retry visible failures that match [predicate] on the UI thread.
     * Returns false while detached or unready. True means the command was accepted, even
     * if no address matches. Observe [loadState] for completion. Does not bypass caches.
     */
    fun tryRetryFailedTiles(predicate: (TileError) -> Boolean = { true }): Boolean {
        if (!isReady) return false
        retryFailedTiles(predicate)
        return true
    }

    /**
     * Reloads the current layer and clears its last error. Call on the UI thread when [isReady]
     * is true. Source caches may serve the new requests.
     */
    fun reloadTiles() {
        check(!Dispatchers.Main.immediate.isDispatchNeeded(EmptyCoroutineContext)) {
            "Call reloadTiles() on the UI thread"
        }
        session().reload()
    }

    /**
     * Request a full layer reload on the UI thread if the map is ready.
     * Returns true when accepted, even if the layer currently has no visible cells.
     * Caches still apply. Use [tryRetryFailedTiles] to retry only visible failures.
     */
    fun tryReloadTiles(): Boolean {
        if (!isReady) return false
        reloadTiles()
        return true
    }

    internal fun attach(session: MapSession<P>, id: String) {
        check(owner == null) { "Use a separate TileMapState for each visible TileMap" }
        require(spaceId == null || spaceId == id) { "Remember a new TileMapState inside key(space.id)" }
        spaceId = id
        owner = session
    }

    internal fun publish(session: MapSession<P>, space: MapSpace<P>, geometry: Geometry, zoom: Double) {
        if (owner !== session) return
        val center = space.unproject(geometry.center)
        val bounds = MapBounds(space.unproject(geometry.start), space.unproject(geometry.end))
        val next = View(space, geometry, MapViewport(center, zoom, bounds))
        saved = SavedCamera(space.id, space.grid, geometry.center, zoom)
        lastCenter = center
        lastZoom = zoom
        view = next
        isViewportSettled = false
    }

    internal fun settled(session: MapSession<P>) {
        if (owner === session && isReady) isViewportSettled = true
    }

    internal fun pause(session: MapSession<P>) {
        if (owner !== session) return
        session.cancelTap()
        view = null
        isViewportSettled = false
    }

    internal fun detach(session: MapSession<P>) {
        if (owner !== session) return
        pause(session)
        tileError = null
        owner = null
    }
}
