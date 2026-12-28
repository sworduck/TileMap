package dev.tilemap

import dev.tilemap.internal.scene.SceneLayers
import dev.tilemap.internal.scene.buildScene
import kotlin.test.*

class DrawOverlayTest {
    private val space = PixelSpace("map", 256, 256, 1)
    private val center = PixelPoint(128.0, 128.0)

    @Test fun sharesTheSceneNamespace() {
        fun invalid(block: MapScope<PixelPoint>.() -> Unit) {
            assertFailsWith<IllegalArgumentException> { buildScene(space, TileMapStyle(), content = block) }
        }
        invalid { drawOverlay("  ") {} }
        invalid { drawOverlay("id") {}; drawOverlay("id") {} }
        invalid { drawOverlay("id") {}; marker("id", center) }
        invalid { marker("id", center); drawOverlay("id") {} }
    }

    @Test fun deferredDrawingsDoNotAddSceneObjects() {
        val layers = SceneLayers()
        lateinit var escaped: MapScope<PixelPoint>
        val scene = buildScene(space, TileMapStyle(), layers = layers) {
            escaped = this
            drawOverlay("preview") { error("Never run a draw block during scene construction") }
        }
        assertTrue(scene.isEmpty())
        assertEquals(1, layers.drawings.size)
        assertFailsWith<IllegalStateException> { escaped.drawOverlay("late") {} }
    }
}
