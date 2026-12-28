package dev.tilemap

import androidx.compose.ui.geometry.Offset
import dev.tilemap.internal.scene.buildScene
import dev.tilemap.internal.scene.MarkerSpec
import kotlin.test.*

class MarkerDslTest {
    private val space = PixelSpace("map", 256, 256, 1)
    private val p = PixelPoint(128.0, 128.0)
    private fun scene(content: MapScope<PixelPoint>.() -> Unit) = buildScene(space, TileMapStyle(), content = content)

    @Test fun validateBeforeApplying() {
        val duplicate = assertFailsWith<IllegalArgumentException> {
            scene {
                marker("gate", p)
                markers(listOf(p), { "gate" }, { it })
            }
        }
        assertContains(duplicate.message.orEmpty(), "gate")
        assertFailsWith<IllegalArgumentException> { scene { marker(" ", p) } }
        assertFailsWith<IllegalArgumentException> { scene { marker("k", p, Offset.Unspecified) } }
        assertFailsWith<IllegalArgumentException> { scene { marker("k", p, Offset(1.1f, 0f)) } }
        assertFailsWith<IllegalArgumentException> { scene { marker("k", p, zIndex = Float.NaN) } }
        assertFailsWith<IllegalArgumentException> { scene { marker("k", PixelPoint(257.0, 0.0)) } }
    }

    @Test fun blankNamesGetLocalizedFallbacksOnlyWhenInteractive() {
        var clicked = 0
        val layers = dev.tilemap.internal.scene.SceneLayers(strings = object : MapStrings() {
            override fun marker(number: Int) = "Point $number"
            override fun circle(number: Int) = " "
            override fun polygon(number: Int) = "Zone $number"
        })
        val pins = buildScene(space, TileMapStyle(), layers = layers) {
            marker("private-id", p, onClick = { clicked++ })
            markers(listOf(p), { "k" }, { it }, contentDescription = { " " }, onClick = { clicked++ })
            marker("text", p, contentDescription = "Park", onClick = {})
            marker("silent", p)
            circle("a", p, 5.0, action = MapAction(" ") { clicked++ })
            circle("b", p, 6.0)
            polygon("c", listOf(p,PixelPoint(0.0,0.0),PixelPoint(128.0,0.0)), onClick = { clicked++ })
        }
        assertEquals(listOf("Point 1","Point 2","Park",null), pins.values.map { (it as MarkerSpec).description })
        assertEquals(listOf("Circle 1",null,"Zone 1"), layers.shapes.map { it.label })
        pins.values.forEach { (it as MarkerSpec).click?.invoke() }
        layers.shapes.forEach { it.click?.invoke(space.project(p)) }
        assertEquals(4, clicked)
    }

    @Test fun snapshotDoesNotRenderAndCannotBeChangedViaEscapedScope() {
        lateinit var saved: MapScope<PixelPoint>
        val result = scene {
            saved = this
            marker("a", p) { error("must not render") }
            markers(listOf(p), { "b" }, { it }) { error("must not render") }
        }
        assertEquals((result.getValue("a") as MarkerSpec).placement, (result.getValue("b") as MarkerSpec).placement)
        assertEquals(Offset(.5f, 1f), (result.getValue("a") as MarkerSpec).placement.anchor)
        assertFailsWith<IllegalStateException> { saved.marker("c", p) }
        assertEquals(setOf("a", "b"), result.keys)
    }
}
