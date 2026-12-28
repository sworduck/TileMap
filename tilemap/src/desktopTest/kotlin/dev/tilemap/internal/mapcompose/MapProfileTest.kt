@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.*
import kotlinx.coroutines.*
import kotlinx.io.Buffer
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.core.TileStreamProvider
import dev.tilemap.internal.engine.ui.MapUI
import dev.tilemap.internal.engine.ui.layout.Forced
import dev.tilemap.internal.engine.ui.state.MapState
import dev.tilemap.internal.engine.ui.state.markers.model.RenderingStrategy
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*
import kotlin.test.*

private data class Work(val name: String, val size: Int, val visible: Int = size, val missing: Int = 0)
private data class Pin(val id: Int, val point: PixelPoint)
private class Seen(val expected: Int) {
    val ids = mutableSetOf<Int>()
    var start = 0L
    var first = 0L
    var all = 0L
    fun seen(id: Int) {
        if (id >= expected || !ids.add(id)) return
        if (ids.size == 1) first = System.nanoTime() - start
        if (ids.size == expected) all = System.nanoTime() - start
    }
}

@Composable private fun ProbePin(id: Int, seen: Seen, standard: Boolean) {
    if (standard) {
        Box(Modifier.drawWithContent { drawContent(); seen.seen(id) }) { DefaultMapMarker() }
        return
    }
    Box(Modifier.size(3.dp).drawBehind { drawCircle(Color.Blue); seen.seen(id) })
}

/** These are wall times from the headless renderer, not Android frame timings. */
class MapProfileTest {
    private val full = java.lang.Boolean.getBoolean("tilemap.profile")
    private val output = File("build/profile/desktop.csv")
    private val image = png()
    private val track by lazy {
        System.getProperty("tilemap.track")?.let { file ->
            File(file).readLines().map { row ->
                val (x, y) = row.split(',')
                PixelPoint(256 + x.toDouble(), 256 + y.toDouble())
            }
        } ?: List(10000) { PixelPoint(300.0 + it / 24.0, 512.0 + 170 * sin(it / 200.0)) }
    }

    @Test fun compareMountedMaps() = runBlocking(Dispatchers.Main) {
        output.parentFile.mkdirs()
        output.writeText("case,engine,run,size,visible,firstTileUs,firstUs,allUs,insertUs,pan50Us,pan95Us,pan99Us,maxUiUs,heapMiB,loads,commands,dslUs,diffUs,applyUs,maxBatchUs,queuePeak,dropped,editUs\n")
        val tasks = listOf(Work("empty", 0), Work("pins", 100), Work("pins", 1000),
            Work("track", 0)) + if (!full) emptyList() else listOf(Work("pins", 7000),
            Work("actions",1000), Work("sparseActions",1000,200), Work("partial",1000,200), Work("filtered",200),
            Work("halfMissing",100,missing = 50), Work("allMissing",100,missing = 100),
            Work("first",1000), Work("last",1000), Work("churn",1000))
        val selected = System.getProperty("tilemap.cases").split(",")
        val diagnostics = listOf(Work("burst", 3000), Work("sparse", 3000, 600))
        val pins = listOf(Work("standard", 100), Work("standard", 1000), Work("standardActions", 1000))
        val workloads = if (selected == listOf("")) tasks else (tasks + diagnostics + pins).filter {
            it.name in selected || it.name + it.size in selected
        }
        require(workloads.isNotEmpty()) { "Unknown profile cases: $selected" }
        val runs = System.getProperty("tilemap.runs")?.toInt() ?: if (full) 5 else 1
        for (work in workloads) {
            val engines = if (work.name == "track") listOf("MapUI","TileMap","DefaultPath")
                else if (work in diagnostics) listOf("MapUI", "Batch128", "Lazy128", "TileMap")
                else listOf("MapUI","TileMap")
            for (run in (if (full) 0..runs else 1..runs)) {
                for (engine in if (run % 2 == 0) engines else engines.reversed()) {
                    withTimeout(150_000) { measure(work, engine, run) }
                }
            }
        }
    }

    private suspend fun measure(work: Work, engine: String, run: Int) {
        val wrap = engine == "TileMap"
        val camera = TileMapState(PixelPoint(512.0,512.0), 2.0)
        val metrics = MapMetrics()
        val loads = AtomicInteger()
        val grid = PixelSpace("profile", 1024, 1024, 3)
        fun fetch(x: Int, y: Int): ByteArray? {
            loads.incrementAndGet()
            return image.takeIf { (x + y) % 2 * 50 >= work.missing }
        }
        val source = TileSource("local", grid) { fetch(it.x, it.y) }
        val map = if (wrap) null else MapState(3,1024,1024,256,4) {
            minimumScaleMode(Forced(0.25)); maxScale(1.0); scale(1.0); scroll(.5,.5)
        }.apply {
            disableFadeIn(); disableRotation(); setMapBackground(Color.White)
            addLayer(TileStreamProvider { row, col, _ -> fetch(col,row)?.let { Buffer().apply { write(it) } } })
        }
        val lazy = engine == "Lazy128"
        if (lazy) map!!.addLazyLoader("probe")
        val seen = Seen(work.visible)
        val pins = List(work.size) { i ->
            val cols = ceil(sqrt(work.size.toDouble())).toInt()
            Pin(i, PixelPoint(if (i < work.visible) 308.0 + 408.0 * (i % cols) / cols else 90.0,
                308.0 + 408.0 * (i / cols) / cols))
        }
        var current by mutableStateOf(emptyList<Pin>())
        var path by mutableStateOf(emptyList<PixelPoint>())
        val route = if (work.name == "track") track else emptyList()
        val standard = work.name.startsWith("standard")
        val interactive = work.name in setOf("actions", "sparseActions", "standardActions")
        val runtime = Runtime.getRuntime()
        var heap = 0L
        var longest = 0L
        val opened = System.nanoTime()
        var firstTile = 0L
        val pan = mutableListOf<Long>()
        var directCommands = 0
        fun add(pin: Pin) {
            val p = grid.project(pin.point)
            map!!.addMarker(pin.id.toString(), p.x,p.y, relativeOffset = Offset(-.5f,-.5f),
                clickable = interactive, renderingStrategy = if (lazy) RenderingStrategy.LazyLoading("probe")
                    else RenderingStrategy.Default) { ProbePin(pin.id, seen, standard) }
            directCommands++
        }
        try {
            withScene(512, content = {
                if (map != null) MapUI(Modifier.fillMaxSize(), map)
                else CompositionLocalProvider(LocalMapMetrics provides metrics) {
                    TileMap(source, state = camera, style = flat) {
                        markers(current, key = { it.id.toString() }, position = { it.point },
                            anchor = Offset(.5f,.5f), contentDescription = { if (interactive) "Pin ${it.id}" else null },
                            onClick = if (interactive) ({ _: Pin -> }) else null) { ProbePin(it.id, seen, standard) }
                        if (path.isNotEmpty()) polyline("track",path,Color.Red,4.dp)
                    }
                }
            }) {
                suspend fun sample(phase: Boolean = false, edit: suspend () -> Unit = {}) {
                    val before = System.nanoTime()
                    edit()
                    render(System.nanoTime()).close()
                    val dt = System.nanoTime() - before
                    longest = maxOf(longest, dt)
                    if (phase) pan += dt
                    heap = maxOf(heap, runtime.totalMemory() - runtime.freeMemory())
                    delay(1)
                }
                until("profile startup") {
                    if (loads.get() < 4 || (wrap && !camera.isReady)) false
                    else if (work.missing == 100) true
                    else frame { it.getColor(if (work.missing == 50) 326 else 70,70) == MINT }.also {
                        if (it) firstTile = System.nanoTime() - opened
                    }
                }
                frames(3)
                seen.start = System.nanoTime()
                sample {
                    current = pins
                    path = route
                    if (map != null) {
                        if (engine != "Batch128" && !lazy) pins.forEach(::add)
                        if (route.isNotEmpty()) {
                            map.addPath("track", color = Color.Red, width = 4.dp,
                                simplify = if (engine == "DefaultPath") null else 0f) {
                                for (p in route) addPoint(p.x / 1024, p.y / 1024)
                            }
                            directCommands++
                        }
                    }
                }
                if (engine == "Batch128" || lazy) {
                    for (batch in pins.chunked(128)) sample { batch.forEach(::add) }
                }
                while (seen.ids.size < work.visible || metrics.queued > 0) sample()
                if (route.isNotEmpty()) {
                    val p = route[1]
                    until("visible track") { frame {
                        it.getColor((p.x-256).roundToInt(),(p.y-256).roundToInt()) == 0xffff0000.toInt()
                    } }
                }
                val inserted = System.nanoTime() - seen.start
                assertEquals((0 until work.visible).toSet(), seen.ids)
                if (wrap) assertEquals(work.size + if (route.isEmpty()) 0 else 1, metrics.applied)
                val editStart = System.nanoTime()
                if (work.name == "first" || work.name == "last") {
                    val i = if (work.name == "first") 0 else pins.lastIndex
                    repeat(10) { tick ->
                        sample {
                            val target = pins[i].point.copy(x = pins[i].point.x + tick + 1.0)
                            if (map == null) current = pins.toMutableList().apply { set(i, Pin(i, target)) }
                            else { map.moveMarker(i.toString(), target.x / 1024, target.y / 1024); directCommands++ }
                        }
                        delay(((tick + 1) * 100L - (System.nanoTime() - editStart) / 1000000).coerceAtLeast(0))
                    }
                }
                if (work.name == "churn") {
                    for (n in listOf(80,1000,120,1000,80)) sample {
                        if (map != null) {
                            for (i in n until current.size) { check(map.removeMarker(i.toString())); directCommands++ }
                            for (i in current.size until n) add(pins[i])
                        }
                        current = pins.take(n)
                    }
                    repeat(2) { sample() }
                    while (metrics.queued > 0) sample()
                }
                val editTime = (System.nanoTime() - editStart) / 1000
                repeat(if (full) 40 else 12) { step ->
                    sample(true) {
                        val x = 512.0 + 34.0 * sin(step * .32)
                        if (map == null) camera.moveTo(PixelPoint(x,512.0))
                        else map.snapScrollTo(x / 1024, .5)
                    }
                }
                fun p(q: Double) = pan.sorted()[ceil(q * pan.size).toInt()-1] / 1000
                val row = listOf(work.name,engine,run,work.size,seen.ids.size,firstTile/1000,seen.first/1000,
                    seen.all/1000,inserted/1000,p(.50),p(.95),p(.99),longest/1000,heap / 1048576,loads.get(),
                    if (wrap) metrics.applied else directCommands,metrics.dslNs/1000,metrics.diffNs/1000,
                    metrics.applyNs/1000,metrics.longestBatchNs/1000,metrics.peakQueue,metrics.discarded,editTime)
                output.appendText(row.joinToString(",") + "\n")
            }
        } finally { map?.shutdown() }
        assertEquals(0, metrics.sessions)
        assertEquals(0, metrics.queued)
        withTimeout(5000) { while (metrics.writers != 0 || metrics.loads.active != 0) delay(1) }
    }
}
