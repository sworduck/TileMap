package dev.tilemap.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import dev.tilemap.*
import kotlinx.coroutines.flow.first

/**
 * Draw or edit one line. Pass [source] and receive an immutable snapshot in [onDone].
 * Omit [initialPoints] to draw by tapping. Review starts a fresh undo history.
 * [modifier] must provide bounded space. [sessionKey] identifies the opening values.
 * Change it to reopen, including after Done. Pass [camera] to own framing, [layer] for
 * custom styling and handles, or [onCancel] to leave without emitting a result.
 * [sessionKey] defaults to the source ID. Pass a stable document key to keep the draft
 * across compatible base switches. A change of Web Mercator tile size or zoom range keeps edits.
 * Pixel maps require matching IDs and dimensions. Custom spaces require the same ID and grid.
 * The draft lives in composition. For persistence use [rememberLineEditing] with a screen model.
 */
@Composable
fun <P : Any> LineEditorMap(
    source: TileSource<P>,
    initialPoints: List<P> = emptyList(),
    modifier: Modifier = Modifier,
    sessionKey: Any = source.id,
    camera: TileMapState<P>? = null,
    onCancel: (() -> Unit)? = null,
    layer: MapScope<P>.(PathEditorState<P, Unit>) -> Unit = { lineEditor(it) },
    onDone: (List<P>) -> Unit
) {
    EditorMap(source, initialPoints, emptyList(), false, modifier, sessionKey, camera, onCancel, layer) {
        onDone(it.main.points)
    }
}

/**
 * Edit [outer] with existing [holes] or omit both to draw a shell on [source].
 * [onDone] returns an open shell and open holes, without duplicated closing points.
 * [modifier] must provide bounded space. Change [sessionKey] to replace the opening values.
 * [sessionKey] defaults to the source ID. A stable document key retains edits, ring selection
 * and history across compatible bases. Zoom range and tile size can change on Web Mercator maps.
 * Pixel maps require matching IDs and dimensions. Custom spaces require the same ID and grid.
 * Pass [camera] to own framing, [layer] to customize polygons and grips, and [onCancel]
 * to leave without emitting a result. The draft lives in composition. For persistence use
 * [rememberPolygonEditing] with a screen model. Saving is always the caller's responsibility.
 */
@Composable
fun <P : Any> PolygonEditorMap(
    source: TileSource<P>,
    outer: List<P> = emptyList(),
    holes: List<List<P>> = emptyList(),
    modifier: Modifier = Modifier,
    sessionKey: Any = source.id,
    camera: TileMapState<P>? = null,
    onCancel: (() -> Unit)? = null,
    layer: MapScope<P>.(PathEditorState<P, Unit>) -> Unit = { polygonEditor(it) },
    onDone: (outer: List<P>, holes: List<List<P>>) -> Unit
) {
    EditorMap(source, outer, holes, true, modifier, sessionKey, camera, onCancel, layer) {
        onDone(it.main.points, it.holes.map { ring -> ring.points })
    }
}

@Composable
private fun <P : Any> EditorMap(
    source: TileSource<P>, initial: List<P>, holes: List<List<P>>, polygon: Boolean,
    modifier: Modifier, sessionKey: Any, suppliedCamera: TileMapState<P>?, onCancel: (() -> Unit)?,
    layer: MapScope<P>.(PathEditorState<P, Unit>) -> Unit, onDone: (EditGeometry<P, Unit>) -> Unit
) = key(sessionKey, source.space.documentDomain, polygon) {
    val strings = LocalEditorStrings.current
    val space = source.space
    val draft = remember { EditorDraft(space, polygon, initial, holes) }
    val camera = suppliedCamera ?: rememberTileMapState(
        space.unproject(UnitPoint(0.5, 0.5)), space.grid.zoomRange.first.toDouble()
    )
    val model = draft.model
    // The document survives a base replacement. A gesture belongs to the old map binding:
    // detach it so a late release or reticle confirmation cannot edit the retained draft.
    val state = key(source.id, source.revision, source.space.grid) {
        when {
            model == null -> null
            polygon -> rememberPolygonEditing(model, camera, draft::report)
            else -> rememberLineEditing(model, camera, draft::report)
        }
    }
    // Frame only the imported snapshot. Review, undo and changes of selection keep the viewport.
    val bounds = remember {
        model?.geometry?.main?.points?.let { space.routeBounds(it) }
            ?: MapBounds(space.unproject(UnitPoint(0.0, 0.0)), space.unproject(UnitPoint(1.0, 1.0)))
    }
    var framed by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val padding = with(LocalDensity.current) { minOf(32.dp, (minOf(size.width, size.height) / 6).toDp()) }
    if (suppliedCamera == null && !framed && size != IntSize.Zero) {
        LaunchedEffect(camera, bounds, size, space.grid) {
            // The old map can detach between composition and this effect. Wait for
            // the replacement grid, and do not steal the camera back from a picker.
            snapshotFlow { camera.currentSpace?.grid }.first { it == space.grid }
            if (state?.inProgress == true) {
                framed = true
                return@LaunchedEffect
            }
            if (camera.isReady) {
                camera.fitBounds(bounds, if (model == null) 0.dp else padding)
                framed = true
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val controlsHeight = maxHeight * 0.5f
        Column(Modifier.fillMaxSize()) {
            TileMap(source, Modifier.weight(1f).fillMaxWidth().onSizeChanged { size = it }, camera,
                onMapClick = { point ->
                    if (state == null) draft.append(point)
                    else if (state.canAct) draft.report(state.selectPath(state.path.id))
                }) {
                if (state != null) layer(state)
                else {
                    val points = draft.points
                    if (points.size >= 2) polyline("drawing", points)
                    points.lastOrNull()?.let { marker("last", it) }
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = controlsHeight).background(Color.White)
                    .verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val error = if (state?.inProgress == true) state.previewIssue?.kind?.let(strings::polygonIssue)
                    else draft.message(strings)
                val status = when {
                    state == null -> strings.drawing(draft.points.size, draft.minimum)
                    state.isPicking -> strings.picking
                    state.selectedId != null -> strings.selected
                    else -> strings.editing(state.path.vertices.size)
                }
                BasicText(error ?: status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = TextStyle(if (error == null) Color(0xFF17324D) else Color(0xFFAC2339), 14.sp))
                when {
                    draft.invalidInput -> if (onCancel != null) Row { EditorButton(strings.cancel, run = onCancel) }
                    state == null -> ActionRows(
                        EditorAction(strings.undo, draft.points.isNotEmpty()) { draft.undo() },
                        EditorAction(strings.redo, draft.canRedo) { draft.redo() },
                        onCancel?.let { EditorAction(strings.cancel, run = it) },
                        EditorAction(strings.review, draft.points.size >= draft.minimum, primary = true) { draft.review() }
                    )
                    else -> EditorToolbar(state, onCancel = onCancel) { onDone(state.editor.geometry) }
                }
            }
        }
    }
}

private val buttons = Arrangement.spacedBy(6.dp)

/**
 * Optional controls for [state] with a ring selector, keyboard-accessible vertex selection
 * and guarded history commands. [modifier] applies to the column. [onCancel] requests exit.
 * [onDone] confirms the current snapshot, even when clean. It does not persist changes.
 * Actions wrap on narrow screens or at large font scales. In a bounded panel, allow vertical scrolling.
 */
@Composable
fun <P : Any, A> EditorToolbar(
    state: PathEditorState<P, A>,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    onDone: () -> Unit
) {
    val strings = LocalEditorStrings.current
    val ready = state.canAct
    val selected = state.selectedId != null
    Column(modifier, verticalArrangement = buttons) {
        if (state.isPicking) {
            Row { EditorButton(strings.cancelTarget) { state.cancel() } }
        } else {
            val paths = state.editor.geometry.paths
            if (paths.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = buttons) {
                paths.forEachIndexed { i, ring ->
                    Row(Modifier.width(104.dp)) {
                        EditorButton(if (i == 0) strings.outline else strings.hole(i), ready, chosen = state.pathIndex == i) {
                            state.selectPath(ring.id)
                        }
                    }
                }
            }
            ActionRows(
                EditorAction(strings.previous, ready) { state.selectAdjacent(false) },
                EditorAction(strings.next, ready) { state.selectAdjacent(true) },
                EditorAction(strings.target, ready && selected) { state.pickSelected() },
                EditorAction(strings.insert, ready && selected) { state.insertNextToSelected() },
                EditorAction(strings.delete, state.canRemove) { state.removeSelected() }
            )
            ActionRows(
                EditorAction(strings.undo, state.canUndo) { state.undo() },
                EditorAction(strings.redo, state.canRedo) { state.redo() },
                onCancel?.let { EditorAction(strings.cancel, !state.inProgress, run = it) },
                EditorAction(strings.done, ready, primary = true) { if (state.canAct) onDone() }
            )
        }
    }
}

private class EditorAction(
    val text: String, val enabled: Boolean = true, val primary: Boolean = false, val run: () -> Unit
)

// Keep all actions reachable on narrow maps. The built-in screen scrolls vertically.
internal fun editorColumns(width: Dp, fontScale: Float, count: Int): Int {
    if (!width.value.isFinite()) return count
    val minimum = maxOf(48.dp, 64.dp * fontScale)
    val capacity = ((width + 6.dp) / (minimum + 6.dp)).toInt().coerceIn(1, count)
    val rows = (count + capacity - 1) / capacity
    return (count + rows - 1) / rows
}

@Composable
private fun ActionRows(vararg entries: EditorAction?) {
    val actions = entries.filterNotNull()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = editorColumns(maxWidth, LocalDensity.current.fontScale, actions.size)
        Column(verticalArrangement = buttons) {
            for (group in actions.chunked(columns)) Row(horizontalArrangement = buttons) {
                for (action in group) {
                    EditorButton(action.text, action.enabled, action.primary, run = action.run)
                }
            }
        }
    }
}
