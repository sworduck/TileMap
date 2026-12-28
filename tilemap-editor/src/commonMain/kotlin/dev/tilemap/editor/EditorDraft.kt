package dev.tilemap.editor

import androidx.compose.runtime.*
import dev.tilemap.*

/**
 * Staging area before the first valid geometry. Never put an incomplete path into
 * GeometryEditor or draw it as a polygon. A successful review starts the edit history.
 */
internal class EditorDraft<P : Any>(
    private val space: MapSpace<P>,
    val polygon: Boolean,
    initial: List<P>,
    holes: List<List<P>>
) {
    val minimum = if (polygon) 3 else 2
    var points by mutableStateOf<List<P>>(emptyList())
        private set
    private val future = mutableStateListOf<P>()
    val canRedo get() = future.isNotEmpty()
    var model by mutableStateOf<GeometryEditor<P, Unit>?>(null)
        private set
    // Programmatic navigation returns its result directly. Keep feedback local to the
    // selection that caused it without sending extra events to existing handle listeners.
    private class Failure(val text: EditorStrings.() -> String, val selection: EditSelection?)
    private var failure by mutableStateOf<Failure?>(null)
    val message: String? get() = message(englishEditorStrings)
    fun message(strings: EditorStrings): String? =
        failure?.takeIf { model?.selection === it.selection }?.text?.invoke(strings)

    private fun feedback(text: (EditorStrings.() -> String)?) {
        failure = text?.let { Failure(it, model?.selection) }
    }

    private fun coordinateError(error: String?): EditorStrings.() -> String = when (error) {
        SPLIT_ROUTE -> ({ splitRoute })
        OUTSIDE_MAP -> ({ outsideMap })
        else -> ({ error ?: rejected })
    }
    val invalidInput: Boolean

    init {
        invalidInput = (initial.isNotEmpty() || holes.isNotEmpty()) && !open(initial, holes)
    }

    fun append(point: P) {
        if (model != null || invalidInput) return
        val previous = points.lastOrNull()
        feedback(when {
            !space.acceptsPoint(point) -> ({ outsideMap })
            previous == point -> ({ differentPoint })
            previous != null && !space.fitsSegment(previous, point) -> ({ splitRoute })
            polygon && point in points -> ({ repeatedPoint })
            else -> null
        })
        if (message == null) {
            future.clear()
            points = points + point
        }
    }

    fun undo() {
        if (model != null || points.isEmpty()) return
        future.add(points.last())
        points = points.dropLast(1)
        feedback(null)
    }

    fun redo() {
        if (model != null || !canRedo) return
        points = points + future.removeAt(future.lastIndex)
        feedback(null)
    }

    fun review(): Boolean {
        if (model != null || invalidInput || points.size < minimum) return false
        if (!open(points, emptyList())) return false
        points = emptyList()
        future.clear()
        return true
    }

    private fun open(input: List<P>, holes: List<List<P>>): Boolean {
        feedback(when {
            polygon -> validatePolygon(space, input, holes)?.kind?.let { kind -> { polygonIssue(kind) } }
            input.size < 2 -> ({ lineTooShort })
            input.indices.any { it > 0 && input[it - 1] == input[it] } -> ({ adjacentPoints })
            else -> null
        })
        if (message != null) return false
        model = if (polygon) {
            GeometryEditor(EditGeometry.polygon(input, holes), polygonSpace = space)
        } else {
            val line = EditGeometry.line(input)
            try {
                GeometryEditor(line, lineSpace = space)
            } catch (invalid: IllegalArgumentException) {
                feedback(coordinateError(invalid.message))
                return false
            }
        }
        return true
    }

    fun report(result: EditResult) {
        feedback(when (result) {
            EditResult.DuplicatePoint -> ({ differentPoint })
            EditResult.TooFewVertices -> ({ keepPoints(minimum) })
            EditResult.Rejected -> model?.polygonIssue?.kind?.let { kind -> { polygonIssue(kind) } }
                ?: coordinateError(model?.errorMessage)
            else -> null
        })
    }
}
