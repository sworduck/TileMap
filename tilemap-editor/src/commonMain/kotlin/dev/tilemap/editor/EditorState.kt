package dev.tilemap.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.tilemap.*

/**
 * Open a line and attach it to a map using the same [source] and [camera] as TileMap.
 * [key] identifies a session. Opening values [initialPoints], [baseRevision] and [historyLimit]
 * are read once per key and coordinate domain. Use a document key to retain accepted edits
 * when [source] changes. A different source ID or revision cancels transient gestures.
 * [validate] is a synchronous application rule applied after projection checks.
 * [onResult] reports handle and history actions. Programmatic selection only returns a result.
 * For persistent IDs or a ViewModel use [rememberLineEditing] with an existing model.
 */
@Composable
fun <P : Any> rememberLineEditorState(
    key: Any,
    source: TileSource<P>,
    camera: TileMapState<P>,
    initialPoints: List<P>,
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    validate: (EditGeometry<P, Unit>) -> String? = { null },
    onResult: (EditResult) -> Unit = {}
): PathEditorState<P, Unit> {
    val editor = rememberLineEditor(key, initialPoints, source.space, baseRevision, historyLimit, validate = validate)
    return key(source.id, source.revision, source.space.grid) { rememberLineEditing(editor, camera, onResult) }
}

/**
 * Open a polygon in [source]'s projection and bind to the same [camera] as TileMap.
 * [key] identifies a session. [outer], [holes], [baseRevision] and [historyLimit] are
 * opening values. Compatible base switches keep edits and cancel transient gestures.
 * Preflight untrusted rings with [validatePolygon] before calling.
 * [validate] supplies an additional synchronous rule. [onResult] reports handle and toolbar
 * commands except programmatic selection. For a ViewModel use [rememberPolygonEditing].
 */
@Composable
fun <P : Any> rememberPolygonEditorState(
    key: Any,
    source: TileSource<P>,
    camera: TileMapState<P>,
    outer: List<P>,
    holes: List<List<P>> = emptyList(),
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    validate: (EditGeometry<P, Unit>) -> String? = { null },
    onResult: (EditResult) -> Unit = {}
): PathEditorState<P, Unit> {
    val editor = rememberPolygonEditor(key,
        outer, holes, baseRevision, historyLimit, space = source.space, validate = validate)
    return key(source.id, source.revision, source.space.grid) { rememberPolygonEditing(editor, camera, onResult) }
}
