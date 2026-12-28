package dev.tilemap.editor

import dev.tilemap.MapSpace
import dev.tilemap.PixelSpace
import dev.tilemap.WebMercatorSpace
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

// Map zoom levels describe the tile pyramid. Only the document's coordinate domain
// decides whether it is safe to keep its history. Custom projections keep strict grid keys.
private data class PixelDomain(val id: String, val width: Int, val height: Int)
private data class CustomDomain(val id: String, val grid: dev.tilemap.TileGrid)

internal val MapSpace<*>.documentDomain: Any get() = when (this) {
    is WebMercatorSpace -> WebMercatorSpace::class
    is PixelSpace -> PixelDomain(id, grid.widthPx, grid.heightPx)
    else -> CustomDomain(id, grid)
}

internal fun MapSpace<*>.supportsDocument(other: MapSpace<*>): Boolean =
    this === other || documentDomain == other.documentDomain

/**
 * Remember one editor for [key]. Use a new key on explicit reopen, including after a conflict.
 * [initial], [baseRevision], [historyLimit] and [deferValidation] are opening parameters.
 * [polygonSpace] enables validation in the drawing projection for this document. A change of coordinate domain opens a new document.
 * Report later external updates explicitly with [GeometryEditor.sourceChanged].
 * [validate] always uses the current callback. For retention across activity recreation
 * own a [GeometryEditor] in the screen model instead.
 */
@Composable
fun <P : Any, A> rememberGeometryEditor(
    key: Any,
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    deferValidation: Boolean = false,
    validate: (EditGeometry<P, A>) -> String? = { null },
    polygonSpace: MapSpace<P>? = null,
    initial: () -> EditGeometry<P, A>
): GeometryEditor<P, A> {
    val latest = rememberUpdatedState(validate)
    return remember(key, polygonSpace?.documentDomain) {
        GeometryEditor(initial(), baseRevision, historyLimit, deferValidation, polygonSpace) { latest.value(it) }
    }
}

/**
 * Start with a structural line. Use the overload with a map space for coordinate checks. [key] identifies an editing session, [initialPoints] and
 * [baseRevision] are read on open. Use [historyLimit] to bound reversible operations.
 * [validate] can reject an edit synchronously or use [deferValidation] for a worker.
 */
@Composable
fun <P : Any> rememberLineEditor(
    key: Any,
    initialPoints: List<P>,
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    deferValidation: Boolean = false,
    validate: (EditGeometry<P, Unit>) -> String? = { null }
): GeometryEditor<P, Unit> =
    rememberGeometryEditor(key, baseRevision, historyLimit, deferValidation, validate) {
        EditGeometry.line(initialPoints)
    }

/**
 * Remember a projection-checked line above a conditional map or a loading screen.
 * Keep [key] stable while switching compatible tile sources. Built-in Web Mercator maps can use different zoom levels
 * and tile sizes. Pixel maps must retain the same ID and dimensions. Other spaces require
 * the same ID and grid. A change of coordinate domain opens a new document. Use [rememberLineEditing] to attach the current camera.
 *
 * @param key Document identity, including an explicit reopen generation if needed.
 * @param initialPoints Valid starting coordinates, read once per document.
 * @param space Immutable document projection, available even while a new base is loading.
 * @param baseRevision Initial version to compare on save.
 * @param historyLimit Maximum retained undo/redo steps.
 * @param deferValidation Wait for an explicit validation result for each allowed change.
 * @param validate Current application rule, applied after the projection checks.
 */
@Composable
fun <P : Any> rememberLineEditor(
    key: Any,
    initialPoints: List<P>,
    space: MapSpace<P>,
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    deferValidation: Boolean = false,
    validate: (EditGeometry<P, Unit>) -> String? = { null }
): GeometryEditor<P, Unit> {
    val rule = rememberUpdatedState(validate)
    return remember(key, space.documentDomain) {
        GeometryEditor(EditGeometry.line(initialPoints), space, baseRevision, historyLimit, deferValidation) {
            rule.value(it)
        }
    }
}

/**
 * Start a polygon with [outer] and optional [holes]. [key] identifies a session.
 * [baseRevision] and [historyLimit] are read on open. Use [validate] for a fast rule
 * or [deferValidation] for application checks before recording a change. Supply the
 * map's [space] to enforce strict topology and enable [rememberPolygonEditing].
 */
@Composable
fun <P : Any> rememberPolygonEditor(
    key: Any,
    outer: List<P>,
    holes: List<List<P>> = emptyList(),
    baseRevision: Long = 0,
    historyLimit: Int = 64,
    deferValidation: Boolean = false,
    space: MapSpace<P>? = null,
    validate: (EditGeometry<P, Unit>) -> String? = { null }
): GeometryEditor<P, Unit> =
    rememberGeometryEditor(key, baseRevision, historyLimit, deferValidation, validate, space) {
        EditGeometry.polygon(outer, holes)
    }
