package dev.tilemap.androidexample

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

/** Installed consumer, no access to engine internals. Coordinates are relative to the measured map. */
class DeviceContractTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val white = TileMapStyle(background = Color.White, fadeInMillis = 0)
    private val paper = PixelSpace("sheet", 1024, 1024, 3)
    private val middle = PixelPoint(512.0, 512.0)
    private var origin = Offset.Unspecified

    private fun metric(value: String) {
        runner.sendStatus(0, android.os.Bundle().apply { putString("stream","\n$value\n") })
    }

    private fun scenario(block: suspend CoroutineScope.(MainActivity) -> Unit) {
        val launch = Intent(runner.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = runner.startActivitySync(launch) as MainActivity
        try {
            runBlocking {
                withContext(Dispatchers.Main) { withTimeout(150000) { block(activity) } }
            }
        } finally {
            runner.runOnMainSync { activity.finish() }
        }
    }

    private suspend fun MainActivity.scene(side: Int = 512, content: @Composable () -> Unit) {
        val laidOut = CompletableDeferred<Unit>()
        setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // Exact geometry fixtures independent of display density. Native-density tests live separately.
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    Box(Modifier.requiredSize(side.dp).onGloballyPositioned {
                        origin = it.localToScreen(Offset.Zero)
                        laidOut.complete(Unit)
                    }) { content() }
                }
            }
        }
        withTimeout(20000) { laidOut.await() }
    }

    private suspend fun await(label: String, condition: () -> Boolean) {
        val result = withTimeoutOrNull(20000) {
            while (!condition()) delay(32)
            true
        }
        check(result == true) { "Timeout: $label" }
    }

    private fun image(rgb: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(rgb)
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
        } finally { bitmap.recycle() }
    }

    private suspend fun assertPixel(x: Int, y: Int, rgb: Int) {
        val point = origin + Offset(x.toFloat(), y.toFloat())
        var last = 0
        repeat(12) {
            delay(100)
            last = withContext(Dispatchers.IO) {
                val b = checkNotNull(runner.uiAutomation.takeScreenshot())
                try { b.getPixel(point.x.roundToInt(), point.y.roundToInt()) } finally { b.recycle() }
            }
            if (listOf(0, 8, 16).all { shift ->
                abs(((last ushr shift) and 255) - ((rgb ushr shift) and 255)) <= 8
            }) return
        }
        fail("pixel ($x,$y) expected ${rgb.toUInt().toString(16)}, saw ${last.toUInt().toString(16)}")
    }

    @Test fun timeoutReloadAndLateGeneration() = scenario { activity ->
        val red = image(android.graphics.Color.RED)
        val blue = image(android.graphics.Color.BLUE)
        val grid = PixelSpace("one", 256, 256, 1)
        val attempts = AtomicInteger()
        val errors = mutableListOf<TileError>()
        val waiting = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val committed = CompletableDeferred<Unit>()
        val latest = CompletableDeferred<Unit>()
        var version by mutableIntStateOf(0)
        lateinit var state: TileMapState<PixelPoint>
        activity.scene(256) {
            val v = version
            val source = TileSource("one", grid, revision = v.toString()) {
                when {
                    attempts.incrementAndGet() == 1 -> withTimeout(20) { delay(1000); red }
                    v == 1 -> {
                        waiting.complete(Unit)
                        withContext(NonCancellable) { withTimeout(10000) { finish.await() } }
                        red
                    }
                    v == 2 -> { latest.complete(Unit); blue }
                    else -> red
                }
            }
            state = rememberTileMapState(PixelPoint(128.0,128.0), 0.0)
            TileMap(source, state = state, style = white, onTileError = { errors += it })
            SideEffect { if (v == 2) committed.complete(Unit) }
        }
        try {
            await("timeout") { errors.isNotEmpty() }
            assertEquals(TileErrorKind.TIMEOUT, errors.single().kind)
            assertEquals(errors.single(),state.tileError)
            state.reloadTiles()
            assertNull(state.tileError)
            assertPixel(100,100,android.graphics.Color.RED)
            assertEquals(2, attempts.get())
            version = 1
            withTimeout(10000) { waiting.await() }
            version = 2
            withTimeout(10000) { committed.await() }
            // Hold the old load beyond the new revision. A non-cooperative request may serialize
            // the next fetch for the same cell. Record this separately from eventual correctness.
            val concurrent = withTimeoutOrNull(1800) { latest.await(); true } == true
            metric("sameCellStartedBeforeRelease=$concurrent")
            finish.complete(Unit)
            withTimeout(10000) { latest.await() }
            assertPixel(100,100,android.graphics.Color.BLUE)
            delay(500)
            assertPixel(100,100,android.graphics.Color.BLUE)
            assertEquals(4,attempts.get())
            assertEquals(1,errors.size)
        } finally { finish.complete(Unit) }
    }

    @Test fun overviewAndDetailUseSameSixteenCells() = scenario { activity ->
        val requests = ConcurrentHashMap.newKeySet<TileId>()
        val png = image(android.graphics.Color.GREEN)
        val source = TileSource("one-z", PixelSpace("warehouse",1024,1024,1)) {
            requests.add(it)
            png
        }
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle,-1.0)
            TileMap(source, state = state, style = white, behavior = TileMapBehavior(minDisplayZoom = -1.0))
        }
        await("overview") { requests.size == 16 && state.isReady }
        for (x in listOf(8,504)) for (y in listOf(8,504)) assertPixel(x,y,android.graphics.Color.GREEN)
        state.moveTo(middle,0.0)
        assertEquals(0.0,state.zoom,1e-5)
        state.moveTo(middle,-1.0)
        assertEquals(-1.0,state.zoom,1e-5)
        val all = (0..3).flatMap { x -> (0..3).map { y -> TileId(0,x,y) } }.toSet()
        assertEquals(all,requests)
        assertEquals(512.0,state.pointToScreen(PixelPoint(1024.0,1024.0))!!.x.toDouble(),1.0)
    }

    @Test fun fitCoverRestoreAndRoundTrip() = scenario { activity ->
        var bottom by mutableIntStateOf(192)
        var idle = 0
        val source = TileSource("page",paper) { null }
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle,2.0)
            TileMap(source, state = state, style = white,
                contentPadding = PaddingValues(bottom = bottom.dp), onViewportIdle = { idle++ })
        }
        await("initial idle") { idle > 0 }
        val target = PixelPoint(563.2,1013.76)
        state.fitBounds(MapBounds(PixelPoint(460.8,890.88),target),16.dp)
        await("fitted") { state.isViewportSettled }
        val p = checkNotNull(state.pointToScreen(target))
        assertTrue("edge hidden: $p",p.y <= 305f && p.y >= 15f)
        val back = checkNotNull(state.screenToPoint(p))
        assertEquals(target.y, back.y, 1.0)
        bottom = 512
        await("fully covered") { !state.isReady }
        val count = idle
        delay(450)
        assertNull(state.viewport)
        assertEquals(count,idle)
        bottom = 192
        await("restored") { state.isReady && state.isViewportSettled }
        assertEquals(count+1,idle)
        assertTrue(checkNotNull(state.pointToScreen(target)).y <= 305f)
    }

    @Test fun lineReversalAndRemoval() = scenario { activity ->
        val source = TileSource("route",paper) { null }
        var points by mutableStateOf(listOf(128,448,192))
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle,2.0)
            TileMap(source,state = state,style = white) {
                polyline("route",points.map { PixelPoint(it + 256.0,512.0) },Color.Red,6.dp)
            }
        }
        await("path") { state.isReady }
        for (x in listOf(160,384)) assertPixel(x,256,android.graphics.Color.RED)
        points = listOf(128)
        assertPixel(384,256,android.graphics.Color.WHITE)
        points = emptyList()
        assertPixel(160,256,android.graphics.Color.WHITE)
        points = listOf(128,448,192)
        state.moveTo(middle,1.0)
        assertPixel(320,256,android.graphics.Color.RED)
    }

    // Input is injected on the test thread. Compose and camera commands remain on Main.
    private suspend fun gesture(from: Float, to: Float, pinch: Boolean = false) {
        val center = origin + Offset(256f,256f)
        withContext(Dispatchers.IO) {
            val start = SystemClock.uptimeMillis()
            val ids = Array(2) { i -> MotionEvent.PointerProperties().apply {
                id = i
                toolType = MotionEvent.TOOL_TYPE_FINGER
            } }
            fun send(action: Int, span: Float, count: Int) {
                val points = Array(2) { i -> MotionEvent.PointerCoords().apply {
                    x = center.x + (if (i == 0) span else -span)
                    y = center.y
                    pressure = 1f
                    size = .5f
                } }
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, count, ids, points,
                    0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                try { runner.sendPointerSync(event) } finally { event.recycle() }
            }
            val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            send(MotionEvent.ACTION_DOWN,from,1)
            try {
                if (pinch) send(MotionEvent.ACTION_POINTER_DOWN or second,from,2)
                if (from != to) repeat(12) { i ->
                    SystemClock.sleep(18)
                    send(MotionEvent.ACTION_MOVE,from + (to-from)*(i+1)/12,if (pinch) 2 else 1)
                }
                if (pinch) send(MotionEvent.ACTION_POINTER_UP or second,to,2)
            } finally { send(MotionEvent.ACTION_UP,to,1) }
        }
    }

    @Test fun panPinchAndDisabledInput() = scenario { activity ->
        val sheet = TileSource("pan",PixelSpace("large",8192,8192,6)) { null }
        var enabled by mutableStateOf(true)
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(PixelPoint(4096.0,4096.0),3.0)
            TileMap(sheet,state = state,style = white,
                behavior = TileMapBehavior(panEnabled = enabled, zoomEnabled = enabled))
        }
        await("input") { state.isViewportSettled }
        gesture(64f,160f,pinch = true)
        await("pinch") { state.zoom > 3.25 && state.isViewportSettled }
        val before = state.center
        gesture(88f,-88f)
        await("pan") { state.center.x > before.x + 10 && state.isViewportSettled }
        enabled = false
        delay(400)
        val frozen = state.viewport
        gesture(64f,160f,pinch = true)
        gesture(80f,-80f)
        delay(450)
        assertEquals(frozen,state.viewport)
        state.moveTo(PixelPoint(4096.0,4096.0),4.0)
        assertEquals(4.0,state.zoom,.001)
    }

    @Test fun indexedHighZoomTapAndReplacement() = scenario { activity ->
        val space = WebMercatorSpace(16..20)
        val tile = TileSource("world",space) { null }
        val target = space.unproject(UnitPoint(.75 + 132.0 / space.grid.widthPx, .5))
        val hits = mutableListOf<String>()
        var top by mutableStateOf(true)
        var label by mutableStateOf("first")
        lateinit var state: TileMapState<GeoPoint>
        activity.scene {
            state = rememberTileMapState(target,20.0)
            val action = label
            TileMap(tile, state = state, style = white, onMapClick = { hits += "map" }) {
                repeat(160) { i ->
                    marker("other-$i", GeoPoint(10.0, i.toDouble()), contentDescription = "other-$i",
                        onClick = { hits += "other" })
                }
                marker("low",target,Offset(.5f,.5f),contentDescription = "lower",onClick = { hits += "low" }) {
                    Box(Modifier.size(48.dp).background(Color.Red))
                }
                if (top) marker("high",target,Offset(.5f,.5f),zIndex = 1f,contentDescription = action,
                    onClick = { hits += action }) { Box(Modifier.size(48.dp).background(Color.Blue)) }
            }
        }
        await("ready") { state.isViewportSettled }
        assertPixel(256,256,android.graphics.Color.BLUE)
        gesture(0f,0f)
        await("tap") { hits.size == 1 }
        state.moveTo(space.unproject(UnitPoint(.75,.5)))
        label = "latest"
        assertPixel(388,256,android.graphics.Color.BLUE)
        delay(300)
        gesture(132f,132f)
        await("updated") { hits.size >= 2 }
        top = false
        assertPixel(388,256,android.graphics.Color.RED)
        delay(300)
        gesture(132f,132f)
        delay(500)
        assertEquals(listOf("first","latest","low"),hits)
    }

    @Test fun replaceOwnerWhileRequestIsPending() = scenario { activity ->
        val active = AtomicInteger()
        val calls = AtomicInteger()
        val cancelled = AtomicInteger()
        val errors = mutableListOf<TileError>()
        val cycles = (InstrumentationRegistry.getArguments().getString("cycles")?.toInt() ?: 30)
        require(cycles in 1..1000)
        val screen = PixelSpace("owner",256,256,1)
        var id by mutableIntStateOf(0)
        activity.scene(256) {
            if (id >= 0) key(id) {
                val source = TileSource("owner-$id",screen) {
                    active.incrementAndGet()
                    calls.incrementAndGet()
                    try { awaitCancellation() }
                    finally {
                        active.decrementAndGet()
                        cancelled.incrementAndGet()
                    }
                }
                TileMap(source,style = white,onTileError = { errors += it })
            }
        }
        withTimeout(120000) {
            repeat(cycles) { index ->
                id = index
                await("start $index") { calls.get() >= index + 1 && active.get() == 1 }
                id = -1
                await("cancel $index") { active.get() == 0 && cancelled.get() == calls.get() }
            }
        }
        val complete = calls.get()
        delay(500)
        assertEquals(complete,calls.get())
        assertEquals(complete,cancelled.get())
        assertTrue(errors.isEmpty())
    }

    @Test fun interruptAndSupersedeCameraCommands() = scenario { activity ->
        val source = TileSource("commands",paper) { null }
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle,2.0)
            TileMap(source,state = state,style = white)
        }
        await("camera") { state.isViewportSettled }
        val previous = launch(start = CoroutineStart.UNDISPATCHED) {
            state.animateTo(PixelPoint(700.0,700.0),2.0)
        }
        delay(40)
        state.moveTo(PixelPoint(360.0,375.0),2.0)
        previous.join()
        assertTrue(previous.isCancelled)
        delay(1000)
        assertEquals(360.0,state.center.x,1.0)
        assertEquals(375.0,state.center.y,1.0)
        val next = launch(start = CoroutineStart.UNDISPATCHED) { state.animateTo(middle,2.0) }
        delay(40)
        state.stop()
        next.join()
        val frozen = state.viewport
        delay(1000)
        assertEquals(frozen,state.viewport)
    }

    @Test fun liveFeedThenDrain() = scenario { activity ->
        val source = TileSource("moving",paper) { null }
        val seen = mutableSetOf<Int>()
        val ids = (0 until 1000).toList()
        val stopped = CompletableDeferred<Int>()
        val stateReady = CompletableDeferred<Unit>()
        var batch by mutableIntStateOf(-1)
        activity.scene {
            val state = rememberTileMapState(middle,2.0)
            val tick = batch
            TileMap(source,state = state,style = white) {
                if (tick >= 0) markers(ids, key = { "id-$it" }, position = {
                    PixelPoint(290.0 + it % 40 * 11 + tick % 6,300.0 + it / 40 * 15)
                }) { i ->
                    Box(Modifier.size(4.dp).drawBehind { drawCircle(Color.Blue); seen += i })
                }
            }
            LaunchedEffect(Unit) {
                snapshotFlow { state.isReady }.first { it }
                stateReady.complete(Unit)
                repeat(60) { n -> withFrameNanos { }; batch = n }
                withFrameNanos { }
                stopped.complete(seen.size)
            }
        }
        withTimeout(15000) { stateReady.await() }
        val shown = withTimeout(60000) { stopped.await() }
        val start = SystemClock.elapsedRealtime()
        await("all markers after stop") { seen.size == 1000 }
        val tail = SystemClock.elapsedRealtime() - start
        metric("liveFeed seenBeforeStop=$shown seenAfterStop=${seen.size} drainMs=$tail")
        assertEquals(ids.toSet(),seen)
        assertEquals("Missing ids during active updates", ids.size, shown)
    }

    @Test fun hardSwitchDoesNotReuseMapOrMarker() = scenario { activity ->
        val red = image(android.graphics.Color.RED)
        val blue = image(android.graphics.Color.BLUE)
        val open = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val sheet = PixelSpace("same-grid",256,256,1)
        var b by mutableStateOf(false)
        val hits = mutableListOf<String>()
        activity.scene(256) {
            val other = b
            key(other) {
                val source = TileSource("same-source",sheet) {
                    if (other) {
                        started.complete(Unit)
                        open.await()
                        blue
                    } else red
                }
                TileMap(source,style = white) {
                    if (!other) marker("id",PixelPoint(128.0,128.0),Offset(.5f,.5f),
                        contentDescription = "Old",onClick = { hits += "old" }) {
                        Box(Modifier.size(48.dp).background(Color.Green))
                    }
                }
            }
        }
        assertPixel(48,48,android.graphics.Color.RED)
        assertPixel(128,128,android.graphics.Color.GREEN)
        b = true
        withTimeout(10000) { started.await() }
        assertPixel(48,48,android.graphics.Color.WHITE)
        assertPixel(128,128,android.graphics.Color.WHITE)
        open.complete(Unit)
        assertPixel(48,48,android.graphics.Color.BLUE)
        assertPixel(128,128,android.graphics.Color.BLUE)
        b = false
        assertPixel(48,48,android.graphics.Color.RED)
        assertPixel(128,128,android.graphics.Color.GREEN)
    }

    @Test fun independentMapsAndErrors() = scenario { activity ->
        val fail = TileSource("left", paper) { error("fixture") }
        val png = image(android.graphics.Color.GREEN)
        val data = TileSource("right", paper) { png }
        val errors = mutableListOf<TileError>()
        val unexpected = mutableListOf<TileError>()
        var both by mutableStateOf(true)
        lateinit var left: TileMapState<PixelPoint>
        lateinit var right: TileMapState<PixelPoint>
        activity.scene {
            left = rememberTileMapState(middle, 2.0)
            right = rememberTileMapState(middle, 2.0)
            Row {
                Box(Modifier.size(256.dp)) {
                    if (both) TileMap(fail, state = left, style = white, onTileError = { errors += it })
                }
                Box(Modifier.size(256.dp)) {
                    TileMap(data, state = right, style = white, onTileError = { unexpected += it })
                }
            }
        }
        await("both") { errors.isNotEmpty() && left.isViewportSettled && right.isViewportSettled }
        assertPixel(128,128,android.graphics.Color.WHITE)
        assertPixel(384,128,android.graphics.Color.GREEN)
        left.moveTo(PixelPoint(700.0,700.0))
        assertEquals(512.0, right.center.x, 1.0)
        both = false
        await("left detached") { !left.isReady }
        right.moveTo(PixelPoint(320.0,330.0))
        await("right only") { right.isViewportSettled }
        assertEquals(320.0, right.center.x, 1.0)
        assertPixel(384,128,android.graphics.Color.GREEN)
        assertTrue(errors.all { it.kind == TileErrorKind.PROVIDER })
        assertNull(left.tileError)
        assertNull(right.tileError)
        assertTrue(unexpected.isEmpty())
    }

    @Test fun zeroSizeThenResumeOnce() = scenario { activity ->
        val source = TileSource("size",paper) { null }
        lateinit var state: TileMapState<PixelPoint>
        var size by mutableStateOf(IntSize(512,512))
        var events = 0
        activity.scene {
            state = rememberTileMapState(middle, 2.0)
            Box(Modifier.requiredSize(size.width.dp, size.height.dp)) {
                TileMap(source, state = state, style = white, onViewportIdle = { events++ })
            }
        }
        await("initial size") { events == 1 }
        for (value in listOf(IntSize(0,512),IntSize(512,0),IntSize.Zero)) {
            size = value
            delay(450)
            assertFalse(state.isReady)
            assertFalse(state.isViewportSettled)
            assertNull(state.viewport)
            assertEquals(1,events)
        }
        size = IntSize(512,512)
        await("restored size") { events == 2 && state.isViewportSettled }
        delay(500)
        assertEquals(2,events)
        assertEquals(512.0,state.center.x,1.0)
    }

    @Test fun lateIdleListenerAndFractionalProjection() = scenario { activity ->
        val source = TileSource("late", paper) { null }
        lateinit var state: TileMapState<PixelPoint>
        var listener by mutableIntStateOf(0)
        val events = mutableListOf<Int>()
        activity.scene {
            val selected = listener
            state = rememberTileMapState(middle, 1.75)
            TileMap(source, state = state, style = white,
                contentPadding = PaddingValues(start = 23.dp, top = 39.dp, end = 57.dp, bottom = 81.dp),
                onViewportIdle = if (selected == 0) null else ({ events += selected }))
        }
        await("no listener") { state.isViewportSettled }
        listener = 1
        delay(600)
        assertTrue(events.isEmpty())
        for (x in listOf(40f,256f,440f)) for (y in listOf(60f,256f,400f)) {
            val xy = Offset(x,y)
            val result = checkNotNull(state.pointToScreen(checkNotNull(state.screenToPoint(xy))))
            assertTrue((result - xy).getDistance() <= 1f)
        }
        val motion = launch { state.animateTo(PixelPoint(650.0,540.0),1.9) }
        await("in motion") { !state.isViewportSettled }
        listener = 2
        motion.join()
        await("new listener") { state.isViewportSettled && events.isNotEmpty() }
        delay(450)
        assertEquals(listOf(2),events)
    }

    @Test fun overlappingEqualZAndEdgeTaps() = scenario { activity ->
        val source = TileSource("overlap",paper) { null }
        val clicks = mutableListOf<String>()
        var enabled by mutableStateOf(true)
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle, 2.0)
            TileMap(source, state = state, style = white, onMapClick = { clicks += "map" },
                behavior = TileMapBehavior(panEnabled = enabled, zoomEnabled = enabled)) {
                for ((id, color) in listOf("red" to Color.Red, "blue" to Color.Blue)) {
                    marker(id,middle,Offset(.5f,.5f),contentDescription = id,onClick = { clicks += id }) {
                        Box(Modifier.size(32.dp).background(color))
                    }
                }
            }
        }
        await("ready") { state.isViewportSettled }
        for (mode in listOf(true, false)) {
            enabled = mode
            delay(350)
            assertPixel(256,256,android.graphics.Color.BLUE)
            for (dx in listOf(0f,20f)) {
                clicks.clear()
                gesture(dx,dx)
                delay(600)
                metric("overlap moving=$mode dx=$dx center=blue hit=${clicks.joinToString()}")
                assertEquals(1,clicks.size)
                if (dx == 0f) assertEquals("blue", clicks.single())
            }
        }
    }

    @Test fun recoverAfterFourLoaderTimeouts() = scenario { activity ->
        val attempts = AtomicInteger()
        val failures = mutableListOf<TileError>()
        val first = image(android.graphics.Color.GREEN)
        val next = image(android.graphics.Color.BLUE)
        val refreshed = ConcurrentHashMap.newKeySet<TileId>()
        val source = TileSource("workers",PixelSpace("four",1024,1024,1)) { id ->
            when (attempts.incrementAndGet()) {
                in 1..4 -> withTimeout(80) { awaitCancellation() }
                in 5..16 -> first
                else -> {
                    refreshed.add(id)
                    next
                }
            }
        }
        lateinit var state: TileMapState<PixelPoint>
        activity.scene {
            state = rememberTileMapState(middle,-1.0)
            TileMap(source, state = state, style = white, onTileError = { failures += it },
                behavior = TileMapBehavior(minDisplayZoom = -1.0))
        }
        await("queue continued") { failures.size >= 4 && attempts.get() >= 16 && state.isReady }
        assertTrue(failures.all { it.kind == TileErrorKind.TIMEOUT })
        val start = SystemClock.elapsedRealtime()
        state.reloadTiles()
        await("16 distinct cells requested again") { refreshed.size == 16 }
        metric("workerReload distinct=${refreshed.size} requestsMs=${SystemClock.elapsedRealtime() - start}")
        for (x in listOf(64,192,320,448)) for (y in listOf(64,192,320,448)) {
            assertPixel(x,y,android.graphics.Color.BLUE)
        }
        assertEquals(4,failures.size)
    }
}
