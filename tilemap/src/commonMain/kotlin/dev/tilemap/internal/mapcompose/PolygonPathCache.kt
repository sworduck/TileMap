package dev.tilemap.internal.mapcompose

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import dev.tilemap.PolygonVertexPreview
import dev.tilemap.UnitPoint
import dev.tilemap.internal.scene.PolygonRegion
import dev.tilemap.internal.scene.Rings
import kotlin.math.abs

// Owned by one ShapeCanvas. A PolygonRegion is an immutable projection, reused across
// style changes but replaced when the outer boundary or any hole changes.
internal class PolygonPathCache(
    private val maxPaths: Int = 512,
    private val maxVertices: Int = 32_768,
) {
    private class Entry(val path: Path, var seen: Long)

    private val entries = HashMap<PolygonRegion, Entry>()
    private var vertices = 0
    private var frame = 0L
    private var visible = 0
    private var width = 0.0
    private var height = 0.0
    private var originX = 0.0
    private var originY = 0.0
    private var moving = false
    var dx = 0f
        private set
    var dy = 0f
        private set

    // Never scale a cached path. Reproject at rest to match the original rasterization
    // exactly, including fractional pans on devices that snap translated paths.
    fun beginFrame(sx: Double, sy: Double, x: Double, y: Double, settled: Boolean): Boolean {
        val sameScale = sx == width && sy == height
        val rebase = abs(x - originX) > 4096 || abs(y - originY) > 4096
        if (settled || !sameScale || rebase) {
            if (entries.isNotEmpty()) entries.clear()
            vertices = 0
            moving = false
            width = sx
            height = sy
            originX = x
            originY = y
        } else if (!moving && (originX != x || originY != y)) {
            moving = true
            originX = x
            originY = y
        }
        dx = (originX - x).toFloat()
        dy = (originY - y).toFloat()
        frame++
        visible = 0
        return moving
    }

    // Called after viewport culling. Keep coordinates local even at high geographic zoom.
    fun pathFor(region: PolygonRegion): Path? {
        if (!moving) return null
        val entry = entries[region]
        if (entry != null) {
            if (entry.seen != frame) {
                entry.seen = frame
                visible++
            }
            return entry.path
        }
        if (entries.size >= maxPaths || region.vertexCount > maxVertices - vertices) return null
        val b = region.bounds
        if (b.left * width - originX < -16384 || b.right * width - originX > 16384 ||
            b.top * height - originY < -16384 || b.bottom * height - originY > 16384) return null
        val path = Path()
        path.project(region.rings(width), width, height, originX, originY)
        entries[region] = Entry(path, frame)
        vertices += region.vertexCount
        visible++
        return path
    }

    fun endFrame() {
        if (visible == entries.size) return
        val iterator = entries.iterator()
        while (iterator.hasNext()) {
            val (region, entry) = iterator.next()
            if (entry.seen != frame) {
                vertices -= region.vertexCount
                iterator.remove()
            }
        }
    }
}

internal fun Path.project(
    rings: Rings, sx: Double, sy: Double, x: Double, y: Double,
    edit: PolygonVertexPreview<UnitPoint>? = null
) {
    rewind()
    fillType = PathFillType.EvenOdd
    require(edit == null || edit.ring in rings.coordinates.indices) { "Unknown polygon preview ring" }
    for ((index, ring) in rings.coordinates.withIndex()) {
        if (edit == null || edit.ring != index) {
            moveTo((ring[0] * sx - x).toFloat(), (ring[1] * sy - y).toFloat())
            for (j in 2 until ring.size step 2) {
                lineTo((ring[j] * sx - x).toFloat(), (ring[j + 1] * sy - y).toFloat())
            }
        } else {
            // Stream the prefix, edit and suffix into the same even-odd path. No shared
            // coordinates or cached paths are mutated. Insertion at size closes the ring.
            val count = ring.size / 2
            require(edit.index < count || edit.insert && edit.index == count) { "Unknown polygon preview vertex" }
            val offset = edit.index * 2
            for (j in 0 until offset step 2) {
                val px = (ring[j] * sx - x).toFloat()
                val py = (ring[j + 1] * sy - y).toFloat()
                if (j == 0) moveTo(px, py) else lineTo(px, py)
            }
            val px = (edit.position.x * sx - x).toFloat()
            val py = (edit.position.y * sy - y).toFloat()
            if (offset == 0) moveTo(px, py) else lineTo(px, py)
            val suffix = if (edit.insert) offset else offset + 2
            for (j in suffix until ring.size step 2) {
                lineTo((ring[j] * sx - x).toFloat(), (ring[j + 1] * sy - y).toFloat())
            }
        }
        close()
    }
}
