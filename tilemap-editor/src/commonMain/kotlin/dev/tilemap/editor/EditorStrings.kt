package dev.tilemap.editor

import androidx.compose.runtime.compositionLocalOf

/**
 * Text used by the built-in screens, toolbar, handles and placement controls.
 * Override the entries you need and provide one instance with [LocalEditorStrings].
 * All displayed indices are one-based. Preserve useful accessible names in translations.
 * Application validation messages remain the responsibility of the caller.
 */
open class EditorStrings {
    /** Undo the most recent edit. */
    open val undo: String get() = "Undo"
    /** Reapply the most recently undone edit. */
    open val redo: String get() = "Redo"
    /** Leave the editor. */
    open val cancel: String get() = "Cancel"
    /** Switch from drawing to vertex editing. */
    open val review: String get() = "Review"
    /** Accept the current geometry. */
    open val done: String get() = "Done"
    /** Select the preceding vertex. */
    open val previous: String get() = "Previous"
    /** Select the following vertex. */
    open val next: String get() = "Next"
    /** Move the selected point using the reticle. */
    open val target: String get() = "Target"
    /** Insert a vertex next to the selection. */
    open val insert: String get() = "Insert"
    /** Remove the selected vertex. */
    open val delete: String get() = "Delete"
    /** Discard the active reticle preview. */
    open val cancelTarget: String get() = "Cancel target"
    /** Accept the point under the reticle. */
    open val confirmTarget: String get() = "Confirm"
    /** Select the outer polygon ring. */
    open val outline: String get() = "Outline"
    /** Instructions while moving the map under the reticle. */
    open val picking: String get() = "Move the map to position the selected point"
    /** Instructions after selecting a vertex. */
    open val selected: String get() = "Drag the selected point or use the target"
    /** Warning for a position duplicating an existing point. */
    open val differentPoint: String get() = "Choose a different point"
    /** Warning for a position outside the projection. */
    open val outsideMap: String get() = OUTSIDE_MAP
    /** Warning for a route crossing the antimeridian. */
    open val splitRoute: String get() = SPLIT_ROUTE
    /** Warning when repeating a vertex to close a ring. */
    open val repeatedPoint: String get() = "This point already exists. Use Review to close the ring"
    /** Validation message for a line with fewer than two vertices. */
    open val lineTooShort: String get() = "A line needs at least two points"
    /** Validation message for coincident neighbors. */
    open val adjacentPoints: String get() = "Adjacent points must be different"
    /** Fallback message for a rejected operation. */
    open val rejected: String get() = "Choose another position"

    /** Label for the hole at one-based [number]. */
    open fun hole(number: Int): String = "Hole $number"
    /** Accessible name of vertex [number]. */
    open fun vertex(number: Int): String = "Vertex $number"
    /** Accessible name of the midpoint following vertex [number]. */
    open fun insertAfter(number: Int): String = "Insert after vertex $number"
    /** Status for [count] points before review, including the required [minimum]. */
    open fun drawing(count: Int, minimum: Int): String = "Tap to add points · $count / $minimum minimum"
    /** Status for the active path with [count] vertices. */
    open fun editing(count: Int): String = "Drag a point or tap to select · $count points"
    /** Shown when removing a point would violate [minimum]. */
    open fun keepPoints(minimum: Int): String = "Keep at least $minimum points"
    /** Localize a topology failure by [kind]. */
    open fun polygonIssue(kind: PolygonIssue.Kind): String = kind.message
}

internal val englishEditorStrings = EditorStrings()

/** Supply application translations without changing the document key or resetting its history. */
val LocalEditorStrings = compositionLocalOf { englishEditorStrings }
