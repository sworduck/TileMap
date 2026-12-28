package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import dev.tilemap.*
import dev.tilemap.internal.camera.*
import dev.tilemap.internal.session.MapSession
import kotlinx.coroutines.*
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.ui.layout.Forced
import dev.tilemap.internal.engine.ui.state.MapState
import kotlin.time.TimeSource

/** Confined to Main. Engine animation jobs run in MapUI's scope, independently of their callers. */
internal class CameraController<P : Any>(
    private val map: MapState,
    private val session: MapSession<P>,
    private val scope: CoroutineScope,
    private val state: TileMapState<P>,
    private val space: MapSpace<P>,
    private val initial: UnitPoint,
    private val restored: Boolean,
    private var display: DisplayZoom,
    private var behavior: TileMapBehavior
) : PendingTapHandler {
    private var closed = false
    private var started = false
    private var measured = IntSize.Zero
    private var window: Window? = null
    private var last: Geometry? = null
    private var active: Deferred<Unit>? = null
    private var ratio = Offset.Zero
    private var timer: Job? = null
    private var changed = TimeSource.Monotonic.markNow()
    private val interactive get() = behavior.panEnabled || behavior.zoomEnabled

    init {
        map.onTouchDown {
            // MapUI stops its animatables itself. Do not race a new user gesture with cleanup.
            if (!closed && interactive) {
                interrupt()
                scheduleIdle()
            }
        }
        map.onLongPress { x, y ->
            if (!closed && interactive && state.isReady && x in 0.0..1.0 && y in 0.0..1.0)
                session.onLongClick?.invoke(space.unproject(UnitPoint(x,y)))
        }
        map.onTap { x, y ->
            if (!closed && interactive && state.isReady && x in 0.0..1.0 && y in 0.0..1.0) {
                session.click(space.unproject(UnitPoint(x, y)))
            }
        }
    }

    override fun preview(offset: Offset): Boolean {
        if (closed || !interactive || !state.isReady) return false
        return map.zoomPanRotateState.offsetToRelative(offset) { x, y ->
            x in 0.0..1.0 && y in 0.0..1.0 && session.previewTap(UnitPoint(x, y))
        }
    }

    override fun confirm() = session.confirmTap()
    override fun cancel() = session.cancelTap()

    fun staticHold(offset: Offset) {
        if (!closed && !interactive) state.screenToPoint(offset)?.let { session.onLongClick?.invoke(it) }
    }

    fun staticTap(offset: Offset) {
        if (!closed && !interactive) state.screenToPoint(offset)?.let(session::click)
    }

    fun configure(next: TileMapBehavior) {
        val reschedule = behavior.idleMillis != next.idleMillis
        behavior = next
        if (reschedule) scheduleIdle()
    }

    fun measure(size: IntSize) {
        measured = size
        if (size.width == 0 || size.height == 0) pause()
    }

    suspend fun observe(frame: Window, next: DisplayZoom) {
        if (closed || frame.size != measured) return
        val old = window
        window = frame
        if (!frame.usable) {
            pause()
            map.stopAnimations()
            return
        }
        val resized = old?.size != frame.size
        val changedLimit = display.min != next.min
        if (started && (changedLimit || resized)) {
            interrupt()
            map.stopAnimations()
            currentCoroutineContext().ensureActive()
        }
        if (old?.insets != frame.insets || !old.usable) with(frame.insets) {
            map.setVisibleAreaPadding(left, right, top, bottom)
        }
        if (changedLimit) {
            display = next
            map.minimumScaleMode = Forced(next.minScale)
        }
        if (!started || changedLimit || resized && ratio != Offset.Zero) {
            val saved = if (started) state.saved?.point ?: initial else initial
            val scale = when {
                started -> map.scale.coerceIn(next.minScale, 1.0)
                state.overview && !restored -> next.overviewScale(frame.x.available, frame.y.available)
                else -> map.scale.coerceIn(next.minScale, 1.0)
            }
            map.scale = scale
            val point = if (started && resized && old != null && old.usable && old.insets == frame.insets &&
                !changedLimit && ratio != Offset.Zero) {
                UnitPoint(frame.x.resizedCenter(old.x, saved.x, space.grid.widthPx * scale),
                    frame.y.resizedCenter(old.y, saved.y, space.grid.heightPx * scale))
            } else saved
            if (restored || started && ratio != Offset.Zero) {
                setRatio(Offset(frame.x.restoreRatio(point.x, space.grid.widthPx * scale),
                    frame.y.restoreRatio(point.y, space.grid.heightPx * scale)))
            }
            map.snapScrollTo(point.x, point.y)
            started = true
        }
        snapshotFlow { position() }.collect {
            if (frame === window && measured == frame.size) {
                publish()
                if (last == null && !closed && frame.usable) {
                    // A panel can expose only blank margin. Correct once, with normal scroll limits.
                    interrupt()
                    map.stopAnimations()
                    currentCoroutineContext().ensureActive()
                    setRatio(Offset.Zero)
                    val target = state.saved?.point ?: initial
                    map.snapScrollTo(target.x, target.y)
                    publish()
                }
            }
        }
    }

    private fun position() = Position(map.centroidX, map.centroidY, map.scale)

    private fun publish() {
        val frame = window ?: return
        if (closed || !started || !frame.usable || measured != frame.size) return
        val pos = position()
        if (!pos.x.isFinite() || !pos.y.isFinite() || !pos.scale.isFinite() || pos.scale <= 0) return
        val geometry = Geometry(frame, pos, space.grid)
        if (!geometry.visible) return pause()
        if (geometry == last) return
        last = geometry
        state.publish(session, space, geometry, display.zoomFor(pos.scale))
        session.ready(geometry)
        changed = TimeSource.Monotonic.markNow()
        scheduleIdle()
    }

    private fun scheduleIdle() {
        timer?.cancel()
        val observed = last ?: return
        if (closed || active != null || state.isViewportSettled) return
        timer = scope.launch {
            delay((behavior.idleMillis - changed.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
            withFrameNanos { }
            if (closed || active != null || last !== observed || !state.isReady ||
                measured != observed.frame.size || position() != observed.position) return@launch
            state.settled(session)
            state.viewport?.let(session::idle)
        }
    }

    private fun project(point: P, field: String): UnitPoint = try {
        space.project(point)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("Invalid $field for the current map space")
    }

    suspend fun move(target: P, zoom: Double, animated: Boolean) {
        val point = project(target, "center")
        val scale = display.scaleFor(zoom)
        command {
            if (animated) map.scrollTo(point.x, point.y, scale)
            else {
                map.scale = scale
                map.snapScrollTo(point.x, point.y)
            }
        }
    }

    suspend fun step(direction: Int) {
        val zoom = display.clamp(state.zoom + direction * behavior.zoomStep)
        if (zoom != state.zoom) move(state.center, zoom, animated = true)
    }

    suspend fun fit(bounds: MapBounds<P>, padding: Dp) {
        val frame = checkNotNull(window)
        val fit = frame.fit(project(bounds.topLeft, "bounds.topLeft"),
            project(bounds.bottomRight, "bounds.bottomRight"),
            padding.value.toDouble() * frame.insets.density, display)
        command {
            setRatio(Offset(maxOf(ratio.x, fit.ratio.x), maxOf(ratio.y, fit.ratio.y)))
            if (fit.a.x < fit.b.x && fit.a.y < fit.b.y && fit.padding.x < 1 && fit.padding.y < 1) {
                map.scrollTo(BoundingBox(fit.a.x, fit.a.y, fit.b.x, fit.b.y), fit.padding)
            } else {
                map.scrollTo(fit.center.x, fit.center.y, fit.scale)
            }
        }
    }

    private fun setRatio(next: Offset) {
        if (ratio == next) return
        map.setScrollOffsetRatio(next.x, next.y)
        ratio = next
    }

    private fun releaseMargin() {
        if (ratio == Offset.Zero) return
        val frame = window ?: return
        val sx = map.scale * space.grid.widthPx
        val sy = map.scale * space.grid.heightPx
        if (frame.x.overflow(map.centroidX * sx - frame.size.width / 2.0, sx) < 1e-6 &&
            frame.y.overflow(map.centroidY * sy - frame.size.height / 2.0, sy) < 1e-6) {
            setRatio(Offset.Zero)
        }
    }

    suspend fun stop() = command { }

    // The task identity is the ownership token. Transfer it before cancelling the old caller.
    private suspend fun command(run: suspend () -> Unit): Unit = coroutineScope {
        ensureActive()
        val previous = active
        val task = async(start = CoroutineStart.LAZY) {
            previous?.cancelAndJoin()
            currentCoroutineContext().ensureActive()
            map.stopAnimations()
            currentCoroutineContext().ensureActive()
            run()
        }
        active = task
        previous?.cancel()
        timer?.cancel()
        try {
            task.await()
            if (active !== task) throw CancellationException("Camera command superseded")
        } finally {
            withContext(NonCancellable) {
                task.cancelAndJoin()
                if (active === task && task.isCancelled) map.stopAnimations()
                if (active === task) {
                    active = null
                    releaseMargin()
                    publish()
                    scheduleIdle()
                }
            }
        }
    }

    private fun interrupt() {
        val old = active
        active = null
        old?.cancel()
    }

    private fun pause() {
        interrupt()
        timer?.cancel()
        last = null
        state.pause(session)
    }

    fun close() {
        closed = true
        pause()
    }
}
