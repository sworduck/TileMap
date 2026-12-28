package dev.tilemap.sample

import dev.tilemap.PixelSpace
import dev.tilemap.TileId
import dev.tilemap.TileSource
import dev.tilemap.xyzTileSource
import kotlinx.io.Buffer
import ovh.plrapps.mapcompose.api.addLayer
import ovh.plrapps.mapcompose.api.disableFadeIn
import ovh.plrapps.mapcompose.api.disableRotation
import ovh.plrapps.mapcompose.core.TileStreamProvider
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState

internal enum class Fixture(val directory: String, val title: String, val levels: Int) {
    Mint("A", "Сетка A", 3),
    Apricot("B", "Сетка B", 3),
    Warehouse("floor", "Склад", 1);

    fun path(row: Int, column: Int, level: Int) = path(TileId(level, column, row))

    private fun path(tile: TileId): String {
        require(tile.z < levels)
        val cells = if (this == Warehouse) 4 else 1 shl tile.z
        require(tile.x < cells && tile.y < cells)
        return "$directory/${tile.z}/${tile.x}/${tile.y}.png"
    }

    fun source(read: (String) -> ByteArray): TileSource<*> = when (this) {
        Warehouse -> TileSource(directory, PixelSpace("warehouse", 1024, 1024, levels)) { read(path(it)) }
        Mint, Apricot -> xyzTileSource(directory, 0 until levels) { read(path(it)) }
    }

    fun map(read: (String) -> ByteArray): MapState {
        val floor = this == Warehouse
        val source = source(read)
        val grid = source.space.grid
        return MapState(levels, grid.widthPx, grid.heightPx, grid.tileSize, 4) {
            minimumScaleMode(Forced(if (floor) 0.5 else 0.25))
            // The stage 1 inspection button magnifies the XYZ fixture beyond native resolution.
            maxScale(if (floor) 1.0 else 2.0)
            scale(if (floor) 0.5 else 1.0)
        }.apply {
            disableRotation()
            disableFadeIn()
            addLayer(TileStreamProvider { row, column, level ->
                val address = TileId(grid.zoomRange.first + level, column, row)
                source.load(address)?.let { bytes -> Buffer().apply { write(bytes) } }
            })
        }
    }
}
