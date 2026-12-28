package dev.tilemap.editor

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import dev.tilemap.*
import kotlin.math.abs

/** A vertex, or the projected midpoint between [left] and [right]. [index] is for display only. */
class LineHandle<P : Any, A> internal constructor(
    val index: Int,
    val left: Vertex<P, A>,
    val right: Vertex<P, A>?,
    val position: P
) {
    /** True for an insertion handle between two existing vertices. */
    val isMidpoint get() = right != null

    // A coordinate or a list index cannot identify a handle across a move, insertion or undo.
    internal val key = if (right == null) "v/${left.id}" else "e/${left.id.length}/${left.id}/${right.id}"
}

internal fun <P : Any> MapSpace<P>.midpoint(a: P, b: P): P {
    val p = project(a)
    val q = project(b)
    return unproject(UnitPoint((p.x + q.x) / 2, (p.y + q.y) / 2))
}

// Check even temporary edges before passing them to TileMap. Web Mercator does not wrap.
internal fun <P : Any> MapSpace<P>.fitsSegment(a: P, b: P): Boolean =
    this !is WebMercatorSpace || a !is GeoPoint || b !is GeoPoint || abs(a.longitude - b.longitude) <= 180

/** A single capture. Its start point and identity must not change during a drag. */
internal class LineOperation<P : Any, A>(
    val target: LineHandle<P, A>,
    val version: DraftVersion,
    val space: MapSpace<P>,
    val path: VertexPath<P, A>,
    val picking: Boolean,
    private val closed: Boolean = false,
    // The trigger and its neighbours keep their original IDs until release or cancellation.
    val capturedHandles: List<LineHandle<P, A>> = emptyList()
) {
    val before = path.points.subList(0, target.index + if (target.isMidpoint) 1 else 0)
    val after = path.points.subList(target.index + 1, path.points.size)
    var candidate by mutableStateOf(target.position)
    var ready by mutableStateOf(!picking)

    val left = before.lastOrNull() ?: path.points.last().takeIf { closed }
    val right = after.firstOrNull() ?: path.points.first().takeIf { closed }

    fun allowed(point: P): Boolean {
        return space.acceptsPoint(point) &&
            (left == null || left != point && space.fitsSegment(left, point)) &&
            (right == null || right != point && space.fitsSegment(point, right))
    }
}

// Keep a flat list for the renderer, which walks the contour in both directions.
// Only an immediate move can reuse the previous entries. Published lists are never
// modified and the closing copy is not a vertex in the editor or its history.
internal class ClosedOutlineCache<P : Any, A> {
    private class Entry<P : Any, A>(val path: VertexPath<P, A>, val points: List<P>)
    private var previous: Entry<P, A>? = null

    fun points(path: VertexPath<P, A>): List<P> {
        val old = previous
        if (old != null && old.path === path) return old.points
        val moved = if (old == null) -1 else path.movedIndexSince(old.path)
        val result = if (old != null && moved >= 0) {
            val copy = ArrayList(old.points)
            val point = path.vertices[moved].point
            copy[moved] = point
            if (moved == 0) copy[copy.lastIndex] = point
            copy
        } else path.points + path.points.first()
        previous = Entry(path, result)
        return result
    }
}

/** Source-compatible name for callers of the line example. */
typealias LineEditorState<P, A> = PathEditorState<P, A>

/**
 * Transient state for one open path or polygon on one map. The [editor] owns history and validation.
 * Use [pickSelected] and [cancel] from a custom toolbar. Buttons editing the same draft
 * should be disabled while [inProgress] is true.
 */
class PathEditorState<P : Any, A> internal constructor(
    val editor: GeometryEditor<P, A>,
    val camera: TileMapState<P>,
    internal val density: Float,
    private val createVertex: (Vertex<P, A>, Vertex<P, A>, P) -> Vertex<P, A>,
    private val onResult: (EditResult) -> Unit,
    internal val strings: State<EditorStrings>,
    internal val handleSettings: State<EditorHandleSettings>
) {
    /** Index of the path owning the selection. The outer ring is the default. */
    val pathIndex by derivedStateOf {
        val geometry = editor.geometry
        if (!geometry.isPolygon) return@derivedStateOf 0
        when (val selection = editor.selection) {
            is EditSelection.Path -> geometry.paths.indexOfFirst { it.id == selection.id }.coerceAtLeast(0)
            is EditSelection.Vertex -> geometry.find(selection.id)?.first ?: 0
            is EditSelection.Edge -> geometry.find(selection.leftId)?.first ?: 0
            null -> 0
        }
    }
    /** Path currently targeted by the handles and toolbar. */
    val path get() = editor.geometry.paths[pathIndex]
    internal val closed get() = editor.geometry.isPolygon

    /**
     * Focus an existing ring by stable ID, or clear the selected vertex on that ring.
     *
     * @param id Stable ID of a path in the current geometry.
     */
    fun selectPath(id: String): EditResult {
        if (!attached || inProgress) return EditResult.Busy
        return editor.select(EditSelection.Path(id))
    }

    /** Invalid preview for the current drag or reticle. No history or application callbacks. */
    val previewIssue by derivedStateOf {
        val op = operation ?: return@derivedStateOf null
        if (!closed) return@derivedStateOf null
        issueAt(op, if (op.picking && op.ready) camera.center else op.candidate)
    }

    internal fun issueAt(op: LineOperation<P, A>, point: P): PolygonIssue? {
        val index = op.target.index + if (op.target.isMidpoint) 1 else 0
        val edit = RingEdit(pathIndex, index)
        if (op.space === editor.polygonSpace ||
            ((op.space is WebMercatorSpace || op.space is PixelSpace) &&
                editor.polygonSpace?.supportsDocument(op.space) == true)
        ) return editor.inspectEdit(edit, point, op.target.isMidpoint)
        // A custom space can share an ID/grid without sharing the exact projection.
        // Only the editor's own instance has a validated baseline.
        val points = path.points.toMutableList()
        if (op.target.isMidpoint) points.add(index, point) else points[index] = point
        val rings = editor.geometry.paths.mapIndexed { r, ring -> if (r == pathIndex) points else ring.points }
        return inspectRings(op.space, rings, edit)
    }

    private var attached by mutableStateOf(true)

    internal fun detach() {
        attached = false
        cancel()
    }

    private var active by mutableStateOf<LineOperation<P, A>?>(null)
    internal val operation get() = active?.takeIf {
        it.version === editor.version && it.path === path && editor.canEdit &&
            camera.currentSpace?.id == it.space.id && camera.currentSpace?.grid == it.space.grid &&
            (!it.picking || selectedId == it.target.left.id)
    }
    // Ignore drag events in the picker and avoid refreshing the entire DSL on capture
    // when the selected and captured markers already have identical appearance and order.
    internal val placement by derivedStateOf(referentialEqualityPolicy()) {
        operation?.takeIf { it.picking }
    }
    internal val highlightedKey by derivedStateOf(structuralEqualityPolicy()) {
        operation?.target?.key ?: selectedId?.let { "v/$it" }
    }
    private val outline = ClosedOutlineCache<P, A>()
    internal val closedOutline by derivedStateOf(referentialEqualityPolicy()) {
        outline.points(path)
    }

    /** True during a pointer drag, before release or cancellation. */
    val isDragging get() = operation?.picking == false
    /** True while the fixed reticle is positioning a point. */
    val isPicking get() = operation?.picking == true
    /** True while a drag or reticle operation owns the editor. */
    val inProgress get() = operation != null
    /** Stable selected vertex ID. Null for an edge, a path or no selection. */
    val selectedId get() = (editor.selection as? EditSelection.Vertex)?.id
    /** Whether this binding can start a command against the current camera and document. */
    val canAct get() = attached && camera.isReady && editor.canEdit && !inProgress

    /** Toolbar guards also consider capture, map attachment and camera readiness. */
    val canUndo get() = canAct && editor.canUndo
    /** Whether the active toolbar can replay a change. */
    val canRedo get() = canAct && editor.canRedo
    /** Whether this binding can request deletion of the selected vertex. */
    val canRemove get() = canAct && editor.canRemove
    /** Whether this binding can start saving the accepted draft. */
    val canSave get() = canAct && editor.canSave

    /** Undo a committed command. Cancel a transient operation with [cancel] first. */
    fun undo(): EditResult = command { editor.undo() }

    /** Restore the original vertex IDs and metadata of an undone command. */
    fun redo(): EditResult = command { editor.redo() }

    /** Remove the selected vertex while preserving the minimum size and topology. */
    fun removeSelected(): EditResult = command { editor.removeSelected() }

    /** Reset the draft and history to the last saved geometry. Does not close the screen. */
    fun discard(): EditResult = command { editor.discard() }

    private inline fun command(run: () -> EditResult): EditResult {
        if (!canAct) return EditResult.Busy
        return run().also(onResult)
    }

    // Cache only the last configuration. Its derived value observes the path, selection,
    // projection and viewport, never the live drag position.
    private var layout: HandleLayout<P, A>? = null

    internal fun handles(settings: EditorHandleSettings): List<LineHandle<P, A>> {
        val previous = layout
        val current = if (previous?.settings == settings) previous
            else HandleLayout(this, settings).also { layout = it }
        return current.handles
    }

    /**
     * Select by traversal order without touching small or overlapping handles. Wraps around
     * the active path, including vertices beyond the displayed handle window.
     *
     * @param forward True to advance and false to go back, wrapping within the path.
     */
    fun selectAdjacent(forward: Boolean): EditResult {
        if (!canAct) return EditResult.Busy
        val vertices = path.vertices
        val index = vertices.indexOfFirst { it.id == selectedId }
        val next = when {
            forward -> (index + 1) % vertices.size
            index <= 0 -> vertices.lastIndex
            else -> index - 1
        }
        return editor.select(EditSelection.Vertex(vertices[next].id))
    }

    /**
     * Move the reticle target by screen pixels, preserving the explicit confirmation step.
     *
     * @param delta Offset from the viewport center in screen pixels.
     */
    suspend fun shiftTarget(delta: androidx.compose.ui.geometry.Offset): Boolean {
        val op = operation ?: return false
        if (!op.picking || !op.ready || !camera.isReady) return false
        val origin = camera.pointToScreen(camera.center) ?: return false
        val target = camera.screenToPoint(origin + delta) ?: return false
        camera.moveTo(target)
        return true
    }

    /** Start precise placement of the selected vertex. Navigation alone never commits a point. */
    fun pickSelected(): Boolean {
        if (!canAct) return false
        val id = selectedId ?: return false
        val i = path.vertices.indexOfFirst { it.id == id }
        if (i < 0) return false
        val vertex = path.vertices[i]
        active = LineOperation(LineHandle(i, vertex, null, vertex.point), editor.version,
            camera.currentSpace ?: return false, path, picking = true, closed = closed)
        return true
    }

    /** A keyboard and touch alternative when the two neighboring grips are too close together. */
    fun insertNextToSelected(): EditResult {
        if (!canAct) return EditResult.Busy
        val index = path.vertices.indexOfFirst { it.id == selectedId }
        if (index < 0) return EditResult.UnknownTarget
        val target = midpointAt(if (closed) index else index.coerceAtMost(path.vertices.lastIndex - 1))
        return insert(target, editor.version)
    }

    /** Drop only the transient preview, preserving the selection, draft and redo stack. */
    fun cancel(): Boolean {
        val wasActive = active != null
        active = null
        return wasActive
    }

    internal fun midpointAt(index: Int): LineHandle<P, A> {
        val vertices = path.vertices
        val a = vertices[index]
        val b = vertices[if (closed && index == vertices.lastIndex) 0 else index + 1]
        return LineHandle(index, a, b, checkNotNull(camera.currentSpace).midpoint(a.point, b.point))
    }

    internal fun click(handle: LineHandle<P, A>, expected: DraftVersion) {
        if (!canAct || expected !== editor.version || path.vertices.getOrNull(handle.index) !== handle.left) return
        if (handle.isMidpoint) insert(handle, expected)
        else {
            val cleared = if (closed) EditSelection.Path(path.id) else null
            onResult(editor.select(if (selectedId == handle.left.id) cleared else EditSelection.Vertex(handle.left.id)))
        }
    }

    private fun insert(handle: LineHandle<P, A>, version: DraftVersion): EditResult {
        val op = LineOperation(handle, version, checkNotNull(camera.currentSpace), path, false, closed)
        return applyPoint(op, handle.position)
    }

    internal fun start(
        handle: LineHandle<P, A>, expected: DraftVersion, handles: List<LineHandle<P, A>>
    ) {
        if (!canAct || expected !== editor.version || path.vertices.getOrNull(handle.index) !== handle.left) return
        active = LineOperation(handle, expected, checkNotNull(camera.currentSpace), path, false, closed, handles)
    }

    internal fun clearInvalid() {
        if (active != null && operation == null) active = null
    }

    internal fun drag(key: String): LineOperation<P, A>? =
        operation?.takeIf { !it.picking && it.target.key == key }

    internal fun finish(op: LineOperation<P, A>, point: P) {
        if (operation !== op || !op.ready) return
        active = null
        applyPoint(op, point)
    }

    private fun applyPoint(op: LineOperation<P, A>, point: P): EditResult {
        val target = op.target
        val second = target.right
        val result = when {
            !closed && !op.allowed(point) -> EditResult.Rejected
            second != null -> {
                val vertex = createVertex(target.left, second, point)
                require(vertex.point == point) { "Vertex factory must preserve the proposed point" }
                editor.insertBetween(target.left.id, second.id, vertex, op.version)
            }
            // Re-centering a projection can introduce a subpixel round-trip error.
            op.picking && (
                checkNotNull(camera.pointToScreen(target.position)) - checkNotNull(camera.pointToScreen(point))
            ).getDistance() < 0.5f -> EditResult.NoChange
            else -> editor.move(target.left.id, point, op.version)
        }
        onResult(result)
        return result
    }
}

/**
 * Bind an editor without metadata to [camera]. [onResult] receives the outcome of handle actions.
 *
 * @param editor Current line document and its history.
 */
@Composable
fun <P : Any> rememberLineEditing(
    editor: GeometryEditor<P, Unit>,
    camera: TileMapState<P>,
    onResult: (EditResult) -> Unit = {}
): LineEditorState<P, Unit> =
    rememberLineEditing(editor, camera, { _, _, point -> Vertex(editor.newVertexId(), point) }, onResult)

/**
 * Binding does not change the model. Open [editor] with a line space for programmatic checks.
 * Bind it to the same [camera] passed to TileMap. [createVertex] receives the
 * endpoints and the final coordinate exactly once on insertion. Supply a new ID and metadata.
 * [onResult] reports synchronous outcomes including deferred validation (Checking).
 */
@Composable
fun <P : Any, A> rememberLineEditing(
    editor: GeometryEditor<P, A>,
    camera: TileMapState<P>,
    createVertex: (Vertex<P, A>, Vertex<P, A>, P) -> Vertex<P, A>,
    onResult: (EditResult) -> Unit = {}
): LineEditorState<P, A> {
    require(!editor.geometry.isPolygon) { "Line editor requires an open path" }
    return rememberPathEditing(editor, camera, createVertex, onResult)
}

/** Bind a validated polygon [editor] to [camera]. [onResult] reports handle actions. */
@Composable
fun <P : Any> rememberPolygonEditing(
    editor: GeometryEditor<P, Unit>,
    camera: TileMapState<P>,
    onResult: (EditResult) -> Unit = {}
): PathEditorState<P, Unit> =
    rememberPolygonEditing(editor, camera, { _, _, point -> Vertex(editor.newVertexId(), point) }, onResult)

/**
 * Bind a polygon [editor] with application attributes to [camera]. [createVertex] receives the
 * two endpoints in traversal order and the dropped coordinate. [onResult] reports handle actions.
 * Pass the map projection when opening [editor] so toolbar actions get the same validation.
 */
@Composable
fun <P : Any, A> rememberPolygonEditing(
    editor: GeometryEditor<P, A>,
    camera: TileMapState<P>,
    createVertex: (Vertex<P, A>, Vertex<P, A>, P) -> Vertex<P, A>,
    onResult: (EditResult) -> Unit = {}
): PathEditorState<P, A> {
    require(editor.polygonSpace != null) { "Open the polygon editor with the tile source's space" }
    return rememberPathEditing(editor, camera, createVertex, onResult)
}

@Composable
private fun <P : Any, A> rememberPathEditing(
    editor: GeometryEditor<P, A>,
    camera: TileMapState<P>,
    createVertex: (Vertex<P, A>, Vertex<P, A>, P) -> Vertex<P, A>,
    onResult: (EditResult) -> Unit
): PathEditorState<P, A> {
    val factory by rememberUpdatedState(createVertex)
    val notify by rememberUpdatedState(onResult)
    val strings = rememberUpdatedState(LocalEditorStrings.current)
    val handles = rememberUpdatedState(LocalEditorHandleSettings.current)
    val density = LocalDensity.current.density
    val editing = remember(editor, camera, density) {
        PathEditorState(editor, camera, density, { a, b, point -> factory(a, b, point) }, { notify(it) }, strings, handles)
    }
    EditingEffects(editing)
    return editing
}

@Composable
private fun <P : Any, A> EditingEffects(editing: PathEditorState<P, A>) {
    // Observe invalidation even during a drag, but do not restart the camera effect.
    val operation = editing.operation?.takeIf { it.picking }
    SideEffect { editing.clearInvalid() }
    DisposableEffect(editing) { onDispose { editing.detach() } }
    LaunchedEffect(editing, operation) {
        if (operation != null) {
            try {
                editing.camera.moveTo(operation.target.position)
            } finally {
                if (editing.operation === operation) operation.ready = true
            }
        }
    }
}
