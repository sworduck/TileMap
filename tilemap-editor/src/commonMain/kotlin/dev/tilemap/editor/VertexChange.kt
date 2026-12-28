package dev.tilemap.editor

/** UI targets always use stable IDs. Edge direction follows the path, including ring closure. */
sealed interface EditSelection {
    /** Focus the whole path with stable [id]. */
    data class Path(val id: String) : EditSelection
    /** Select the vertex with stable [id], even after a neighboring insertion. */
    data class Vertex(val id: String) : EditSelection
    /** Select the directed edge from [leftId] to its successor [rightId]. */
    data class Edge(val leftId: String, val rightId: String) : EditSelection
}

internal fun EditGeometry<*, *>.contains(target: EditSelection?): Boolean = when (target) {
    null -> true
    is EditSelection.Path -> paths.any { it.id == target.id }
    is EditSelection.Vertex -> find(target.id) != null
    is EditSelection.Edge -> edge(target.leftId, target.rightId) != null
}

// Only the linear history of one draft uses offsets. No index ever escapes into the UI.
// One delta retains at most two immutable vertices, even for a very long track.
/**
 * A reversible delta inside a checkpoint. Its offsets only apply to that history branch.
 *
 * @property path Zero-based path index in this history branch.
 * @property index Vertex offset in the affected path.
 * @property before Old vertex, or null for insertion.
 * @property after New vertex, or null for deletion.
 * @property previousSelection Selection to restore on undo.
 */
class VertexChange<P : Any, A>(
    val path: Int,
    val index: Int,
    val before: Vertex<P, A>?,
    val after: Vertex<P, A>?,
    val previousSelection: EditSelection?
) {
    /** Selection after the change, or null when a vertex was removed. */
    val selection = after?.let { EditSelection.Vertex(it.id) }

    internal fun apply(geometry: EditGeometry<P, A>, forward: Boolean): EditGeometry<P, A> {
        val source = geometry.paths[path]
        val old = if (forward) before else after
        val new = if (forward) after else before
        if (old != null) check(source.vertices[index] == old)
        return geometry.replacing(path, source.changed(index, new, old == null))
    }
}
