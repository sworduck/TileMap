// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.view

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import dev.tilemap.internal.engine.core.TileDrawList
import dev.tilemap.internal.engine.core.TileFrame
import dev.tilemap.internal.engine.core.VisibleWindow
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.util.fastCoerceAtMost
import dev.tilemap.internal.engine.core.ColorFilterProvider
import dev.tilemap.internal.engine.core.NO_ALPHA_TICK
import dev.tilemap.internal.engine.core.Tile
import dev.tilemap.internal.engine.core.VisibleTilesResolver
import dev.tilemap.internal.engine.ui.layout.grid
import dev.tilemap.internal.engine.ui.state.ALPHA_TICK_INIT
import dev.tilemap.internal.engine.ui.state.Rollover
import dev.tilemap.internal.engine.ui.state.RolloverData
import dev.tilemap.internal.engine.ui.state.ZoomPanRotateState
import kotlin.math.ceil
import kotlin.time.TimeSource


@Composable
internal fun TileCanvas(
    modifier: Modifier,
    zoomPRState: ZoomPanRotateState,
    visibleTilesResolver: VisibleTilesResolver,
    tileSize: Int,
    fadeInDuration: Int,
    colorFilterProvider: ColorFilterProvider?,
    frame: TileFrame?,
    tilesToRender: TileDrawList,
    isFilteringBitmap: () -> Boolean,
    opacity: Float = 1f,
    imageSize: IntSize? = null,
) {
    val placeholders = dev.tilemap.LocalTilePlaceholders.current
    val holes = remember(frame, tilesToRender, placeholders) {
        val visible = frame?.window
        val matrix = (visible?.visibleWindow as? VisibleWindow.BoundsConstrained)?.tileMatrix
        if (visible == null || matrix == null || placeholders == null) emptyList() else {
            val at = tilesToRender.filter {
                it.layerIds.singleOrNull() == frame.layer && it.zoom == visible.level &&
                    it.subSample == visible.subSample && !it.markedForSweep
            }.associateBy { it.row to it.col }
            buildList {
                for ((row, cols) in matrix) for (col in cols) {
                    val tile = at[row to col]
                    val painter = when {
                        tile == null -> placeholders.loading
                        tile.bitmap != null -> null
                        tile.failed -> placeholders.error
                        else -> placeholders.missing
                    }
                    if (painter != null) add(Triple(row, col, painter))
                }
            }
        }
    }
    val paint: PaintPlatform = remember {
        makePaintPlatform()
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
    ) {
        val now = drawClock.elapsedNow().inWholeNanoseconds

        /* Scroll values may not be represented accurately using floats (a float has 7 significant
         * decimal digits, so any number above ~10M isn't represented accurately).
         * Since the translate function of the Canvas works with floats, we perform a change of
         * referential so that we only need to translate the canvas by an amount which can be
         * precisely represented as a float. */
        val x0 = ((ceil(zoomPRState.scrollX / grid) * grid) / zoomPRState.scale).toInt()
        val y0 = ((ceil(zoomPRState.scrollY / grid) * grid) / zoomPRState.scale).toInt()

        // Draw behind every real bitmap, including temporary lower-resolution coverage.
        if (holes.isNotEmpty()) {
            val level = checkNotNull(frame?.window).level
            val span = tileSize * zoomPRState.scale / checkNotNull(visibleTilesResolver.getScaleForLevel(level))
            val width = imageSize?.let { (it.width * zoomPRState.scale).toFloat() } ?: span.toFloat()
            val height = imageSize?.let { (it.height * zoomPRState.scale).toFloat() } ?: span.toFloat()
            for ((row, col, painter) in holes) {
                val x = (col * span - zoomPRState.scrollX).toFloat()
                val y = (row * span - zoomPRState.scrollY).toFloat()
                translate(x, y) {
                    clipRect(0f, 0f, width, height) {
                        with(painter) { draw(Size(width, height), alpha = opacity) }
                    }
                }
            }
        }
        withTransform({
            /* Geometric transformations seem to be applied in reversed order of declaration */
            rotate(
                degrees = zoomPRState.rotation,
                pivot = Offset(
                    x = zoomPRState.pivotX.toFloat(),
                    y = zoomPRState.pivotY.toFloat()
                )
            )
            translate(
                left = (-zoomPRState.scrollX + x0 * zoomPRState.scale).toFloat(),
                top = (-zoomPRState.scrollY + y0 * zoomPRState.scale).toFloat()
            )
            scale(scale = zoomPRState.scale.toFloat(), Offset.Zero)
        }) {
            updateFilterBitmap(paint, isFilteringBitmap)
            val rolloverX = zoomPRState.rolloverX.value

            for (tile in tilesToRender) {
                if (tile.markedForSweep) continue
                val bitmap = tile.bitmap ?: continue
                val scaleForLevel = visibleTilesResolver.getScaleForLevel(tile.zoom)
                    ?: continue
                val tileScaled = (tileSize / scaleForLevel).toInt()
                val phases = tile.phases.applyRolloverX(rolloverX, tile.timeMark)

                if (phases == null) {
                    drawTile(
                        tile = tile,
                        opacity = opacity,
                        tileScaled = tileScaled,
                        imageSize = imageSize,
                        phi = 0,
                        x0 = x0,
                        y0 = y0,
                        colorFilterProvider = colorFilterProvider,
                        paint = paint,
                        bitmap = bitmap,
                    )
                } else {
                    val colCount = visibleTilesResolver.getColCountForLevel(tile.zoom) ?: continue
                    for (i in phases) {
                        drawTile(
                            tile = tile,
                            opacity = opacity,
                            tileScaled = tileScaled,
                            imageSize = imageSize,
                            phi = i * colCount,
                            x0 = x0,
                            y0 = y0,
                            colorFilterProvider = colorFilterProvider,
                            paint = paint,
                            bitmap = bitmap,
                        )
                    }
                }

                /* If a tile isn't fully opaque, increase its alpha state by the scaled alpha tick */
                if (tile.alpha < 1f) {
                    val lastTick = tile.lastAlphaTickNanos
                    val increment = when {
                        fadeInDuration == 0 -> 1f
                        lastTick != NO_ALPHA_TICK -> (now - lastTick) / (fadeInDuration * 1E6f)
                        else -> ALPHA_TICK_INIT
                    }
                    tile.alpha = (tile.alpha + increment).fastCoerceAtMost(1f)
                    tile.lastAlphaTickNanos = now
                } else {
                    tile.overlaps?.markedForSweep = true
                    tile.overlaps = null
                }
            }
        }
    }
}

private val drawClock = TimeSource.Monotonic.markNow()

private fun DrawScope.drawTile(
    tile: Tile,
    opacity: Float,
    tileScaled: Int,
    phi: Int,
    imageSize: IntSize?,
    x0: Int,
    y0: Int,
    colorFilterProvider: ColorFilterProvider?,
    paint: PaintPlatform,
    bitmap: ImageBitmap,
) {
    val l = tile.col * tileScaled + phi * tileScaled
    val t = tile.row * tileScaled

    val colorFilter = colorFilterProvider?.getColorFilter(tile.row, tile.col, tile.zoom)

    setTilePaintProperties(paint, alpha = tile.alpha * opacity, colorFilter)

    drawIntoCanvas {
        drawTileIntoCanvas(it, bitmap, paint, l, t,
            imageSize?.width ?: tileScaled, imageSize?.height ?: tileScaled, x0, y0)
    }
}

private fun IntRange?.applyRolloverX(rolloverData: RolloverData?, timeMark: TimeSource.Monotonic.ValueTimeMark?): IntRange? {
    return if (rolloverData == null || timeMark == null) {
        this
    } else {
        val rollover = getAppliedRollover(rolloverData, timeMark) ?: return this
        if (this == null) {
            when (rollover) {
                Rollover.Forward -> -1..0
                Rollover.Backward -> 0..1
                is Rollover.None -> null
            }
        } else {
            when (rollover) {
                Rollover.Forward -> IntRange(first - 1, last)
                Rollover.Backward -> IntRange(first, last + 1)
                is Rollover.None -> this
            }
        }
    }
}

/**
 * Apply [Rollover.None] only when the tile originates from a snapshot made _after_ the rollover.
 * Otherwise, when the tile originates from a snapshot made _before_ the rollover, the tile's phases
 * should be applied either [Rollover.Forward] or [Rollover.Backward] (depending on the direction
 * of the scroll).
 */
private fun getAppliedRollover(rolloverData: RolloverData, timeMark: TimeSource.Monotonic.ValueTimeMark): Rollover? {
    return if (rolloverData.current is Rollover.None) {
        if (timeMark > rolloverData.current.timeMark) {
            rolloverData.current
        } else {
            rolloverData.previous
        }
    } else {
        rolloverData.current
    }
}

internal expect class PaintPlatform

internal expect fun makePaintPlatform(): PaintPlatform
internal expect fun updateFilterBitmap(paintPlatform: PaintPlatform, isFilteringBitmap: () -> Boolean)
internal expect fun setTilePaintProperties(
    paintPlatform: PaintPlatform,
    alpha: Float,
    colorFilter: ColorFilter?
)

internal expect fun drawTileIntoCanvas(
    canvas: Canvas,
    bitmap: ImageBitmap,
    paintPlatform: PaintPlatform,
    l: Int,
    t: Int,
    width: Int,
    height: Int,
    x0: Int,
    y0: Int
)