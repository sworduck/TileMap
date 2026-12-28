package dev.tilemap.editor

import dev.tilemap.MapSpace

/**
 * Portable data for one object and projection. Serialize in the application's storage.
 * Only immutable coordinates and attributes are supported. Neither pointer previews,
 * camera objects nor outstanding validation/write tickets belong to this snapshot.
 *
 * @param objectId Persistent application key, independent of a composition slot.
 * @param spaceId Stable coordinate reference. Change it when the underlying plan changes.
 * @param baseRevision Version of [baseline] in the repository.
 * @param baseline Last confirmed geometry, even after history has been trimmed.
 * @param geometry Last accepted draft.
 * @param selection Stable path, vertex or edge selection.
 * @param undo Older changes first. The next undo is at the end.
 * @param redo The next redo is at the end.
 * @param reservedIds Includes removed vertices and abandoned redo branches.
 * @param nextId Counter for locally generated IDs.
 * @param readOnly True for the viewer.
 */
class EditorCheckpoint<P : Any, A>(
    val objectId: String,
    val spaceId: String,
    val baseRevision: Long,
    val baseline: EditGeometry<P, A>,
    val geometry: EditGeometry<P, A> = baseline,
    val selection: EditSelection? = null,
    undo: Collection<VertexChange<P, A>> = emptyList(),
    redo: Collection<VertexChange<P, A>> = emptyList(),
    reservedIds: Collection<String> = geometry.paths.flatMap { path -> path.vertices.map { it.id } },
    val nextId: Long = 0,
    val readOnly: Boolean = false
) {
    /** Saved undo stack. The last entry is the next change to undo. */
    val undo: List<VertexChange<P, A>> = SnapshotList(undo)
    /** Saved redo stack. The last entry is the next change to reapply. */
    val redo: List<VertexChange<P, A>> = SnapshotList(redo)
    /** IDs already allocated by the session, including deleted vertices. */
    val reservedIds: List<String> = SnapshotList(reservedIds)

    init {
        require(objectId.isNotBlank() && spaceId.isNotBlank() && nextId >= 0)
    }

    /**
     * Snapshot to write atomically after the store has compared the expected revision.
     *
     * @param newRevision New version confirmed by storage, different from the previous base.
     */
    fun committed(newRevision: Long): EditorCheckpoint<P, A> {
        require(newRevision != baseRevision)
        return EditorCheckpoint(objectId, spaceId, newRevision, geometry,
            reservedIds = reservedIds, nextId = nextId, readOnly = true)
    }

    /**
     * Recreate a session for [expectedId] and [space]. Obtain [currentRevision] from the
     * source of truth. A mismatch leaves the local draft visible but frozen. [historyLimit]
     * bounds the retained steps. [deferValidation] and [validate] apply to new edits.
     * The restored model also enforces [space] on subsequent commands and saves.
     * Recheck the stored history on a worker for large objects before exposing it to the UI.
     */
    fun restore(
        expectedId: String,
        space: MapSpace<P>,
        currentRevision: Long,
        historyLimit: Int = 64,
        deferValidation: Boolean = false,
        validate: (EditGeometry<P, A>) -> String? = { null }
    ): GeometryEditor<P, A> {
        require(expectedId == objectId && space.id == spaceId) { "Different object or projection" }
        val ids = reservedIds.toSet()
        fun checkShape(value: EditGeometry<P, A>) {
            require(value.isPolygon == baseline.isPolygon && value.paths.size == baseline.paths.size)
            value.checked()
            for ((i, path) in value.paths.withIndex()) {
                require(path.id == baseline.paths[i].id)
                for (vertex in path.vertices) require(vertex.id in ids)
                if (!value.isPolygon) {
                    require(space.routeIssue(path.points) == null) { "Invalid stored line" }
                }
            }
            if (value.isPolygon) require(inspectRings(space, value.paths.map { it.points }) == null)
        }
        checkShape(baseline)
        checkShape(geometry)
        require(!readOnly || baseline.sameVertices(geometry) && selection == null)
        require(geometry.contains(selection))
        fun checkStack(stack: List<VertexChange<P, A>>, forward: Boolean) {
            var cursor = geometry
            for (step in stack.asReversed()) {
                require(step.before != null || step.after != null)
                if (step.before != null && step.after != null) require(step.before.id == step.after.id)
                val next = step.apply(cursor, forward)
                checkShape(next)
                require((if (forward) cursor else next).contains(step.previousSelection))
                cursor = next
            }
        }
        checkStack(undo, false)
        checkStack(redo, true)
        val editor = if (geometry.isPolygon) {
            GeometryEditor(baseline, baseRevision, historyLimit, deferValidation, space, validate)
        } else {
            GeometryEditor(baseline, space, baseRevision, historyLimit, deferValidation, validate)
        }
        editor.restoreState(this)
        editor.sourceChanged(currentRevision)
        return editor
    }
}
