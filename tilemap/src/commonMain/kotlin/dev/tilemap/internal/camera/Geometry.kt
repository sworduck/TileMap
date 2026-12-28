package dev.tilemap.internal.camera

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import dev.tilemap.*
import kotlin.math.max
import kotlin.math.min

internal data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int, val density: Float)

internal data class Axis(val size: Int, val before: Int, val after: Int) {
    val available = (size - before).coerceAtLeast(0).let { (it - after).coerceAtLeast(0) }
    val midpoint = before + available / 2.0

    // MapCompose clamps scroll against the whole container, including covered pixels.
    fun overflow(scroll: Double, image: Double): Double =
        max(min(0.0, image - size) - scroll, scroll - max(0.0, image - size)).coerceAtLeast(0.0)

    fun restoreRatio(center: Double, image: Double): Float =
        (overflow(center * image - midpoint, image) / min(size.toDouble(), image)).toFloat().coerceIn(0f, 1f)

    // Preserve the exposed strip of background in pixels at a fitted edge on resize.
    fun resizedCenter(old: Axis, center: Double, image: Double): Double {
        val scroll = center * image - old.midpoint
        if (old.size == size || image < max(size, old.size) || old.overflow(scroll, image) < 1e-6) return center
        val target = if (scroll < 0) scroll else scroll + old.size - size
        return ((target + midpoint) / image).coerceIn(0.0, 1.0)
    }

    fun fits(start: Double, end: Double, image: Double, margin: Double): Boolean {
        val scroll = ((start + end) / 2 * image - midpoint)
            .coerceIn(min(0.0, image - size), max(0.0, image - size))
        return start * image - scroll >= before + margin - 1e-6 &&
            end * image - scroll <= size - after - margin + 1e-6
    }

    fun ratio(margin: Double) = ((max(before, after) + margin) / size).toFloat()
}

internal data class Window(val size: IntSize, val insets: Insets) {
    val x = Axis(size.width, insets.left, insets.right)
    val y = Axis(size.height, insets.top, insets.bottom)
    val usable get() = x.available > 0 && y.available > 0

    fun fit(a: UnitPoint, b: UnitPoint, margin: Double, display: DisplayZoom): Fit {
        require(a.x <= b.x) { "bounds.topLeft.x exceeds bottomRight.x" }
        require(a.y <= b.y) { "bounds.topLeft.y exceeds bottomRight.y" }
        require(margin >= 0 && 2 * margin < min(x.available, y.available)) {
            "padding must be non-negative and leave room for the bounds"
        }
        val grid = display.grid
        val width = (b.x - a.x) * grid.widthPx
        val height = (b.y - a.y) * grid.heightPx
        val scale = min(
            if (width == 0.0) 1.0 else (x.available - 2 * margin) / width,
            if (height == 0.0) 1.0 else (y.available - 2 * margin) / height
        ).coerceIn(display.minScale, 1.0)
        val fits = x.fits(a.x, b.x, grid.widthPx * scale, margin) &&
            y.fits(a.y, b.y, grid.heightPx * scale, margin)
        return Fit(a, b, scale,
            if (fits) Offset.Zero else Offset(x.ratio(margin), y.ratio(margin)),
            Offset((2 * margin / x.available).toFloat(), (2 * margin / y.available).toFloat()))
    }
}

internal data class Fit(
    val a: UnitPoint, val b: UnitPoint, val scale: Double, val ratio: Offset, val padding: Offset
) {
    val center = UnitPoint((a.x + b.x) / 2, (a.y + b.y) / 2)
}

internal data class Position(val x: Double, val y: Double, val scale: Double)

/** Raw engine centroid can be outside the unit square. Clamp only at the projection boundary. */
internal data class Geometry(val frame: Window, val position: Position, val grid: TileGrid) {
    val sx = position.scale * grid.widthPx
    val sy = position.scale * grid.heightPx
    private fun u(x: Double) = position.x + (x - frame.size.width / 2.0) / sx
    private fun v(y: Double) = position.y + (y - frame.size.height / 2.0) / sy
    private fun clipped(x: Double, y: Double) =
        UnitPoint(u(x).coerceIn(0.0, 1.0), v(y).coerceIn(0.0, 1.0))

    val center = clipped(frame.x.midpoint, frame.y.midpoint)
    val start = clipped(frame.x.before.toDouble(), frame.y.before.toDouble())
    val end = clipped(frame.size.width.toDouble() - frame.x.after, frame.size.height.toDouble() - frame.y.after)
    val visible get() = start.x < end.x && start.y < end.y

    fun project(p: UnitPoint) = Offset(
        (frame.size.width / 2.0 + (p.x - position.x) * sx).toFloat(),
        (frame.size.height / 2.0 + (p.y - position.y) * sy).toFloat()
    )

    fun unproject(offset: Offset): UnitPoint? {
        if (offset.x !in 0f..frame.size.width.toFloat() || offset.y !in 0f..frame.size.height.toFloat()) return null
        val x = u(offset.x.toDouble())
        val y = v(offset.y.toDouble())
        return if (x in 0.0..1.0 && y in 0.0..1.0) UnitPoint(x, y) else null
    }
}
