@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.roads

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import kotlin.test.*

class RoadPanCacheTest {
    private val center = PixelPoint(512.0, 512.0)
    private val source = TileSource("plan", PixelSpace("plan", 1024, 1024, 3)) { null }
    private val ids = (0..15).toList()
    private val rows = ids.map { i ->
        val y = 432.0 + i * 10
        listOf(PixelPoint(375.0, y), PixelPoint(650.0, y))
    }
    private val config = RoadPanCache(minRoads = 8, padding = 32.dp)
    private val behavior = TileMapBehavior(tapMode = TileTapMode.Immediate, idleMillis = 350)

    private suspend fun ImageComposeScene.frame() {
        render(System.nanoTime()).close()
        delay(12)
    }

    private suspend fun ImageComposeScene.until(label: String, ready: () -> Boolean) {
        checkNotNull(withTimeoutOrNull(6000) { while (!ready()) frame(); true }) { label }
    }

    private fun ImageComposeScene.pixels() = render(System.nanoTime()).use { image ->
        Bitmap.makeFromImage(image).use { b ->
            IntArray(256 * 256) { i -> b.getColor(i % 256, i / 256) }
        }
    }

    private fun ImageComposeScene.tap(x: Float, y: Float) {
        sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Touch)
        sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Touch)
    }

    @Test fun validationAndByteLimitIncludeBothMargins() {
        assertFailsWith<IllegalArgumentException> { RoadPanCache(minRoads = 1) }
        assertFailsWith<IllegalArgumentException> { RoadPanCache(padding = 0.dp) }
        assertFailsWith<IllegalArgumentException> { RoadPanCache(padding = Dp.Unspecified) }
        assertFailsWith<IllegalArgumentException> { RoadPanCache(padding = Dp.Infinity) }
        assertFailsWith<IllegalArgumentException> { RoadPanCache(maxBytes = 0) }
        val policy = RoadPanCache(padding = 1.25.dp, maxBytes = 106L * 86 * 4)
        assertEquals(PanSize(100, 80, 3), policy.sizeFor(Size(100f, 80f), 2f))
        assertNull(policy.copy(maxBytes = policy.maxBytes - 1).sizeFor(Size(100f, 80f), 2f))
        assertNull(policy.copy(padding = Float.MAX_VALUE.dp).sizeFor(Size(20f, 20f), 3f))
        assertNull(policy.sizeFor(Size.Unspecified, 1f))
        assertNull(policy.sizeFor(Size.Zero, 1f))
        assertNull(policy.sizeFor(Size(200f, 200f), Float.NaN))
    }

    @Test fun adaptiveCacheTracksResizeAndPolicyChanges() = runBlocking(Dispatchers.Main) {
        lateinit var layer: RoadLayer<PixelPoint, Int>
        lateinit var state: TileMapState<PixelPoint>
        var side by mutableIntStateOf(256)
        val strict = config.copy(padding = 48.dp, maxBytes = 288L * 288 * 4)
        var policy by mutableStateOf(strict)
        val hits = mutableListOf<Int>()
        val scene = ImageComposeScene(320, 320, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, ids, Int::toString, { rows[it] }, 3.dp, 1.dp, panCache = policy)
            TileMap(source, modifier = Modifier.size(side.dp), state = state, behavior = behavior) {
                roads(layer, { Color.Blue }) { id, _ -> hits.add(id) }
            }
        }
        try {
            scene.until("strict fallback") { layer.selectedCount == ids.size && state.isViewportSettled }
            assertNull(layer.motion!!.pan!!.recorded)
            policy = strict.copy(minPadding = 8.dp)
            scene.until("adaptive") { layer.motion?.pan?.ready == true }
            val store = layer.motion!!.pan!!
            val original = assertNotNull(store.recorded)
            assertEquals(IntSize(288, 288), original.size)
            state.moveTo(PixelPoint(528.0, 512.0))
            scene.until("at the margin") { layer.motion!!.moving }
            scene.frame()
            assertSame(original, store.recorded)
            scene.tap(128f, 128f)
            assertEquals(listOf(8), hits)
            scene.until("idle") { state.isViewportSettled && !layer.motion!!.moving }
            side = 272
            scene.until("minimum margin") { store.ready && store.recorded !== original }
            assertEquals(IntSize(288, 288), store.recorded?.size)
            side = 273
            scene.until("below minimum") { store.recorded == null && !store.ready }
            side = 192
            scene.until("full margin") { store.ready }
            assertSame(store, layer.motion!!.pan)
            assertEquals(IntSize(288, 288), store.recorded?.size)
            side = 256
            policy = strict
            scene.until("disabled adaptation") {
                layer.motion?.pan !== store && layer.motion?.pan?.recorded == null && store.recorded == null
            }
        } finally { scene.close() }
    }

    @Test fun panReusesCommandsAndRestoresExactPixelsAndHits() = runBlocking(Dispatchers.Main) {
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint, Int>
        var policy by mutableStateOf<RoadPanCache?>(null)
        var selected by mutableIntStateOf(-1)
        val hits = mutableListOf<Int>()
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, ids, Int::toString, { rows[it] }, 3.dp, 1.dp,
                panCache = policy)
            val top = selected
            TileMap(source, state = state, style = TileMapStyle(background = Color.White), behavior = behavior) {
                roads(layer, { if (it == top) Color.Red else Color.Blue }) { id, _ -> hits.add(id) }
            }
        }
        try {
            scene.until("exact baseline") { layer.selectedCount == ids.size && state.isViewportSettled }
            val original = scene.pixels()
            assertEquals(Color.Blue.toArgb(), original[128 * 256 + 128])
            policy = config
            scene.until("warm") { layer.motion?.pan?.ready == true }
            val store = layer.motion!!.pan!!
            val first = assertNotNull(store.recorded)
            assertContentEquals(original, scene.pixels())
            state.moveTo(PixelPoint(524.375, 517.25))
            scene.until("motion") { layer.motion!!.moving }
            scene.frame()
            assertSame(first, store.recorded)
            // Fractional bitmap translation interpolates antialiased edges during motion.
            val preview = scene.pixels()
            val ink = preview[123 * 256 + 128]
            assertTrue((ink and 255) == 255 && ((ink ushr 16) and 255) <= 40)
            assertEquals(Color.White.toArgb(), preview[128 * 256 + 128])
            scene.tap(128f, 123f)
            assertEquals(listOf(8), hits)
            scene.until("idle") { state.isViewportSettled && !layer.motion!!.moving }
            val idle = scene.pixels()
            assertSame(first, store.recorded)
            policy = null
            scene.until("released") { layer.motion == null && store.recorded == null }
            assertContentEquals(idle, scene.pixels())
            policy = config
            scene.until("re-enabled") { layer.motion?.pan?.ready == true }
            state.moveTo(center)
            scene.until("second motion") { layer.motion!!.moving }
            selected = 8
            scene.until("restyled while panning") { scene.pixels()[128 * 256 + 128] == Color.Red.toArgb() }
            scene.tap(128f, 128f)
            assertEquals(listOf(8, 8), hits)
        } finally { scene.close() }
    }

    @Test fun zoomBudgetEdgesAndDataChangesNeverReuseAStaleImage() = runBlocking(Dispatchers.Main) {
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint, Int>
        var policy by mutableStateOf(config.copy(maxBytes = 128))
        var items by mutableStateOf(ids)
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, items, Int::toString, { rows[it] }, 2.dp, 1.dp,
                grouping = RoadGrouping(minRoads = 8), panCache = policy)
            TileMap(source, state = state, style = TileMapStyle(background = Color.White), behavior = behavior) {
                roads(layer, { Color.Blue })
            }
        }
        try {
            scene.until("fallback") { layer.selectedCount == ids.size && state.isViewportSettled }
            assertEquals(Color.Blue.toArgb(), scene.pixels()[128 * 256 + 128])
            assertNull(layer.motion!!.pan!!.recorded)
            policy = config
            scene.until("enabled") { layer.motion?.pan?.ready == true }
            val store = layer.motion!!.pan!!
            state.moveTo(PixelPoint(512.0, 572.0))
            scene.until("outside the margin") { layer.motion!!.moving }
            assertEquals(Color.Blue.toArgb(), scene.pixels()[68 * 256 + 128])
            scene.until("recenter") { !layer.motion!!.moving && store.ready }
            state.moveTo(center, 1.0)
            scene.until("invalidated for zoom") { layer.motion!!.moving && store.recorded == null }
            scene.until("zoomed") { !layer.motion!!.moving && store.ready }
            assertEquals(Color.Blue.toArgb(), scene.pixels()[128 * 256 + 128])
            items = ids.filterNot { it == 8 }
            scene.until("removed") { layer.selectedCount == 15 && scene.pixels()[128 * 256 + 128] == Color.White.toArgb() }
            scene.until("redrawn") { store.ready }
            items = ids.take(4)
            scene.until("under threshold") { store.recorded == null && layer.motion?.pan == null }
        } finally { scene.close() }
    }

    @Test fun translucentCrossingsAndReplacementKeepTheExactStationaryFrame() = runBlocking(Dispatchers.Main) {
        val points = listOf(
            listOf(PixelPoint(410.0, 470.0), PixelPoint(520.0, 523.0), PixelPoint(654.0, 550.0)),
            listOf(PixelPoint(510.0, 418.0), PixelPoint(510.0, 610.0))
        )
        var policy by mutableStateOf<RoadPanCache?>(null)
        var width by mutableStateOf(6.dp)
        var current by mutableStateOf(points)
        lateinit var layer: RoadLayer<PixelPoint, List<PixelPoint>>
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, current, { it.first().x.toString() }, { it }, width, panCache = policy)
            TileMap(source, state = state, style = TileMapStyle(background = Color.White)) {
                roads(layer, { Color.Blue.copy(alpha = .5f) })
            }
        }
        try {
            scene.until("baseline") { layer.selectedCount == 2 }
            val reference = scene.pixels()
            policy = config.copy(minRoads = 2)
            scene.until("cached") { layer.motion?.pan?.ready == true }
            assertContentEquals(reference, scene.pixels())
            width = 12.dp
            scene.frame()
            current = listOf(points.first(), points.last().map { PixelPoint(it.x + 31.0, it.y) })
            scene.until("moved") {
                layer.selectedCount == 2 && layer.motion?.pan?.ready == true &&
                    scene.pixels()[80 * 256 + 126] == Color.White.toArgb() &&
                    scene.pixels()[80 * 256 + 157] != Color.White.toArgb()
            }
            val replaced = scene.pixels()
            policy = null
            scene.until("uncached") { layer.motion == null }
            assertContentEquals(replaced, scene.pixels())
        } finally { scene.close() }
    }

    @Test fun mixedLayersRespectGlobalPaintOrderAndReleaseOnDisposal() = runBlocking(Dispatchers.Main) {
        lateinit var first: RoadLayer<PixelPoint, Int>
        lateinit var second: RoadLayer<PixelPoint, Int>
        var split by mutableStateOf(false)
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 2.0)
            first = rememberRoads(state, ids, { "a$it" }, { rows[it] }, 3.dp, panCache = config)
            second = rememberRoads(state, ids, { "b$it" }, { rows[it] }, 3.dp, panCache = config)
            val front = split
            TileMap(source, state = state, style = TileMapStyle(background = Color.White)) {
                roads(first, { Color.Red }, { if (front && it == 8) 3f else 0f })
                polyline("route", rows[8], Color.Green, 3.dp, 1f)
                roads(second, { Color.Blue }, { 2f })
            }
        }
        val stores = mutableListOf<PanStore>()
        try {
            scene.until("two independent layers") { first.motion?.pan?.ready == true && second.motion?.pan?.ready == true }
            stores.add(first.motion!!.pan!!)
            stores.add(second.motion!!.pan!!)
            assertEquals(Color.Blue.toArgb(), scene.pixels()[128 * 256 + 128])
            split = true
            scene.until("split by z") { scene.pixels()[128 * 256 + 128] == Color.Red.toArgb() }
            assertNull(stores.first().recorded)
            scene.until("second still cached") { stores.last().ready }
        } finally { scene.close() }
        assertTrue(stores.all { it.recorded == null })
    }

    @Test fun tintRestylesOneLayerAndInvalidatesOnCameraGeometryOrMixedColors() = runBlocking(Dispatchers.Main) {
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint,Int>
        var items by mutableStateOf(ids)
        var tint by mutableStateOf(Color.Blue)
        var mixed by mutableStateOf(false)
        var width by mutableStateOf(4.dp)
        var budget by mutableStateOf(256L * 256 * 4)
        val hits = mutableListOf<Int>()
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 2.0)
            layer = rememberRoads(state, items, Int::toString, { rows[it] }, width, 1.dp)
                .withColorCache(minRoads = 4, maxBytes = budget)
            TileMap(source, state = state, style = TileMapStyle(background = Color.White), behavior = behavior) {
                roads(layer, { if (mixed && it == 8) Color.Yellow else tint }) { id, _ -> hits.add(id) }
            }
        }
        fun at(y: Int) = scene.pixels()[y * 256 + 128]
        try {
            scene.until("cold") { layer.selectedCount == ids.size && state.isViewportSettled }
            val store = assertNotNull(layer.tint)
            assertNull(store.recorded)
            val original = scene.pixels()
            tint = Color.Red
            scene.until("red") { at(128) == Color.Red.toArgb() && store.recorded != null }
            val mask = assertNotNull(store.recorded)
            tint = Color.Blue
            scene.until("blue") { at(128) == Color.Blue.toArgb() }
            assertSame(mask, store.recorded)
            assertContentEquals(original, scene.pixels())
            scene.tap(128f,128f)
            assertEquals(listOf(8), hits)
            mixed = true
            scene.until("selection") { at(128) == Color.Yellow.toArgb() && store.recorded == null }
            mixed = false
            tint = Color.Red.copy(alpha = .5f)
            scene.until("alpha") { at(128) != Color.Yellow.toArgb() }
            assertNull(store.recorded)
            tint = Color.Blue
            scene.until("blue2") { at(128) == Color.Blue.toArgb() }
            tint = Color.Green
            scene.until("green") { at(128) == Color.Green.toArgb() && store.recorded != null }
            width = 8.dp
            scene.until("new stroke") { at(131) == Color.Green.toArgb() && store.recorded == null }
            tint = Color.Red
            scene.until("red2") { at(128) == Color.Red.toArgb() && store.recorded != null }
            items = ids - 8
            scene.until("removed") { at(128) == Color.White.toArgb() && store.recorded == null }
            tint = Color.Blue
            scene.until("restyled") { at(138) == Color.Blue.toArgb() && store.recorded != null }
            state.moveTo(PixelPoint(512.0,522.0))
            scene.until("panned") { at(128) == Color.Blue.toArgb() && store.recorded == null }
            budget--
            tint = Color.Red
            scene.until("budget") { at(128) == Color.Red.toArgb() }
            tint = Color.Blue
            scene.until("budget2") { at(128) == Color.Blue.toArgb() }
            assertNull(layer.tint!!.recorded)
        } finally { scene.close() }
    }
}
