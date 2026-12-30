package dev.tilemap.internal.session

import dev.tilemap.internal.camera.Window
import dev.tilemap.internal.mapcompose.SceneController
import dev.tilemap.internal.scene.DesiredScene
import dev.tilemap.internal.scene.LineBatch
import dev.tilemap.internal.scene.findLine
import dev.tilemap.internal.scene.ShapeSpec
import dev.tilemap.internal.scene.ShapeGeometry
import dev.tilemap.internal.scene.findShape
import dev.tilemap.internal.scene.LineSpec
import dev.tilemap.internal.camera.Geometry
import dev.tilemap.internal.scene.SceneInvariant
import dev.tilemap.internal.mapcompose.CameraController
import kotlinx.coroutines.CoroutineScope
import dev.tilemap.*
import dev.tilemap.internal.mapcompose.MapComposeAdapter
import dev.tilemap.internal.mapcompose.TileProviderAdapter

/** A session owns exactly one engine and at most one valid tile provider. UI thread only. */
internal class MapSession<P : Any>(
    private val state: TileMapState<P>,
    private var source: TileSource<P>,
    private var onError: ((TileError) -> Unit)?,
    private val metrics: dev.tilemap.internal.MapMetrics? = null
) {
    private val errors = TileErrors()
    private var provider: TileProviderAdapter? = null
    private var closed = false
    lateinit var adapter: MapComposeAdapter
        private set

    lateinit var camera: CameraController<P>
        private set
    private lateinit var objects: SceneController
    private var batch: LineBatch? = null
    private var shapes: List<ShapeSpec> = emptyList()
    var onLongClick: ((P) -> Unit)? = null
    var onGestureStart: (() -> Unit)? = null
    fun gestureStart() {
        if (!closed) {
            cancelTap()
            state.userGesture()
            onGestureStart?.invoke()
        }
    }
    private var onClick: ((P) -> Unit)? = null
    private var onIdle: ((MapViewport<P>) -> Unit)? = null

    fun open(frame: Window, loading: TileLoading, style: TileMapStyle, behavior: TileMapBehavior,
             display: DisplayZoom, scope: CoroutineScope, recover: (SceneInvariant) -> Unit) {
        val space = source.space
        state.attach(this, space.id)
        metrics?.let { it.sessions++; it.opened++ }
        try {
            val savedZoom = state.saved?.let {
                space.restoredZoom(it.id, it.grid, it.zoom, behavior.minDisplayZoom)
            }
            val center = if (savedZoom != null) checkNotNull(state.saved).point
                else if (state.overview) UnitPoint(0.5, 0.5) else space.project(state.initialCenter)
            val scale = when {
                savedZoom != null -> display.scaleFor(savedZoom)
                state.overview && frame.usable -> display.overviewScale(frame.x.available, frame.y.available)
                else -> display.scaleFor(state.initialZoom)
            }
            adapter = MapComposeAdapter(space.grid, loading, center, scale, display.minScale, space.singleImageSize)
            adapter.configure(style, behavior)
            objects = SceneController(adapter.map, scope, { !closed && state.isReady }, recover, metrics)
            camera = CameraController(adapter.map, this, scope, state, space, center, savedZoom != null,
                display, behavior)
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    val markers get() = objects.markers
    val router get() = objects.router
    private class Pending<P : Any>(
        val tap: TileTap<P>, val point: UnitPoint, val view: Geometry,
        val path: List<UnitPoint>?, val shapeId: String?, val shape: ShapeGeometry?
    )
    private var pending: Pending<P>? = null
    private var mode = TileTapMode.Confirmed

    private fun findLine(point: UnitPoint, view: Geometry): LineSpec? {
        val current = batch
        return if (current == null) objects.findLine(point, view) else current.findLine(point, view)
    }

    fun click(point: P) {
        if (closed) return
        val view = state.geometry ?: return
        val projected = source.space.project(point)
        val action = findLine(projected, view)?.click ?: shapes.findShape(projected, view)?.click
        if (action != null) action(projected) else onClick?.invoke(point)
    }

    // Keyboard and accessibility actions address one object, including overlapping shapes.
    fun activateShape(id: String, geometry: ShapeGeometry, point: UnitPoint): Boolean {
        if (closed || !state.isReady) return false
        val action = shapes.firstOrNull { it.id == id && it.geometry === geometry }?.click ?: return false
        cancelTap()
        action(point)
        return true
    }

    // Return true only when a line consumed the tap immediately and there is no
    // competing double-tap gesture. Capture geometry, never the application's lambda.
    fun previewTap(point: UnitPoint): Boolean {
        cancelTap()
        if (closed) return false
        val view = state.geometry ?: return false
        val line = findLine(point, view)
        if (line != null && mode == TileTapMode.ImmediateOnLines) {
            line.click?.invoke(point)
            return true
        }
        val shape = if (line == null) shapes.findShape(point, view) else null
        if (line == null && shape == null && onClick == null) return false
        val tap = TileTap(source.space.unproject(point), line?.id)
        pending = Pending(tap, point, view, line?.points, shape?.id, shape?.geometry)
        state.preview(this, tap, shape?.id)
        return false
    }

    // Re-evaluate the winning layer and geometry without retaining the old callback.
    private fun resolvePendingTap(target: Pending<P>, dispatch: Boolean): Boolean {
        if (target.view != state.geometry) return false
        val line = findLine(target.point, target.view)
        if (line?.id != target.tap.lineId || line?.points !== target.path) return false
        val shape = if (line == null) shapes.findShape(target.point, target.view) else null
        if (shape?.id != target.shapeId || shape?.geometry !== target.shape) return false
        val action = line?.click ?: shape?.click
        if (action == null && onClick == null) return false
        if (dispatch) {
            if (action != null) action(target.point) else onClick?.invoke(target.tap.position)
        }
        return true
    }

    fun confirmTap() {
        val target = pending ?: return
        cancelTap()
        if (closed) return
        resolvePendingTap(target, dispatch = true)
    }

    fun cancelTap() {
        if (pending == null) return
        pending = null
        state.preview(this, null)
    }

    fun idle(viewport: MapViewport<P>) { if (!closed) onIdle?.invoke(viewport) }

    fun ready(view: dev.tilemap.internal.camera.Geometry) {
        if (closed) return
        if (pending != null && pending?.view != view) cancelTap()
        router.drag.cameraChanged(view)
        objects.move(view, state.zoom)
        if (provider == null) reload()
    }

    fun update(
        source: TileSource<P>,
        style: TileMapStyle,
        behavior: TileMapBehavior,
        onClick: ((P) -> Unit)?,
        onIdle: ((MapViewport<P>) -> Unit)?,
        onError: ((TileError) -> Unit)?,
        scene: DesiredScene,
        virtualization: MarkerVirtualization,
        batch: LineBatch? = null,
        shapes: List<ShapeSpec> = emptyList()
    ) {
        if (closed) return
        if (source.id != this.source.id || source.revision != this.source.revision ||
            mode != behavior.tapMode || !behavior.zoomEnabled) cancelTap()
        mode = behavior.tapMode
        this.source = source
        this.onError = onError
        this.batch = batch
        this.shapes = shapes
        this.onClick = onClick
        this.onIdle = onIdle
        camera.configure(behavior)
        adapter.configure(style, behavior)
        objects.submit(scene, behavior.zoomEnabled || behavior.panEnabled, virtualization, state.geometry, state.zoom)
        pending?.let {
            if (!resolvePendingTap(it, dispatch = false)) cancelTap()
        }
        if (provider?.updateIfCompatible(source) == false) reload()
    }

    fun reload() {
        check(!closed)
        provider?.invalidate()
        val next = TileProviderAdapter(source, errors, metrics, adapter.budget)
        provider = next
        errors.switchTo(next.token)
        state.publishError(this, null)
        adapter.install(next)
    }

    fun dismissError(error: TileError) = errors.dismiss(error)

    suspend fun deliverErrors() = errors.deliver(
        updateState = { state.publishError(this, it) },
        callback = { onError?.invoke(it) }
    )

    fun close() {
        if (closed) return
        closed = true
        cancelTap()
        metrics?.let { it.sessions-- }
        provider?.invalidate()
        errors.close()
        onError = null
        batch = null
        shapes = emptyList()
        onClick = null
        onLongClick = null
        onGestureStart = null
        onIdle = null
        if (::objects.isInitialized) objects.close()
        if (::camera.isInitialized) camera.close()
        state.detach(this)
        if (::adapter.isInitialized) adapter.shutdown()
    }
}
