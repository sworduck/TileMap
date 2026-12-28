package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.tilemap.UnitPoint
import dev.tilemap.MarkerVirtualization
import dev.tilemap.internal.camera.Geometry
import dev.tilemap.internal.scene.*
import kotlinx.coroutines.*
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.ui.state.MapState

internal class SceneController(
    map: MapState,
    private val scope: CoroutineScope,
    ready: () -> Boolean,
    private val recover: (SceneInvariant) -> Unit,
    private val metrics: dev.tilemap.internal.MapMetrics? = null
) {
    private val window = MarkerWindow()
    private val scene = SceneReconciler(EngineLines(map), EventRouter(ready), metrics, window::order)
    val markers get() = scene.markers
    val router get() = scene.router
    private var drain: Job? = null
    private var closed = false

    fun submit(next: DesiredScene, gestures: Boolean, policy: MarkerVirtualization, view: Geometry?, zoom: Double) {
        if (!closed) applySelection(window.replace(next,policy,view,zoom),gestures)
    }

    fun move(view: Geometry, zoom: Double) {
        if (!closed) window.move(view,zoom)?.let { applySelection(it,router.gestures) }
    }

    private fun applySelection(next: DesiredScene, gestures: Boolean) {
        if (closed) return
        val start = metrics?.let { kotlin.time.TimeSource.Monotonic.markNow() }
        scene.submit(next, gestures)
        if (start != null) metrics.diffNs += start.elapsedNow().inWholeNanoseconds
        if (!scene.pending || drain?.isActive == true) return
        drain = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            metrics?.let { it.writers++ }
            try {
                while (scene.pending) {
                    scene.applyBatch()
                    if (scene.pending) withFrameNanos { }
                }
            } catch (failure: SceneInvariant) {
                closed = true
                scene.close()
                recover(failure)
            } finally {
                metrics?.let { it.writers-- }
            }
        }
    }

    fun findLine(point: UnitPoint, view: Geometry) = scene.findLine(point, view)

    fun close() {
        closed = true
        drain?.cancel()
        scene.close()
    }
}

private class EngineLines(private val map: MapState) : LineBackend {
    override fun setLineOrder(ids: List<String>) {
        map.pathState.declaredOrder = ids
    }

    private fun path(points: List<UnitPoint>) = map.makePathDataBuilder().apply {
        for (point in points) addPoint(point.x, point.y)
    }.build() ?: throw SceneInvariant("Expected a path with at least two points")

    override fun addLine(id: String, line: LineSpec) {
        // Positive simplification tolerances can discard the turning point of an out-and-back leg.
        map.addPath(id, path(line.points), width = line.width, color = line.color,
            simplify = 0f, zIndex = line.z, clickable = false)
    }

    override fun updateLine(id: String, points: List<UnitPoint>?, color: Color?, width: Dp?, z: Float?) {
        if (!map.hasPath(id)) throw SceneInvariant("Missing path during update")
        map.updatePath(id, pathData = points?.let(::path), color = color, width = width, zIndex = z)
    }

    override fun removeLine(id: String) {
        if (!map.hasPath(id)) throw SceneInvariant("Missing path during removal")
        map.removePath(id)
    }
}
