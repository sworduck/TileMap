@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.roads

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import kotlin.test.*

class RoadLayerTest {
    private data class Street(val id: String, val path: List<PixelPoint>, val version: Int = 0)
    private val center = PixelPoint(4096.0,4096.0)
    private val source = TileSource("floor", PixelSpace("floor",8192,8192,6)) { null }
    private fun line(id: String, x: Int, end: Int, y: Int = 4096) = Street(id,
        listOf(PixelPoint(x.toDouble(),y.toDouble()),PixelPoint(end.toDouble(),y.toDouble())))

    private suspend fun ImageComposeScene.frames(n: Int) {
        repeat(n) { render(System.nanoTime()).close(); delay(12) }
    }

    private suspend fun ImageComposeScene.until(label: String, test: () -> Boolean) {
        assertNotNull(withTimeoutOrNull(8000) { while (!test()) frames(1); true },label)
    }

    private fun ImageComposeScene.pixel(x: Int, y: Int): Int =
        render(System.nanoTime()).use { Bitmap.makeFromImage(it).use { b -> b.getColor(x,y) } }

    private suspend fun ImageComposeScene.tap(x: Int, y: Int) {
        val at=Offset(x.toFloat(),y.toFloat())
        sendPointerEvent(PointerEventType.Press,at,type=PointerType.Touch)
        frames(2)
        sendPointerEvent(PointerEventType.Release,at,type=PointerType.Touch)
        frames(29)
    }

    @Test fun panReentryCallbackReplacementOrderAndRemoval() = runBlocking(Dispatchers.Main) {
        val short=line("short",4040,4140)
        val long=line("long",0,8192)
        val far=List(5000) { line("out$it",10,50,20) }
        var items by mutableStateOf(far + short + long)
        var version by mutableIntStateOf(0)
        val hits=mutableListOf<String>()
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint,Street>
        val scene=ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state=rememberTileMapState(center,5.0)
            layer=rememberRoads(state,items,Street::id,Street::path,width=8.dp)
            val callbackVersion = version
            TileMap(source,state=state,onMapClick={ hits.add("map") }) {
                roads(layer,color={ if(it.id=="long") Color.Blue else Color.Red }) { item,_ ->
                    hits.add("${item.id}/${item.version}/$callbackVersion")
                }
            }
        }
        try {
            with(scene) {
                until("both") { layer.selectedCount==2 && pixel(128,128)==Color.Blue.toArgb() }
                tap(128,128)
                state.moveTo(PixelPoint(6200.0,4096.0))
                until("short out") { layer.selectedCount==1 }
                items=far + short.copy(version=1) + long.copy(version=2)
                version++
                frames(8)
                state.moveTo(center)
                until("back") { layer.selectedCount==2 && pixel(128,128)==Color.Blue.toArgb() }
                frames(8)
                assertEquals(Color.Blue.toArgb(),pixel(128,128))
                tap(128,128)
                items=listOf(long,short.copy(version=3))
                until("reorder") { pixel(128,128)==Color.Red.toArgb() }
                tap(128,128)
                version++
                frames(3)
                tap(128,128)
                items=emptyList()
                until("clear") { layer.selectedCount==0 && pixel(128,128)!=Color.Red.toArgb() }
                tap(128,128)
                assertEquals(listOf("long/0/0","long/2/1","short/3/1","short/3/2","map"),hits)
            }
        } finally { scene.close() }
    }

    @Test fun fullCanvasPaddingToleranceAndZoom() = runBlocking(Dispatchers.Main) {
        val items=listOf(line("hit",4000,4200,3958), line("padding",4000,4200,3988),
            line("distant",4000,4200,3760))
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint,Street>
        var hits=0
        val scene=ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state=rememberTileMapState(center,5.0)
            layer=rememberRoads(state,items,Street::id,Street::path,4.dp,14.dp,0.dp)
            TileMap(source,state=state,contentPadding=PaddingValues(vertical=40.dp)) {
                roads(layer,color={Color.Red}) { r,_ -> if (r.id=="hit") hits++ }
            }
        }
        try {
            with(scene) {
                until("in padding") { layer.selectedCount==2 && pixel(128,20)==Color.Red.toArgb() }
                tap(128,3)
                assertEquals(1,hits)
                state.moveTo(center,3.0)
                until("zoom out") { layer.selectedCount==3 && pixel(128,44)==Color.Red.toArgb() }
                state.moveTo(center,5.0)
                until("zoom in") { layer.selectedCount==2 }
            }
        } finally { scene.close() }
    }

    @Test fun mixedLayersPreserveDepthInputAndSwitchBackToRegularLines() = runBlocking(Dispatchers.Main) {
        val under = line("under", 4000, 4192)
        val over = under.copy(id = "over")
        val overlay = TileSource("overlay", source.space) { null }
        val hits = mutableListOf<String>()
        var show by mutableStateOf(true)
        var rank by mutableFloatStateOf(1f)
        var passive by mutableStateOf(false)
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 5.0)
            val lower = rememberRoads(state, listOf(under), Street::id, Street::path, width = 12.dp)
            val upper = rememberRoads(state, listOf(over), Street::id, Street::path, width = 4.dp)
            TileMap(source, state = state, behavior = TileMapBehavior(panEnabled = false, zoomEnabled = false)) {
                tileOverlay("raster", overlay, placeholders = TilePlaceholders(ColorPainter(Color.Yellow)))
                polyline("first", under.path, Color.Cyan, 16.dp) { hits.add("first") }
                if (show) {
                    roads(lower, { Color.Red }) { item, _ -> hits.add(item.id) }
                    roads(upper, { Color.Blue }, { rank },
                        if (passive) null else { item, _ -> hits.add(item.id) })
                }
                polyline("last", under.path, Color.Green, 8.dp) { hits.add("last") }
                marker("pin", center, anchor = Offset(.5f, .5f), contentDescription = "pin",
                    onClick = { hits.add("pin") }) {
                    Box(Modifier.size(20.dp).drawBehind { drawRect(Color.Magenta) })
                }
            }
        }
        try {
            with(scene) {
                until("stack") { pixel(80, 128) == Color.Blue.toArgb() && pixel(80, 133) == Color.Red.toArgb()
                    && pixel(80, 80) == Color.Yellow.toArgb() && pixel(128, 128) == Color.Magenta.toArgb() }
                tap(80, 128)
                tap(128, 128)
                passive = true
                frames(3)
                tap(80, 128)
                passive = false
                rank = 0f
                until("declaration order") { pixel(80, 128) == Color.Green.toArgb() }
                tap(80, 128)
                show = false
                until("built-in renderer") { pixel(80, 133) == Color.Cyan.toArgb() && pixel(80, 128) == Color.Green.toArgb() }
                tap(80, 128)
                show = true
                rank = 1f
                until("back to canvas") { pixel(80, 128) == Color.Blue.toArgb() }
                tap(80, 128)
                assertEquals(listOf("over","pin","last","last","last","over"), hits)
            }
        } finally { scene.close() }
    }

    @Test fun wideMapRetainsPrecisionAndClipsLongLegsAcrossZoomAndPan() = runBlocking(Dispatchers.Main) {
        val size = 1 shl 30
        val huge = TileSource("huge", PixelSpace("huge", size, size, 23)) { null }
        val at = PixelPoint(900000019.0, 789000013.0)
        val farX = at.x + 50000.0
        val cross = Street("cross", listOf(PixelPoint(0.0, at.y), PixelPoint(size.toDouble(), at.y)))
        val nearby = Street("near", listOf(PixelPoint(at.x - 70, at.y + 7), PixelPoint(at.x + 70, at.y + 7)))
        val distant = Street("far", listOf(PixelPoint(farX, at.y - 80), PixelPoint(farX, at.y + 80)))
        val items = listOf(cross, nearby, distant)
        lateinit var state: TileMapState<PixelPoint>
        val hits = mutableListOf<String>()
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(at, 22.0)
            val layer = rememberRoads(state, items, Street::id, Street::path, 2.dp, 1.dp)
            TileMap(huge, state = state, style = TileMapStyle(background = Color.White)) {
                roads(layer, { if (it === cross) Color.Blue else Color.Red }) { road, _ -> hits.add(road.id) }
            }
        }
        try {
            with(scene) {
                until("adjacent lines") { pixel(100, 128) == Color.Blue.toArgb() && pixel(100, 135) == Color.Red.toArgb() }
                assertEquals(Color.White.toArgb(), pixel(100, 132))
                tap(100, 135)
                state.moveTo(PixelPoint(farX, at.y))
                until("far jump") { pixel(80, 128) == Color.Blue.toArgb() && pixel(128, 90) == Color.Red.toArgb() }
                tap(128, 90)
                state.moveTo(at, 18.0)
                until("overview") { pixel(56, 128) == Color.Blue.toArgb() }
                assertEquals(Color.White.toArgb(), pixel(56, 130))
                state.moveTo(at, 22.0)
                until("back") { pixel(100, 135) == Color.Red.toArgb() }
                tap(100, 128)
                assertEquals(listOf("near", "far", "cross"), hits)
            }
        } finally { scene.close() }
    }

    @Test fun alphaCapsJoinsAndRevisedGeometryMatchOrdinaryPolylines() = runBlocking(Dispatchers.Main) {
        val a = Street("a", listOf(PixelPoint(4000.0, 4096.0), PixelPoint(4096.0, 4080.0),
            PixelPoint(4120.0, 4140.0), PixelPoint(4160.0, 4140.0)))
        val b = Street("b", listOf(PixelPoint(4096.0, 4000.0), PixelPoint(4096.0, 4190.0)))
        var items by mutableStateOf(listOf(a, b))
        var shared by mutableStateOf(false)
        var shade by mutableStateOf(Color.Blue.copy(alpha = .5f))
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 5.0)
            val layer = rememberRoads(state, items, Street::id, Street::path, 10.dp)
            TileMap(source, state = state, style = TileMapStyle(background = Color.White)) {
                if (shared) roads(layer, { shade })
                else for (item in items) polyline(item.id, item.path, shade, width = 10.dp)
            }
        }
        fun pixels() = scene.render(System.nanoTime()).use { image ->
            Bitmap.makeFromImage(image).use { bitmap ->
                IntArray(256*256) { i -> bitmap.getColor(i%256, i/256) }
            }
        }
        try {
            with(scene) {
                fun blue(value: Int) = (value and 255) - ((value ushr 16) and 255)
                until("both individual paths") { blue(pixel(128, 112)) > 170 && blue(pixel(128, 64)) > 100 }
                val reference = pixels()
                assertNotEquals(reference[112*256+128], reference[64*256+128])
                shared = true
                until("both canvas paths") { blue(pixel(128, 112)) > 170 && blue(pixel(128, 64)) > 100 }
                frames(2)
                val actual = pixels()
                val differences = actual.indices.filter { actual[it] != reference[it] }
                assertTrue(differences.isEmpty(), "Changed pixels: ${differences.size}, first ${differences.take(5)}")
                shade = Color.Red
                until("restyled") { pixel(128, 64) == Color.Red.toArgb() }
                items = listOf(a, b.copy(path = b.path.map { PixelPoint(it.x + 30.0, it.y) }))
                until("edited") { pixel(158, 64) == Color.Red.toArgb() && pixel(128, 64) == Color.White.toArgb() }
            }
        } finally { scene.close() }
    }

    @Test fun cityOverviewRecolorsOnePercentThenReturnsToDistrict() = runBlocking(Dispatchers.Main) {
        val plan = TileSource("plan", PixelSpace("plan",16384,16384,7)) { null }
        val items = List(5000) { i ->
            val start = (i % 50) * 320
            line("road-$i", start + 32, start + 288, (i / 50) * 160 + 80)
        }
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint,Street>
        var highlight by mutableStateOf(false)
        var picked: String? = null
        val city = PixelPoint(8192.0, 8192.0)
        val scene = ImageComposeScene(512, 512, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(city, 6.0)
            layer = rememberRoads(state, items, Street::id, Street::path, 2.dp, 1.dp)
            TileMap(plan, state = state) {
                roads(layer, { if (highlight && (it.id == "road-0" || it.id.endsWith("00"))) Color.Red else Color.Blue }) { item, _ ->
                    picked = item.id
                }
            }
        }
        try {
            with(scene) {
                // fitBounds animates. Drive the scene clock until the camera finishes.
                suspend fun overview() {
                    val job = launch {
                        state.fitBounds(MapBounds(PixelPoint(0.0,0.0), PixelPoint(16384.0,16384.0)))
                    }
                    until("camera fit") { job.isCompleted && state.isViewportSettled }
                }
                until("district") { layer.selectedCount in 1..100 }
                overview()
                until("overview") {
                    layer.selectedCount == 5000 && pixel(5,2) == Color.Blue.toArgb() && pixel(495,497) == Color.Blue.toArgb()
                }
                highlight = true
                until("recolor") { pixel(5,12) == Color.Red.toArgb() && pixel(15,12) == Color.Blue.toArgb() }
                tap(5,12)
                assertEquals("road-100", picked)
                state.moveTo(city, 6.0)
                until("back in district") { layer.selectedCount in 1..100 }
                overview()
                until("restored") { layer.selectedCount == 5000 && pixel(5,12) == Color.Red.toArgb() }
            }
        } finally { scene.close() }
    }

    @Test fun tapsDuringBlockedRebuildUseOnlySurvivingGeometryAndFreshCallbacks() = runBlocking(Dispatchers.Main) {
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val space = object : MapSpace<PixelPoint> by source.space {
            override fun project(point: PixelPoint): UnitPoint {
                if (point.x == 4077.25) {
                    started.countDown()
                    check(release.await(12, java.util.concurrent.TimeUnit.SECONDS))
                }
                return source.space.project(point)
            }
        }
        val blockedSource = TileSource("rebuild", space) { null }
        val others = List(200) { line("ordinary-$it", 4000, 4190, 4180) }
        val lower = line("lower", 4000, 4190)
        val top = lower.copy(id = "top")
        val moved = top.copy(path = listOf(PixelPoint(4077.25, 4046.0), PixelPoint(4190.0, 4046.0)))
        var items by mutableStateOf(others + lower + top)
        var callback by mutableIntStateOf(0)
        val hits = mutableListOf<String>()
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 5.0)
            val layer = rememberRoads(state, items, Street::id, Street::path, 6.dp, 1.dp)
            val version = callback
            TileMap(blockedSource, state = state, onMapClick = { hits.add("map") }) {
                roads(layer, { if (it.id == "top") Color.Red else Color.Blue }) { item, _ ->
                    hits.add("${item.id}/${item.version}/$version")
                }
            }
        }
        try {
            with(scene) {
                until("initial") { pixel(128,128) == Color.Red.toArgb() }
                tap(128,128)
                callback = 1
                items = others + lower.copy(version = 3) + moved
                until("moved line excluded") { started.count == 0L && pixel(128,128) == Color.Blue.toArgb() }
                tap(128,128)
                tap(128,78)
                // Supersede the blocked request. Its result may never bring 'top' back.
                items = others + lower.copy(version = 4)
                callback = 2
                frames(3)
                release.countDown()
                frames(8)
                tap(128,128)
                tap(128,78)
                assertEquals(listOf("top/0/0","lower/3/1","map","lower/4/2","map"),hits)
            }
        } finally {
            release.countDown()
            scene.close()
        }
    }

    @Test fun roadVisibilityUsesInputOrderAndSkipsHiddenPaths() = runBlocking(Dispatchers.Main) {
        val first = line("detail", 3900, 4292)
        val second = first.copy(id = "main")
        val items = mutableStateListOf(first, second)
        var threshold by mutableDoubleStateOf(4.0)
        var classified = 0
        var callback by mutableIntStateOf(1)
        val read = mutableListOf<String>()
        val hits = mutableListOf<String>()
        lateinit var state: TileMapState<PixelPoint>
        lateinit var roads: RoadLayer<PixelPoint, Street>
        val visibleAt: (Street) -> ZoomRange = {
            classified++
            if (it.id == "main") ZoomRange(maxZoom = 4.5) else ZoomRange(threshold)
        }
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 3.99)
            roads = rememberRoads(state, items, Street::id, { read.add(it.id); it.path },
                visibleAt = visibleAt)
            val version = callback
            TileMap(source, state = state, onMapClick = { hits.add("map") }) {
                roads(roads, { if (it.id == "main") Color.Red else Color.Blue }) { item, _ ->
                    hits.add(item.id + version)
                }
            }
        }
        try {
            with(scene) {
                until("overview") { pixel(128,128) == Color.Red.toArgb() }
                assertEquals(listOf("main"), read)
                state.moveTo(center, 4.0)
                until("both in original order") { roads.selectedCount == 2 && pixel(128,128) == Color.Red.toArgb() }
                tap(128, 128)
                val counts = classified to read.size
                for (zoom in listOf(4.01, 4.49, 4.1)) { state.moveTo(center, zoom); frames(3) }
                assertEquals(counts, classified to read.size)
                state.moveTo(center, 4.5)
                until("main removed") { roads.selectedCount == 1 && pixel(128,128) == Color.Blue.toArgb() }
                tap(128, 128)
                threshold = 4.75
                until("no targets") { roads.selectedCount == 0 && pixel(128,128) != Color.Blue.toArgb() }
                tap(128, 128)
                items[0] = first.copy(id = "new")
                callback = 2
                state.moveTo(center, 5.0)
                until("new target") { roads.selectedCount == 1 && pixel(128,128) == Color.Blue.toArgb() }
                tap(128, 128)
                assertEquals(listOf("main1", "detail1", "map", "new2"), hits)
            }
        } finally { scene.close() }
    }

    @Test fun roadVisibilityCancelsStaleProjectionForSameId() = runBlocking(Dispatchers.Main) {
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val space = object : MapSpace<PixelPoint> by source.space {
            override fun project(point: PixelPoint): UnitPoint {
                if (point.x == 4077.25) {
                    started.countDown()
                    check(release.await(12, java.util.concurrent.TimeUnit.SECONDS))
                }
                return source.space.project(point)
            }
        }
        val src = TileSource("bands", space) { null }
        val base = line("route", 3900, 4292)
        val items = listOf(base, base.copy(version = 1,
            path = listOf(PixelPoint(4077.25, 4200.0), PixelPoint(4190.0, 4200.0))))
        val hits = mutableListOf<String>()
        lateinit var state: TileMapState<PixelPoint>
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            state = rememberTileMapState(center, 3.99)
            val layer = rememberRoads(state, items, Street::id, Street::path, visibleAt = {
                if (it.version == 0) ZoomRange(maxZoom = 4.0) else ZoomRange(4.0)
            })
            TileMap(src, state = state, onMapClick = { hits.add("map") }) {
                roads(layer, { Color.Red }) { street, _ -> hits.add(street.version.toString()) }
            }
        }
        try {
            with(scene) {
                until("overview") { pixel(128,128) == Color.Red.toArgb() }
                state.moveTo(center, 4.01)
                until("old path removed") { started.count == 0L && pixel(128,128) != Color.Red.toArgb() }
                tap(128,128)
                state.moveTo(center, 3.99)
                until("back before worker finishes") { pixel(128,128) == Color.Red.toArgb() }
                release.countDown()
                frames(8)
                tap(128,128)
                assertEquals(listOf("map", "0"), hits)
            }
        } finally {
            release.countDown()
            scene.close()
        }
    }

    @Test fun equivalentFreshRulesDoNotRestartTheIndex() = runBlocking(Dispatchers.Main) {
        val items = listOf(line("main", 3900, 4292), line("detail", 3910, 4292))
        var version by mutableIntStateOf(0)
        lateinit var current: RoadLayer<PixelPoint, Street>
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val state = rememberTileMapState(center, 3.0)
            val lower = version.toDouble() / 100.0
            current = rememberRoads(state, items, Street::id, Street::path, visibleAt = {
                ZoomRange(if (it.id == "detail") 4.0 else lower)
            })
            TileMap(source, state = state) { roads(current) }
        }
        try {
            with(scene) {
                until("initial") { current.selectedCount == 1 }
                val index = assertNotNull(current.index)
                for (step in 1..5) {
                    version = step
                    frames(5)
                    assertSame(index, current.index)
                }
            }
        } finally { scene.close() }
    }
    @Test fun preparesOnceWithoutExposingHiddenHitsAndRechecksPaths() = runBlocking(Dispatchers.Main) {
        val projections = java.util.concurrent.atomic.AtomicInteger()
        val space = object : MapSpace<PixelPoint> by source.space {
            override fun project(point: PixelPoint): UnitPoint {
                if (point.x == 4077.25) projections.incrementAndGet()
                return source.space.project(point)
            }
        }
        val map = TileSource("plan",space) { null }
        val hidden = Street("detail",listOf(PixelPoint(4077.25,4096.0), PixelPoint(4118.0,4096.0)))
        var items by mutableStateOf(RoadItems(List(511) { line("out$it",10,50,20) } +
            line("main",3900,4292) + hidden))
        var forecast by mutableDoubleStateOf(3.8)
        val hits=mutableListOf<String>()
        lateinit var state:TileMapState<PixelPoint>
        lateinit var layer:RoadLayer<PixelPoint,Street>
        val selector:(Street)->ZoomRange={ if(it.id=="detail") ZoomRange(4.0) else ZoomRange() }
        val scene=ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state=rememberTileMapState(center,3.99)
            layer=rememberRoads(state,items,Street::id,Street::path,
                prepareAtZoom=forecast,visibleAt=selector)
            TileMap(map,state=state) { roads(layer) { item,_ -> hits.add(item.id) } }
        }
        try {
            with(scene) {
                until("visible") { layer.selectedCount==1 }
                frames(22)
                assertEquals(0,projections.get())
                forecast=4.0
                until("preparation ran") { projections.get()>0 }
                frames(8)
                val n=projections.get()
                assertEquals(1,layer.selectedCount)
                tap(128,128)
                state.moveTo(center,4.0)
                until("prepared band") { layer.selectedCount==2 }
                tap(128,128)
                assertEquals(n,projections.get(),"projection repeated after crossing")
                state.moveTo(center,3.99)
                until("out") { layer.selectedCount==1 }
                items=items.updated(items.lastIndex,hidden.copy(path=listOf(PixelPoint(4000.0,4200.0),PixelPoint(4200.0,4200.0))))
                frames(20)
                state.moveTo(center,4.0)
                until("changed target") { layer.selectedCount==2 }
                tap(128,128)
                assertEquals(listOf("main","detail","main"),hits)
            }
        } finally { scene.close() }
    }

    @Test fun cancelObsoletePreparedBandOnReplacement() = runBlocking(Dispatchers.Main) {
        val entered=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val space=object: MapSpace<PixelPoint> by source.space {
            override fun project(point: PixelPoint): UnitPoint {
                if(point.x==4077.25) {
                    entered.countDown()
                    check(release.await(10,java.util.concurrent.TimeUnit.SECONDS))
                }
                return source.space.project(point)
            }
        }
        val map=TileSource("cancel",space) { null }
        val hidden=Street("detail",listOf(PixelPoint(4077.25,4096.0),PixelPoint(4120.0,4096.0)))
        var items by mutableStateOf(RoadItems(List(512) { line("out$it",10,50,20) }+hidden))
        val hits=mutableListOf<String>()
        lateinit var state: TileMapState<PixelPoint>
        lateinit var layer: RoadLayer<PixelPoint,Street>
        val scene=ImageComposeScene(256,256,Density(1f),coroutineContext=Dispatchers.Main) {
            state=rememberTileMapState(center,3.9)
            layer=rememberRoads(state,items,Street::id,Street::path,prepareAtZoom=4.0) {
                if(it.id=="detail") ZoomRange(4.0) else ZoomRange()
            }
            TileMap(map,state=state,onMapClick={hits.add("map")}) { roads(layer) { item,_ -> hits.add(item.id) } }
        }
        try {
            with(scene) {
                until("blocked") { entered.count==0L }
                items=items.updated(items.lastIndex,line("detail",3900,4292,4220))
                frames(3)
                release.countDown()
                state.moveTo(center,4.0)
                until("new band") { layer.selectedCount==1 }
                frames(12)
                tap(128,128)
                assertEquals(listOf("map"),hits)
            }
        } finally { release.countDown();scene.close() }
    }
}
