package dev.tilemap.editor

/**
 * One immutable sample. Keep [id] stable across moves and store domain data (e.g. time and
 * elevation) in [attributes]. Both [point] and [attributes] must be immutable values.
 */
data class Vertex<P : Any, A>(val id: String, val point: P, val attributes: A) {
    init { require(id.isNotBlank()) { "Blank vertex ID" } }
}

/**
 * A vertex without application attributes.
 *
 * @param id Unique stable vertex ID.
 * @param point Immutable coordinate.
 */
fun <P : Any> Vertex(id: String, point: P): Vertex<P, Unit> = Vertex(id, point, Unit)

// Don't expose a MutableList by upcasting it to List. Snapshots can outlive an edit or a save.
internal class SnapshotList<T> private constructor(private val values: ArrayList<T>) : AbstractList<T>() {
    constructor(items: Collection<T>) : this(ArrayList(items))

    // The new backing store never escapes as a MutableList. One bulk copy per delta.
    fun changed(index: Int, replacement: T?, inserting: Boolean): SnapshotList<T> {
        val copy = if (inserting) ArrayList<T>(size + 1).apply { addAll(values) } else ArrayList(values)
        when {
            replacement == null -> copy.removeAt(index)
            inserting -> copy.add(index, replacement)
            else -> copy[index] = replacement
        }
        return SnapshotList(copy)
    }
    override val size get() = values.size
    override fun get(index: Int) = values[index]
}

/**
 * An ordered line or ring. Both the path ID and the vertex IDs belong to the input model.
 * A ring omits its closing copy. On import, only an exact copy of the first vertex is stripped.
 */
class VertexPath<P : Any, A> private constructor(
    val id: String, private val snapshot: SnapshotList<Vertex<P, A>>,
    private val moveBase: Any? = null, private val movedIndex: Int = -1
) {
    /**
     * Creates a path with its own snapshot of the ordered vertex list.
     *
     * @param id Stable non-blank path identifier.
     * @param vertices Vertices in drawing order. Later list mutations do not change this path.
     */
    constructor(id: String, vertices: List<Vertex<P, A>>) : this(id, SnapshotList(vertices))

    init { require(id.isNotBlank()) { "Blank path ID" } }
    /** Immutable ordered vertices, with their IDs and attributes. */
    val vertices: List<Vertex<P, A>> = snapshot

    // A token identifies exactly one immutable input. Never retain a chain of old paths.
    private val version = Any()

    internal fun changed(index: Int, replacement: Vertex<P, A>?, inserting: Boolean): VertexPath<P, A> {
        val next = snapshot.changed(index, replacement, inserting)
        return if (replacement != null && !inserting) VertexPath(id, next, version, index)
        else VertexPath(id, next)
    }

    internal fun movedIndexSince(base: VertexPath<*, *>): Int =
        if (moveBase === base.version) movedIndex else -1

    internal fun indexOfVertex(id: String): Int {
        if (movedIndex >= 0 && vertices[movedIndex].id == id) return movedIndex
        return vertices.indexOfFirst { it.id == id }
    }

    /** Coordinates in vertex order, without duplicating the first point of a ring. */
    val points: List<P> = object : AbstractList<P>() {
        override val size get() = this@VertexPath.vertices.size
        override fun get(index: Int) = this@VertexPath.vertices[index].point
    }

    internal fun openRing(): VertexPath<P, A> =
        if (vertices.size > 1 && vertices.first() == vertices.last()) VertexPath(id, vertices.dropLast(1))
        else this
}

/**
 * Immutable geometry of one line or one polygon. Path zero is the line or the outer ring.
 * Vertex IDs must be unique throughout this geometry, including all holes.
 * Only structural invariants are checked here. Validate topology in the application's projection.
 */
class EditGeometry<P : Any, A> private constructor(
    val isPolygon: Boolean,
    paths: List<VertexPath<P, A>>
) {
    /** The line, or the outer ring followed by its holes. */
    val paths: List<VertexPath<P, A>> = SnapshotList(paths)
    /** The line or outer polygon ring. */
    val main get() = paths.first()
    /** Interior rings in input order. Empty for a line. */
    val holes: List<VertexPath<P, A>> = this.paths.subList(1, this.paths.size)

    internal fun replacing(index: Int, path: VertexPath<P, A>): EditGeometry<P, A> =
        EditGeometry(isPolygon, paths.toMutableList().also { it[index] = path })

    internal fun sameVertices(other: EditGeometry<P, A>): Boolean =
        paths.indices.all { i -> paths[i] === other.paths[i] || paths[i].vertices == other.paths[i].vertices }

    internal fun find(id: String): Pair<Int, Int>? {
        paths.forEachIndexed { path, ring ->
            val index = ring.indexOfVertex(id)
            if (index >= 0) return path to index
        }
        return null
    }

    internal fun edge(left: String, right: String): Pair<Int, Int>? {
        val location = find(left) ?: return null
        val vertices = paths[location.first].vertices
        val next = location.second + 1
        if (next == vertices.size && !isPolygon) return null
        return location.takeIf { vertices[next % vertices.size].id == right }
    }

    internal fun checked(): EditGeometry<P, A> {
        val pathIds = mutableSetOf<String>()
        val vertexIds = mutableSetOf<String>()
        for (path in paths) {
            require(pathIds.add(path.id)) { "Duplicate path ID: ${path.id}" }
            for (vertex in path.vertices) {
                require(vertexIds.add(vertex.id)) { "Duplicate vertex ID: ${vertex.id}" }
            }
            val problem = path.structuralProblem(isPolygon)
            require(problem == null) { "Invalid path ${path.id}: $problem" }
        }
        return this
    }

    /** Build a line or a polygon from coordinates or stable application vertices. */
    companion object {
        /**
         * Preserve application IDs, metadata and repeated visits, including returns to the start.
         *
         * @param path Ordered samples with stable vertex IDs.
         */
        fun <P : Any, A> line(path: VertexPath<P, A>): EditGeometry<P, A> =
            EditGeometry(false, listOf(path)).checked()

        /**
         * Preserve application IDs and attributes. Supply each ring once, in traversal order.
         *
         * @param outer Exterior ring in traversal order.
         * @param holes Interior rings in traversal order.
         */
        fun <P : Any, A> polygon(
            outer: VertexPath<P, A>, holes: List<VertexPath<P, A>> = emptyList()
        ): EditGeometry<P, A> =
            EditGeometry(true, listOf(outer.openRing()) + holes.map { it.openRing() }).checked()

        /**
         * Assign local IDs once. Use the VertexPath overload for IDs stable across imports.
         *
         * @param points Ordered coordinates for a line with generated IDs.
         */
        fun <P : Any> line(points: List<P>): EditGeometry<P, Unit> =
            line(numbered("line", points))

        /**
         * Assign local IDs and remove one optional closing point per ring.
         *
         * @param outer Exterior ring in traversal order.
         * @param holes Interior rings in traversal order.
         */
        fun <P : Any> polygon(outer: List<P>, holes: List<List<P>> = emptyList()): EditGeometry<P, Unit> =
            polygon(numbered("outer", outer, true), holes.mapIndexed { i, ring -> numbered("hole/$i", ring, true) })

        private fun <P : Any> numbered(id: String, input: List<P>, ring: Boolean = false): VertexPath<P, Unit> {
            val points = if (ring && input.size > 1 && input.first() == input.last()) input.dropLast(1) else input
            return VertexPath(id, points.mapIndexed { i, point -> Vertex("$id/$i", point) })
        }
    }
}

/** Result of a model command. Checking means a candidate awaits explicit validation. The UI owns localization and error presentation. */
enum class EditResult {
    /** The editor accepted the operation. */
    Applied,
    /** A validation result is pending. The proposed change has not been committed yet. */
    Checking,
    /** The requested path, vertex or edge could not be found. */
    UnknownTarget,
    /** An identifier is already in use. */
    DuplicateId,
    /** The operation would leave too few vertices for the geometry. */
    TooFewVertices,
    /** The operation would create a duplicate point. */
    DuplicatePoint,
    /** Validation, an application rule or a save operation rejected the change. */
    Rejected,
    /** The editor cannot accept this action now, for example while saving or in read-only mode. */
    Busy,
    /** The stored revision conflicts with the draft. Resolve the conflict before editing further. */
    Conflict,
    /** The result or command belongs to an outdated revision or operation. */
    Stale,
    /** The operation did not change the editor. */
    NoChange
}

internal fun <P : Any, A> VertexPath<P, A>.structuralProblem(closed: Boolean): EditResult? {
    if (vertices.size < (if (closed) 3 else 2)) return EditResult.TooFewVertices
    if (closed) {
        val seen = mutableSetOf<P>()
        for (v in vertices) if (!seen.add(v.point)) return EditResult.DuplicatePoint
    } else {
        for (i in 1 until vertices.size) {
            if (vertices[i-1].point == vertices[i].point) return EditResult.DuplicatePoint
        }
    }
    return null
}
