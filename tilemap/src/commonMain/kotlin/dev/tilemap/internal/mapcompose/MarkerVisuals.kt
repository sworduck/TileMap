package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.zIndex
import dev.tilemap.TileGrid
import dev.tilemap.internal.scene.MarkerSlot
import dev.tilemap.internal.scene.MarkerDrag
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.ui.state.MapState
import kotlin.math.floor
import kotlin.math.roundToInt

/** A slot remains composed when outside the screen. No engine registration per icon. */
@Composable
internal fun MarkerVisuals(map: MapState, grid: TileGrid, markers: State<List<MarkerSlot>>, drag: MarkerDrag) {
    val icons = markers.value
    if (icons.isEmpty()) return
    // Rebase in Double before rounding. Translate the group between grid crossings.
    val origin by remember(map) {
        derivedStateOf {
            val scroll = map.scroll
            Origin(floor(scroll.x / STEP) * STEP, floor(scroll.y / STEP) * STEP)
        }
    }
    Layout(
        content = {
            for (slot in icons) key(slot.token) { slot.Content() }
        },
        modifier = Modifier.zIndex(1f).graphicsLayer {
            val scroll = map.scroll
            translationX = (origin.x - scroll.x).toFloat()
            translationY = (origin.y - scroll.y).toFloat()
        }
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        layout(constraints.maxWidth, constraints.maxHeight) {
            val base = origin
            val sx = map.scale * grid.widthPx
            val sy = map.scale * grid.heightPx
            val preview = drag.preview
            for (child in children) {
                val slot = child.layoutId as MarkerSlot
                val p = slot.placement
                val pin = child.measure(loose)
                val point = if (preview != null && slot === preview.slot) preview.point else p.point
                val x = point.x * sx - base.x - pin.width * p.anchor.x
                val y = point.y * sy - base.y - pin.height * p.anchor.y
                // Keep the whole strip reachable without a new layout, including large icons.
                if (x < -pin.width || y < -pin.height ||
                    x > constraints.maxWidth + STEP || y > constraints.maxHeight + STEP) continue
                pin.place(x.roundToInt(), y.roundToInt(), zIndex = p.z)
            }
        }
    }
}

private data class Origin(val x: Double, val y: Double)
private const val STEP = 512.0
