package dev.tilemap.internal.camera

import dev.tilemap.*

internal data class SavedCamera(val id: String, val grid: TileGrid, val point: UnitPoint, val zoom: Double) {
    fun encode(): List<Any> = listOf(1, id, grid.widthPx, grid.heightPx, grid.tileSize,
        grid.zoomRange.first, grid.zoomRange.last, point.x, point.y, zoom)

    companion object {
        fun decode(values: List<*>): SavedCamera? {
            if (values.size != 10 || values[0] != 1) return null
            val id = values[1] as? String ?: return null
            if (id.isBlank()) return null
            return try {
                val grid = TileGrid(values[2] as? Int ?: return null, values[3] as? Int ?: return null,
                    values[4] as? Int ?: return null,
                    (values[5] as? Int ?: return null)..(values[6] as? Int ?: return null))
                val point = UnitPoint(values[7] as? Double ?: return null, values[8] as? Double ?: return null)
                val zoom = values[9] as? Double ?: return null
                if (zoom !in (grid.zoomRange.first - 1.0)..grid.zoomRange.last.toDouble()) return null
                SavedCamera(id, grid, point, zoom)
            } catch (_: IllegalArgumentException) { null }
        }
    }
}
