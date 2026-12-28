package com.cottoloed.tesmcomposemap

import android.os.*
import android.util.Log
import android.view.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.math.*
import kotlin.random.Random

private const val TAG = "TileMapBench"
private val origin = GeoPoint(0.0, 0.0)
private data class PinSample(val id: String, val geo: GeoPoint)
private typealias Groups = List<MarkerCluster<GeoPoint, PinSample>>
private data class Sample(val time: Long, val total: Long, val budget: Long, val missed: Int)

private fun points(n: Int, dense: Boolean): List<PinSample> {
    val r = Random(431)
    return List(n) {
        val pos = if (dense) origin else GeoPoint((r.nextDouble() - .5) * 4.1, (r.nextDouble() - .5) * 3.3)
        PinSample(it.toString(), pos)
    }
}

/** Release configuration in a separate package. Uses only bundled tiles and the public TileMap API. */
class ClusterBenchmarkActivity : ComponentActivity() {
    private val handlerThread = HandlerThread("frame-sampling")
    private val draws = ArrayList<Long>()
    private val frames = ArrayList<Sample>()
    private val listener = Window.OnFrameMetricsAvailableListener { _, frame, drops ->
        val sample = Sample(frame.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
            frame.getMetric(FrameMetrics.TOTAL_DURATION),
            if (Build.VERSION.SDK_INT >= 31) frame.getMetric(FrameMetrics.DEADLINE) else -1L, drops)
        synchronized(frames) { frames.add(sample) }
    }
    private var data by mutableStateOf<List<PinSample>>(emptyList())
    private var options by mutableStateOf(ClusterOptions())
    private var groups: Groups = emptyList()
    private val mountedIds = hashSetOf<String>()
    private val mounted get() = mountedIds.size
    private var peak = 0
    private var optionsForWindow = MarkerVirtualization()
    private var width = 0
    private var height = 0
    private var publishes = 0
    private var publishedAt = 0L
    private var gestures = 0
    private var touches = 0
    private var lastDown = 0L
    private var dragStart = 0L
    private var firstMove = 0L
    private var focus = origin
    private var trackTouch = false
    private lateinit var camera: TileMapState<GeoPoint>
    private var phase = "setup"
    private val runId by lazy { intent.getIntExtra("run",0) }
    private val mode by lazy { intent.getStringExtra("mode")?.takeIf {
        it in setOf("city","stress","touch","dense","radius","baseline","small","split","plain","sweep","touch14")
    } ?: "city" }
    private fun note(msg: String) = Log.i(TAG,"$mode|$runId|$msg")
    private fun now() = System.nanoTime()
    private fun ms(n: Long) = n / 1_000_000.0

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (trackTouch && event.actionMasked == MotionEvent.ACTION_DOWN) {
            lastDown = now()
            focus = camera.center
            dragStart = 0
            firstMove = 0
            touches++
        }
        return super.dispatchTouchEvent(event)
    }

    @Composable
    private fun Mounted(id: String) {
        DisposableEffect(id) {
            check(mountedIds.add(id))
            peak = max(peak,mounted)
            onDispose { check(mountedIds.remove(id)) }
        }
    }

    private fun requiredIds(margin: Float): Set<String> {
        val policy = optionsForWindow
        val keepAll = !policy.enabled || groups.size < policy.minCount
        return groups.mapNotNullTo(HashSet()) { group ->
            val p = camera.pointToScreen(group.position)
            group.id.takeIf { keepAll || p != null &&
                p.x in -margin..(width + margin) && p.y in -margin..(height + margin) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handlerThread.start()
        window.addOnFrameMetricsAvailableListener(listener,Handler(handlerThread.looper))
        val bytes = assets.open("city/0/0/0.png").use { it.readBytes() }
        val source = xyzTileSource("bench",0..16) { bytes }
        val style = TileMapStyle(fadeInMillis = 0)
        window.decorView.viewTreeObserver.addOnDrawListener {
            draws.add(now())
            if (trackTouch && dragStart > 0 && firstMove == 0L && camera.center != focus) {
                firstMove = now()
                note("drag|$touches|${ms(dragStart-lastDown)}|${ms(firstMove-dragStart)}")
            }
        }
        setContent {
            camera = rememberTileMapState(origin,9.0)
            val clustered = rememberMarkerClusters(camera, data, PinSample::id, PinSample::geo,
                options = options, onItemClick = {})
            val policy = LocalMarkerVirtualization.current
            SideEffect {
                optionsForWindow = policy
                if (groups !== clustered.groups) {
                    publishedAt = now()
                    groups = clustered.groups
                    publishes++
                }
            }
            TileMap(source, modifier = Modifier.onSizeChanged { width = it.width; height = it.height },
                state = camera,style = style,onGestureStart = {
                gestures++
                if (trackTouch) dragStart = now()
            }) {
                if (mode == "plain") clusteredMarkers(clustered)
                else clusteredMarkers(clustered,
                    clusterContent = { Mounted(it.id); DefaultClusterMarker(it.items.size) },
                    itemContent = { Mounted("p:" + it.id); ThemedMapMarker() })
            }
            LaunchedEffect(Unit) {
                try {
                    withTimeout(300_000) { runCase() }
                    note("done")
                } catch (f: Exception) {
                    note("FAIL|$phase|${f.javaClass.simpleName}|${f.message}|mounted=$mounted|groups=${groups.size}")
                } finally {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    override fun onDestroy() {
        window.removeOnFrameMetricsAvailableListener(listener)
        handlerThread.quitSafely()
        super.onDestroy()
    }

    private val ticks = ArrayList<Long>()
    private suspend fun frame(): Long {
        val time = withFrameNanos { it }
        ticks.add(now())
        return time
    }
    private suspend fun await(timeout: Long = 100_000, predicate: () -> Boolean) {
        withTimeout(timeout) { while (!predicate()) frame() }
    }

    private suspend fun measure(name: String, changed: Boolean = false, action: suspend () -> Unit) {
        phase = name
        peak = mounted
        val old = groups
        val before = publishes
        val started = now()
        action()
        if (changed) await { groups !== old && groups.isNotEmpty() }
        if (mode == "plain") {
            // Sampling window, not a measurement of the time until every slot is mounted.
            val windowMs = when(name) {
                "zoom14","collapse" -> 45_000
                "zoom13" -> 7_000
                "zoom12" -> 2_500
                else -> 1_000
            }
            while (ms(now()-started)<windowMs) frame()
        } else if (changed) {
            // Verify real marker identities after new data/level, not all off-screen groups.
            val margin = (optionsForWindow.overscan.value + 32f) * resources.displayMetrics.density + 1f
            val expected = requiredIds(margin)
            await(12_000) { mountedIds == expected }
        }
        val ready = now()
        frame()
        frame()
        val until = now()
        // Let the listener on the frame-metrics thread drain outside the sample.
        delay(220)
        if (changed) {
            val gaps = (listOf(started) + ticks.filter { it >= started && it <= until })
                .zipWithNext { a,b -> ms(b-a) }
            note("tick|$name|${gaps.size}|${gaps.maxOrNull()}|${gaps.count { it>100 }}|${gaps.count { it>500 }}")
        }
        val raw = synchronized(frames) { frames.filter { it.time >= started && it.time < until } }
        val samples = raw.distinctBy { it.time }
        val painted = draws.filter { it >= started && it < until }
        val intervals = painted.zipWithNext { a,b -> (b-a)/1000 }
        note("draw|$name|${painted.size}|${raw.size}|${samples.size}|${ms((painted.firstOrNull() ?: started) - started)}")
        intervals.chunked(90).forEach { note("intervals|$name|" + it.joinToString(",")) }
        check(!changed || publishedAt <= ready)
        val visible = groups.count { group ->
            val p = camera.pointToScreen(group.position)
            p != null && p.x in 0f..window.decorView.width.toFloat() && p.y in 0f..window.decorView.height.toFloat()
        }
        val values = groups.flatMap { it.items }
        check(values.size == data.size && values.toSet().size == data.size && values.toHashSet().containsAll(data))
        if (mode != "plain") {
            val required = requiredIds(optionsForWindow.overscan.value * resources.displayMetrics.density)
            check(mountedIds.containsAll(required)) { "Missing ${required - mountedIds}" }
            check(mountedIds.all(groups.mapTo(hashSetOf()) { it.id }::contains))
            note("clipped|$name|$mounted")
            note("coverage|$name|${required.size}|$mounted|$peak")
        }
        if (name.startsWith("pan")) check(publishes == before)
        val pss = Debug.getPss()
        val heap = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 }
        note("case|$name|${data.size}|${groups.size}|$visible|${camera.zoom}|${publishes-before}|" +
            "${if (publishes == before) -1.0 else ms(publishedAt-started)}|${if (mode == "plain") -1.0 else ms(ready-started)}|${ms(until-started)}|" +
            "$pss|$heap|${samples.size}|${samples.sumOf { it.missed }}|${camera.loadState.phase}")
        samples.chunked(38).forEach { row ->
            note("frames|$name|" + row.joinToString(",") { "${it.total/1000}:${it.budget/1000}" })
        }
    }

    private suspend fun drag(name: String, shift: Double) {
        val initial = camera.center.longitude
        val end = initial + shift
        measure("pan$name") {
            val start = frame()
            do {
                val fraction = ((frame() - start) / 2_000_000_000.0).coerceIn(0.0,1.0)
                camera.moveTo(GeoPoint(0.0,initial + shift*fraction))
            } while (fraction < 1.0)
        }
        check(abs(camera.center.longitude-end)<0.005)
    }

    @Suppress("DEPRECATION")
    private suspend fun runCase() {
        await { camera.isReady && camera.loadState.phase == TileLoadPhase.Complete }
        delay(500)
        note("init|${window.decorView.width}|${window.decorView.height}|${resources.displayMetrics.density}|" +
            "${windowManager.defaultDisplay.refreshRate}|${Debug.getPss()}|${Runtime.getRuntime().maxMemory()/1024}")
        val count = when(mode) { "baseline" -> 0; "small" -> 1000; else -> 10_000 }
        val dataset = points(count,mode == "dense")
        if (mode == "radius") options = ClusterOptions(radius = 80.dp)
        // Warm up the camera without clusters. Time initial grouping separately.
        camera.moveTo(GeoPoint(0.0,.04))
        frame()
        camera.moveTo(origin)
        delay(300)
        if (count > 0) measure("load",true) { data = dataset }
        if (mode == "sweep") {
            measure("far",true) { camera.moveTo(origin,14.0) }
            repeat(12) { i ->
                val center = GeoPoint(.18*sin(i.toDouble()),.35*cos(i.toDouble()))
                measure("jump$i") { camera.moveTo(center,14.0) }
            }
            repeat(20) { i ->
                camera.moveTo(origin,if (i%2 == 0) 9.0 else 14.0)
                frame()
                frame()
            }
            delay(600)
            measure("settled") { }
            check(groups.size == 8269)
            measure("back",true) { camera.moveTo(origin,9.0) }
            return
        }
        if (mode == "touch14") measure("far",true) { camera.moveTo(origin,14.0) }
        if (mode == "touch" || mode == "touch14") {
            val before = gestures
            measure("touch") {
                trackTouch = true
                note("touchReady")
                delay(10_000)
                trackTouch = false
            }
            note("touchEnd|$touches|${gestures-before}")
            check(touches >= 4 && gestures-before == touches)
            return
        }
        if (mode == "dense") {
            check(groups.size == 1)
            drag("9",.84)
            return
        }
        if (mode != "stress" && mode != "split" && mode != "plain") {
            drag("9",.84)
            measure("animate") {
                camera.animateTo(origin,11.15)
                if (count > 0) await { groups.size > 120 || count == 1000 }
                delay(250)
            }
            await { abs(camera.zoom-11.15)<.05 && camera.isViewportSettled }
            drag("11",.21)
            measure("return",count > 0) { camera.moveTo(origin,9.0) }
            if (count == 10_000) {
                val filtered = dataset.filterIndexed { index, _ -> index % 2 == 0 }
                measure("filter",true) { data = filtered }
                measure("restore",true) { data = dataset }
            }
        } else {
            for (z in (if (mode == "split") listOf(12,14) else listOf(10,11,12,13,14))) {
                measure("zoom$z",true) { camera.moveTo(origin,z.toDouble()) }
                drag(z.toString(),.84/2.0.pow(z-9))
            }
            measure("collapse",true) { camera.moveTo(origin,9.0) }
        }
    }
}
