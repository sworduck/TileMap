package dev.tilemap.editor

import dev.tilemap.MapSpace
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Capture this object at gesture start. Its identity is unique even after reopening the same shape. */
class DraftVersion internal constructor(val number: Long)

/** The immutable candidate for one validation. Return the very same ticket to [GeometryEditor.resolve]. */
class EditCheck<P : Any, A> internal constructor(
    val candidate: EditGeometry<P, A>,
    internal val change: VertexChange<P, A>
)

/** Compare [baseRevision] and write [geometry] atomically in the application's repository. */
class EditSave<P : Any, A> internal constructor(
    val baseRevision: Long,
    val geometry: EditGeometry<P, A>
)

/**
 * Observable editor for one existing object. Construct outside composition or use remember.
 * Call operations serially on the UI thread from events. Only immutable snapshots go to workers.
 *
 * Use the `lineSpace` constructor when programmatic changes must stay inside a map.
 * Use the structural constructor when the model does not own a projection.
 */
class GeometryEditor<P : Any, A> private constructor(
    initial: EditGeometry<P, A>,
    baseRevision: Long,
    val historyLimit: Int,
    private val deferValidation: Boolean,
    val polygonSpace: MapSpace<P>?,
    private val lineSpace: MapSpace<P>?,
    private val validate: (EditGeometry<P, A>) -> String?
) {
    /**
     * Open [initial] with stable IDs at [baseRevision]. [historyLimit] bounds undo and redo.
     * Zero keeps the discard baseline. [deferValidation] waits for [resolve] on each edit.
     * Supply [polygonSpace] for strict polygon validation, including on open. Without a
     * projection only structure and the optional fast application rule [validate] are checked.
     */
    constructor(
        initial: EditGeometry<P, A>,
        baseRevision: Long = 0,
        historyLimit: Int = 64,
        deferValidation: Boolean = false,
        polygonSpace: MapSpace<P>? = null,
        validate: (EditGeometry<P, A>) -> String? = { null }
    ) : this(initial, baseRevision, historyLimit, deferValidation, polygonSpace, null, validate)

    /**
     * Open an existing line in an immutable projection. Reject invalid changes before invoking
     * application rules or creating a validation ticket. Recheck the full line before saving.
     *
     * @param initial Open path with stable vertex IDs and optional application attributes.
     * @param lineSpace Projection shared by the document and its compatible base layers.
     * @param baseRevision Expected version in the application's repository.
     * @param historyLimit Maximum reversible edits. Zero still permits discard.
     * @param deferValidation Request an additional [resolve] step for valid candidates.
     * @param validate Fast application rule evaluated after built-in coordinate checks.
     * @throws IllegalArgumentException For a polygon or an invalid starting line.
     */
    constructor(
        initial: EditGeometry<P, A>,
        lineSpace: MapSpace<P>,
        baseRevision: Long = 0,
        historyLimit: Int = 64,
        deferValidation: Boolean = false,
        validate: (EditGeometry<P, A>) -> String? = { null }
    ) : this(initial, baseRevision, historyLimit, deferValidation, null, lineSpace, validate)

    // One immutable projection for the accepted geometry. No cache entries in history,
    // pending tickets, checkpoints or the map. Never promote a rejected preview.
    private var projection: ProjectedPolygon<P, A>? = null

    init {
        require(historyLimit >= 0) { "Negative history limit" }
        if (lineSpace != null) {
            require(!initial.isPolygon) { "lineSpace requires an open line" }
            lineSpace.routeIssue(initial.main.points)?.let { throw IllegalArgumentException(it) }
        }
        if (polygonSpace != null) {
            require(initial.isPolygon) { "polygonSpace requires a polygon" }
            val issue = inspectRings(polygonSpace, initial.paths.map { it.points }) { rings ->
                projection = ProjectedPolygon(polygonSpace, initial, rings)
            }
            require(issue == null) { "Invalid initial polygon: $issue" }
        }
    }

    private var baseline = initial
    private val past = mutableStateListOf<VertexChange<P, A>>()
    private val future = mutableStateListOf<VertexChange<P, A>>()
    private val usedIds = mutableSetOf<String>().apply {
        for (path in initial.paths) for (vertex in path.vertices) add(vertex.id)
    }
    private var nextId = 0L

    /** Last accepted snapshot. A pending check never mutates it. */
    var geometry by mutableStateOf(initial)
        private set
    /** Selected path, vertex or directed edge, or null when nothing is selected. */
    var selection by mutableStateOf<EditSelection?>(null)
        private set
    /** Identity token for rejecting stale edits. Capture this when an interaction starts. */
    var version by mutableStateOf(DraftVersion(0))
        private set
    /** Repository revision against which the next conditional save must be made. */
    var baseRevision by mutableStateOf(baseRevision)
        private set
    /** External revision blocking edits until the document is reopened or reconciled. */
    var conflictingRevision by mutableStateOf<Long?>(null)
        private set
    /** Uncommitted edit waiting for validation. Pass this exact instance to [resolve]. */
    var pendingCheck by mutableStateOf<EditCheck<P, A>?>(null)
        private set
    /** Current conditional write, or null when no save is outstanding. */
    var pendingSave by mutableStateOf<EditSave<P, A>?>(null)
        private set
    /** Issue in the last rejected polygon edit. The current geometry remains valid. */
    var polygonIssue by mutableStateOf<PolygonIssue?>(null)
        private set
    /** Latest rejected edit or save message, if any. */
    var errorMessage by mutableStateOf<String?>(null)
        private set
    /** Whether the accepted geometry differs from its last saved baseline. */
    var isDirty by mutableStateOf(false)
        private set

    /** In viewing mode the draft cannot be mutated, even by a stale toolbar callback. */
    var isReadOnly by mutableStateOf(false)
        private set

    /**
     * Freeze a clean draft or resume editing. Resolve unsaved changes first.
     *
     * @param value True to freeze a clean draft, false to enable editing.
     */
    fun setReadOnly(value: Boolean): EditResult {
        if (value == isReadOnly) return EditResult.NoChange
        if (pendingCheck != null || pendingSave != null || conflictingRevision != null || isDirty)
            return EditResult.Busy
        isReadOnly = value
        selection = null
        version = DraftVersion(version.number + 1)
        clearError()
        return EditResult.Applied
    }

    /**
     * Capture accepted data only. Persist outside Android saved instance state.
     *
     * @param objectId Stable application document ID.
     * @param spaceId Coordinate reference used for restore checks.
     */
    fun checkpoint(objectId: String, spaceId: String): EditorCheckpoint<P, A> = EditorCheckpoint(
        objectId, spaceId, baseRevision, baseline, geometry, selection,
        past, future, usedIds, nextId, isReadOnly
    )

    internal fun restoreState(snapshot: EditorCheckpoint<P, A>) {
        check(version.number == 0L && baseline === snapshot.baseline)
        usedIds.addAll(snapshot.reservedIds)
        nextId = snapshot.nextId
        past.addAll(snapshot.undo.takeLast(historyLimit))
        future.addAll(snapshot.redo.takeLast(historyLimit))
        install(snapshot.geometry, snapshot.selection)
        isReadOnly = snapshot.readOnly
    }

    /** Number of retained changes that can be undone once editing is enabled. */
    val undoCount get() = past.size
    /** Number of changes available for replay once editing is enabled. */
    val redoCount get() = future.size
    /** True when writable with no pending validation, save or conflict. */
    val canEdit get() = blocked() == null
    /** Whether [undo] is available now. */
    val canUndo get() = canEdit && past.isNotEmpty()
    /** Whether [redo] is available now. */
    val canRedo get() = canEdit && future.isNotEmpty()
    /** Whether a modified draft is available for final validation by [beginSave]. */
    val canSave get() = canEdit && isDirty
    /** Whether the selected vertex meets the structural deletion rules. Validation still applies. */
    val canRemove get(): Boolean {
        if (!canEdit) return false
        val id = (selection as? EditSelection.Vertex)?.id ?: return false
        val (pathIndex, index) = geometry.find(id) ?: return false
        val path = geometry.paths[pathIndex].vertices
        if (geometry.isPolygon) return path.size > 3
        return path.size > 2 && (index == 0 || index == path.lastIndex ||
            path[index - 1].point != path[index + 1].point)
    }

    private fun clearError() {
        errorMessage = null
        polygonIssue = null
    }

    private fun blocked(): EditResult? = when {
        conflictingRevision != null -> EditResult.Conflict
        isReadOnly || pendingCheck != null || pendingSave != null -> EditResult.Busy
        else -> null
    }

    private fun guard(expected: DraftVersion): EditResult? =
        if (expected !== version) EditResult.Stale else blocked()

    /**
     * Select a path, vertex or consecutive pair. Pass null to clear. Selection alone is not an edit.
     *
     * @param target Path, vertex or directed edge, or null to clear selection.
     */
    fun select(target: EditSelection?): EditResult {
        blocked()?.let { return it }
        if (!geometry.contains(target)) return EditResult.UnknownTarget
        if (polygonIssue != null) clearError()
        if (target == selection) return EditResult.NoChange
        selection = target
        return EditResult.Applied
    }

    /**
     * Commit the final position once, on release. Keep pointer previews outside this model.
     *
     * @param id Stable ID of the vertex to move.
     * @param point Proposed final coordinate.
     * @param expected Version captured at the start of the operation.
     */
    fun move(id: String, point: P, expected: DraftVersion = version): EditResult {
        guard(expected)?.let { return it }
        val (path, index) = geometry.find(id) ?: return EditResult.UnknownTarget
        val old = geometry.paths[path].vertices[index]
        if (point == old.point) {
            if (polygonIssue != null) clearError()
            return EditResult.NoChange
        }
        return propose(VertexChange(path, index, old, old.copy(point = point), selection))
    }

    /**
     * Insert exactly between the current neighbors. A closing edge is available only on rings.
     *
     * @param leftId Stable ID of the preceding vertex.
     * @param rightId Stable ID of the following vertex.
     * @param vertex New vertex with a previously unused ID.
     * @param expected Version captured at the start of the operation.
     */
    fun insertBetween(
        leftId: String, rightId: String, vertex: Vertex<P, A>, expected: DraftVersion = version
    ): EditResult {
        guard(expected)?.let { return it }
        val (path, left) = geometry.edge(leftId, rightId) ?: return EditResult.UnknownTarget
        if (vertex.id in usedIds) return EditResult.DuplicateId
        return propose(VertexChange(path, left + 1, null, vertex, selection))
    }

    /** Generate a fresh session-local ID for a new vertex without an external ID. */
    fun newVertexId(): String {
        var id: String
        do { id = "new/${nextId++}" } while (id in usedIds)
        return id
    }

    /**
     * Removing a vertex never removes its parent ring.
     *
     * @param id Stable ID of the vertex to delete.
     * @param expected Version captured at the start of the operation.
     */
    fun remove(id: String, expected: DraftVersion = version): EditResult {
        guard(expected)?.let { return it }
        val (path, index) = geometry.find(id) ?: return EditResult.UnknownTarget
        val old = geometry.paths[path].vertices[index]
        return propose(VertexChange(path, index, old, null, selection))
    }

    /** Remove the currently selected vertex, if any. */
    fun removeSelected(): EditResult {
        blocked()?.let { return it }
        val target = selection as? EditSelection.Vertex ?: return EditResult.UnknownTarget
        return remove(target.id)
    }

    internal fun inspectEdit(edit: RingEdit, point: P?, inserting: Boolean): PolygonIssue? {
        val current = geometry
        val space = checkNotNull(polygonSpace)
        val previous = projection
        val snapshot = if (previous?.geometry === current) previous
            else ProjectedPolygon(space, current).also { projection = it }
        return snapshot.inspect(edit, point, inserting)
    }

    private fun propose(change: VertexChange<P, A>): EditResult {
        val candidate = change.apply(geometry, forward = true)
        clearError()
        if (polygonSpace != null) {
            val edit = RingEdit(change.path, change.index, change.after == null)
            val issue = inspectEdit(edit, change.after?.point, change.before == null)
            if (issue != null) {
                polygonIssue = issue
                errorMessage = issue.kind.message
                return when (issue.kind) {
                    PolygonIssue.Kind.TooShort -> EditResult.TooFewVertices
                    PolygonIssue.Kind.Duplicate -> EditResult.DuplicatePoint
                    else -> EditResult.Rejected
                }
            }
        } else if (!candidate.isPolygon) {
            // A valid line can only acquire duplicates across the modified edges.
            val vertices = candidate.main.vertices
            if (vertices.size < 2) return EditResult.TooFewVertices
            val i = change.index
            if (i > 0 && i < vertices.size && vertices[i - 1].point == vertices[i].point ||
                change.after != null && i < vertices.lastIndex && vertices[i].point == vertices[i + 1].point
            ) return EditResult.DuplicatePoint
            lineSpace?.lineChangeIssue(candidate.main, change)?.let {
                errorMessage = it
                return EditResult.Rejected
            }
        } else {
            candidate.paths[change.path].structuralProblem(true)?.let { return it }
        }
        validate(candidate)?.let {
            errorMessage = it
            return EditResult.Rejected
        }
        if (deferValidation) {
            pendingCheck = EditCheck(candidate, change)
            return EditResult.Checking
        }
        return accept(change, candidate)
    }

    /**
     * Complete this exact validation, rejecting the candidate when [error] is non-null.
     *
     * @param check Exact outstanding validation token.
     */
    fun resolve(check: EditCheck<P, A>, error: String? = null): EditResult {
        if (pendingCheck !== check) return EditResult.Stale
        pendingCheck = null
        if (error != null) {
            errorMessage = error
            return EditResult.Rejected
        }
        return accept(check.change, check.candidate)
    }

    /** Abandon one validation while retaining the draft and both history stacks. */
    fun cancelCheck(): EditResult {
        if (pendingCheck == null) return EditResult.NoChange
        pendingCheck = null
        return EditResult.Applied
    }

    private fun accept(change: VertexChange<P, A>, candidate: EditGeometry<P, A>): EditResult {
        if (change.before == null) usedIds.add(checkNotNull(change.after).id)
        if (historyLimit > 0) {
            if (past.size == historyLimit) past.removeAt(0)
            past.add(change)
        }
        future.clear()
        return install(candidate, change.acceptedSelection())
    }

    // Removing a selected vertex keeps its ring active, including after redo.
    private fun VertexChange<P, A>.acceptedSelection(): EditSelection? = selection
        ?: polygonSpace?.let { EditSelection.Path(geometry.paths[path].id) }

    private fun install(next: EditGeometry<P, A>, selected: EditSelection?): EditResult {
        if (projection?.geometry !== next) projection = null
        geometry = next
        selection = selected
        version = DraftVersion(version.number + 1)
        isDirty = !baseline.sameVertices(next)
        clearError()
        return EditResult.Applied
    }

    /** Reverse one accepted operation and restore the previous selection. */
    fun undo(): EditResult {
        blocked()?.let { return it }
        if (past.isEmpty()) return EditResult.NoChange
        val change = past.removeAt(past.lastIndex)
        future.add(change)
        return install(change.apply(geometry, forward = false), change.previousSelection)
    }

    /** Reapply one undone operation, including the original vertex ID and metadata. */
    fun redo(): EditResult {
        blocked()?.let { return it }
        if (future.isEmpty()) return EditResult.NoChange
        val change = future.removeAt(future.lastIndex)
        past.add(change)
        return install(change.apply(geometry, forward = true), change.acceptedSelection())
    }

    /**
     * Cancel local work, even after history eviction. A conflict stays visible until the
     * application opens a fresh session. An in-flight write must be settled first.
     */
    fun discard(): EditResult {
        if (isReadOnly || pendingSave != null) return EditResult.Busy
        pendingCheck = null
        past.clear()
        future.clear()
        return install(baseline, null)
    }

    /** Reserve a single immutable write. Returns null while busy, clean or conflicted. */
    fun beginSave(): EditSave<P, A>? {
        if (!canSave) return null
        clearError()
        if (polygonSpace != null) {
            val issue = inspectRings(polygonSpace, geometry.paths.map { it.points })
            if (issue != null) {
                polygonIssue = issue
                errorMessage = issue.kind.message
                return null
            }
        }
        (lineSpace?.routeIssue(geometry.main.points) ?: validate(geometry))?.let {
            errorMessage = it
            return null
        }
        return EditSave(baseRevision, geometry).also {
            pendingSave = it
        }
    }

    /**
     * Acknowledge a successful conditional write and start a new history at that snapshot.
     *
     * @param save Outstanding save token.
     * @param newRevision Confirmed repository version.
     */
    fun saved(save: EditSave<P, A>, newRevision: Long): EditResult {
        if (pendingSave !== save) return EditResult.Stale
        pendingSave = null
        baseRevision = newRevision
        baseline = save.geometry
        past.clear()
        future.clear()
        return install(baseline, selection)
    }

    /**
     * Release a failed write for retry without dropping edits.
     *
     * @param save Outstanding save token.
     * @param error User-facing error for the rejected write.
     */
    fun saveFailed(save: EditSave<P, A>, error: String): EditResult {
        if (pendingSave !== save) return EditResult.Stale
        pendingSave = null
        errorMessage = error
        return EditResult.Rejected
    }

    /**
     * Handle a conditional write rejected by the repository, ignoring late replies to older writes.
     *
     * @param save Outstanding save token.
     * @param actualRevision Current repository version differing from the pending write.
     */
    fun saveConflict(save: EditSave<P, A>, actualRevision: Long): EditResult {
        if (pendingSave !== save) return EditResult.Stale
        require(actualRevision != save.baseRevision) { "Conflict needs a different source revision" }
        return sourceChanged(actualRevision)
    }

    /**
     * Report an external change to this object. Invalidates outstanding callbacks and freezes
     * the draft. Acknowledge the application's own successful write with [saved] instead.
     *
     * @param revision Repository version observed by the application.
     */
    fun sourceChanged(revision: Long): EditResult {
        if (conflictingRevision != null) return EditResult.Conflict
        if (revision == baseRevision) return EditResult.NoChange
        conflictingRevision = revision
        pendingCheck = null
        pendingSave = null
        clearError()
        return EditResult.Conflict
    }
}

/**
 * Convenience for plain coordinate lists. Supply a [Vertex] explicitly to persist a custom ID.
 *
 * @param leftId Stable ID of the preceding vertex.
 * @param rightId Stable ID of the following vertex.
 * @param point New coordinate for a vertex with an automatically assigned ID.
 * @param expected Version captured at the start of the operation.
 */
fun <P : Any> GeometryEditor<P, Unit>.insertBetween(
    leftId: String, rightId: String, point: P, expected: DraftVersion = version
): EditResult = insertBetween(leftId, rightId, Vertex(newVertexId(), point), expected)
