package example

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlin.math.*

// This entire file is also compiled as shared/commonMain and for Desktop.
class Scene(
    val source: TileSource<GeoPoint>, val at: TileId, val empty: Boolean = false,
    val overlay: TileSource<GeoPoint>? = null,
    val expectedErrors: Map<TileId, TileErrorKind> = emptyMap()
) {
    var layer: TileLoadState? = null
    val result = CompletableDeferred<TileLoadState>()
    val disposed = CompletableDeferred<Unit>()
}

@Composable
fun MapScreen(scene: Scene) {
    val id = scene.at
    val n = (1 shl id.z).toDouble()
    val center = GeoPoint(atan(sinh(PI * (1 - 2 * (id.y + .5) / n))) * 180 / PI,
        (id.x + .5) * 360 / n - 180)
    val state = rememberTileMapState(center, id.z.toDouble())
    val layer = rememberTileOverlayState()
    val errors = remember { mutableMapOf<TileId, TileErrorKind>() }
    TileMap(scene.source, state = state, style = TileMapStyle(fadeInMillis = 0),
        onTileError = {
            if (scene.expectedErrors[it.tile] != it.kind) scene.result.completeExceptionally(IllegalStateException(it.kind.name))
            else errors[it.tile] = it.kind
        }) {
        scene.overlay?.let { tileOverlay("archive", it, opacity = .65f, state = layer) }
    }
    DisposableEffect(scene) { onDispose { scene.disposed.complete(Unit) } }
    LaunchedEffect(scene) {
        withTimeout(20_000) {
            while (true) {
                withFrameNanos { }
                val s = state.loadState
                if (state.isViewportSettled && s.visible > 0 && s.pending == 0) {
                    if (scene.overlay != null) {
                        if (!layer.isAttached) continue
                        val l = layer.loadState
                        if (id.z in scene.overlay.space.grid.zoomRange && (l.visible == 0 || l.pending > 0)) continue
                        scene.layer = l
                    }
                    if (errors != scene.expectedErrors) continue
                    scene.result.complete(s)
                    break
                }
            }
        }
    }
}
