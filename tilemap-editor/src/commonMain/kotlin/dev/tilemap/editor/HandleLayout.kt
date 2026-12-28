package dev.tilemap.editor

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Shared handle defaults for [lineEditor] and [polygonEditor]. Supply them through
 * [LocalEditorHandleSettings] above the editor state. Individual arguments still win.
 *
 * @property maxVertexHandles Upper bound for visible vertex handles, at least one.
 * @property showMidpoints Show insertion handles between sufficiently separated vertices.
 * @property minEdgeLength Minimum on-screen edge length for an insertion handle.
 * @property minHandleSpacing Minimum screen separation. Zero uses a consecutive window.
 */
data class EditorHandleSettings(
    val maxVertexHandles: Int = 64,
    val showMidpoints: Boolean = true,
    val minEdgeLength: Dp = 96.dp,
    val minHandleSpacing: Dp = 48.dp
) {
    init {
        require(maxVertexHandles > 0) { "maxVertexHandles must be positive" }
        require(minEdgeLength.value.isFinite() && minEdgeLength.value >= 0) { "Invalid minEdgeLength" }
        require(minHandleSpacing.value.isFinite() && minHandleSpacing.value >= 0) { "Invalid minHandleSpacing" }
    }
}

/** Changing these defaults updates the handles without replacing the current document or history. */
val LocalEditorHandleSettings = compositionLocalOf { EditorHandleSettings() }

// Keep the source-based performance fixtures compatible with earlier runs.
internal typealias HandleSettings = EditorHandleSettings

/** One layout for the active path. No retained editor references in individual handles. */
internal class HandleLayout<P : Any, A>(
    private val state: PathEditorState<P, A>, val settings: EditorHandleSettings
) {
    // Capturing an already visible handle must not invalidate a stationary map scene.
    // Read the resting layout separately so a capture cannot trigger a new projection pass.
    val handles: List<LineHandle<P, A>> by derivedStateOf(referentialEqualityPolicy()) {
        state.operation?.capturedHandles ?: resting
    }

    private var previous: HandleProjection? = null

    private val resting by derivedStateOf {
        val camera = state.camera
        val view = camera.viewport ?: return@derivedStateOf emptyList()
        val center = camera.pointToScreen(view.center) ?: return@derivedStateOf emptyList()
        val path = state.path
        val vertices = path.vertices
        val count = vertices.size
        val closed = state.closed
        val minEdge = settings.minEdgeLength.value * state.density
        fun vertex(index: Int) = vertices[index].let { LineHandle(index, it, null, it.point) }

        if (settings.minHandleSpacing.value == 0f) {
            // Preserve the original consecutive window, including its closing-edge rule.
            val limit = minOf(count, settings.maxVertexHandles)
            val start = if (count == limit) 0 else {
                val nearest = vertices.indices.minByOrNull { i ->
                    camera.pointToScreen(vertices[i].point)?.let { (it - center).getDistanceSquared() }
                        ?: Float.MAX_VALUE
                } ?: 0
                (nearest - limit / 2).coerceIn(0, count - limit)
            }
            return@derivedStateOf buildList {
                for (i in start until start + limit) {
                    add(vertex(i))
                    if (settings.showMidpoints && (i + 1 < start + limit || closed && i == count - 1)) {
                        val a = camera.pointToScreen(vertices[i].point)
                        val b = camera.pointToScreen(vertices[(i + 1) % count].point)
                        if (a != null && b != null && (a - b).getDistance() >= minEdge) {
                            add(state.midpointAt(i))
                        }
                    }
                }
            }
        }

        val first = camera.pointToScreen(view.bounds.topLeft) ?: return@derivedStateOf emptyList()
        val last = camera.pointToScreen(view.bounds.bottomRight) ?: return@derivedStateOf emptyList()
        val selected = state.selectedId
        val space = camera.currentSpace
        val positions = handleProjection(path, previous, view, space, first, last, center) {
            camera.pointToScreen(it)
        }
        previous = positions
        val plan = chooseHandles(positions.screen, closed, settings.maxVertexHandles, settings.minHandleSpacing.value * state.density,
            if (settings.showMidpoints) minEdge else null, first, last,
            if (selected == null) -1 else path.indexOfVertex(selected), positions.nearest)
        plan.map { if (it.midpoint) state.midpointAt(it.index) else vertex(it.index) }
    }
}

// Only the last projection is retained. A selection change can use every coordinate
// again, but must still run chooseHandles to give the newly selected point priority.
internal class HandleProjection(
    val view: Any, val space: Any?, val path: VertexPath<*, *>, val screen: FloatArray,
    val first: Offset, val last: Offset, val center: Offset, val nearest: Int
)

internal inline fun <P : Any, A> handleProjection(
    path: VertexPath<P, A>, previous: HandleProjection?, view: Any, space: Any?,
    first: Offset, last: Offset, center: Offset, project: (P) -> Offset?
): HandleProjection {
    val old = previous?.takeIf {
        it.view === view && it.space === space && it.first == first && it.last == last && it.center == center
    }
    if (old != null && old.path === path) return old
    val vertices = path.vertices
    val moved = if (old == null) -1 else path.movedIndexSince(old.path)
    val screen: FloatArray
    val nearest: Int
    if (old != null && moved >= 0) {
        screen = old.screen.copyOf()
        val point = project(vertices[moved].point) ?: Offset.Infinite
        screen[2 * moved] = point.x
        screen[2 * moved + 1] = point.y
        // Moving the winner away from the centre can make any other vertex win.
        nearest = nearestVisible(vertices.size, first, last, center) { i ->
            Offset(screen[2 * i], screen[2 * i + 1])
        }
    } else {
        // Inserts, removals, missed revisions and ring switches have no single-move proof.
        // A vertex can still be reused at the very same position and camera snapshot.
        screen = FloatArray(vertices.size * 2)
        val prior = old?.path?.vertices
        nearest = projectHandles(screen, first, last, center) { i ->
            if (prior != null && i < prior.size && prior[i] === vertices[i]) {
                Offset(old.screen[2 * i], old.screen[2 * i + 1])
            } else project(vertices[i].point)
        }
    }
    return HandleProjection(view, space, path, screen, first, last, center, nearest)
}

internal data class HandleIndex(val index: Int, val midpoint: Boolean = false)

// Start from the visible selection and the closest vertex, then walk in both directions.
// Only accepted handles take part in overlap checks. Return them in path order for navigation.
internal inline fun adaptiveHandles(
    count: Int, closed: Boolean, limit: Int, spacing: Float, minEdge: Float?,
    first: Offset, last: Offset, center: Offset, selected: Int, project: (Int) -> Offset?
): List<HandleIndex> {
    val screen = FloatArray(count * 2)
    val nearest = projectHandles(screen, first, last, center, project)
    return chooseHandles(screen, closed, limit, spacing, minEdge, first, last, selected, nearest)
}

private inline fun projectHandles(
    screen: FloatArray, first: Offset, last: Offset, center: Offset, project: (Int) -> Offset?
): Int = nearestVisible(screen.size / 2, first, last, center) { i ->
    val p = project(i) ?: Offset.Infinite
    screen[2 * i] = p.x
    screen[2 * i + 1] = p.y
    p
}

private inline fun nearestVisible(
    count: Int, first: Offset, last: Offset, center: Offset, position: (Int) -> Offset
): Int {
    var nearest = -1
    var distance = Float.POSITIVE_INFINITY
    for (i in 0 until count) {
        val p = position(i)
        if (p.x in first.x..last.x && p.y in first.y..last.y) {
            val d = (p - center).getDistanceSquared()
            if (d < distance) {
                nearest = i
                distance = d
            }
        }
    }
    return nearest
}

internal fun chooseHandles(
    screen: FloatArray, closed: Boolean, limit: Int, spacing: Float, minEdge: Float?,
    first: Offset, last: Offset, selected: Int, nearest: Int
): List<HandleIndex> {
    val count = screen.size / 2
    val accepted = ArrayList<HandleIndex>()
    val occupied = ArrayList<Offset>()
    // Test the distance between centres. A diagonal edge can have room for a midpoint
    // even though the corners of two 48 dp bounding boxes touch.
    val spacingSquared = spacing * spacing
    fun at(i: Int) = Offset(screen[2 * i], screen[2 * i + 1])
    fun reserve(p: Offset): Boolean {
        if (p.x !in first.x..last.x || p.y !in first.y..last.y) return false
        for (i in occupied.indices) {
            val distance = (p - occupied[i]).getDistanceSquared()
            if (distance == 0f || distance < spacingSquared) return false
        }
        occupied.add(p)
        return true
    }
    fun take(i: Int) {
        if (accepted.size < limit && i in 0 until count && reserve(at(i))) {
            accepted.add(HandleIndex(i))
        }
    }
    take(selected)
    if (nearest >= 0) {
        take(nearest)
        val radius = if (closed) count / 2 else max(nearest, count - 1 - nearest)
        for (delta in 1..radius) {
            if (accepted.size == limit) break
            val left = nearest - delta
            val right = nearest + delta
            take(if (closed && left < 0) left + count else left)
            take(if (closed && right >= count) right - count else right)
        }
    }
    // Only real edges can offer insertion. A long edge may cross the visible area even
    // when both endpoints are off screen. Give vertices priority over all insertions.
    if (minEdge != null) {
        var remaining = limit
        for (i in 0 until (if (closed) count else count - 1)) {
            val a = at(i)
            val b = at((i + 1) % count)
            if ((a - b).getDistanceSquared() < minEdge * minEdge) continue
            if (reserve((a + b) / 2f)) {
                accepted.add(HandleIndex(i, midpoint = true))
                if (--remaining == 0) break
            }
        }
    }
    accepted.sortWith(compareBy({ it.index }, { it.midpoint }))
    return accepted
}
