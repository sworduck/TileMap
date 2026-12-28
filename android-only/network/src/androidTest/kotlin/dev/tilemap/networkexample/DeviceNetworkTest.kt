package dev.tilemap.networkexample

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicLong
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger

/** No request to a public map service. The optional origin must serve the test fixture contract. */
class DeviceNetworkTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val loopback = "https://127.0.0.1:1"
    private data class Case(val path: String, val result: String, val tries: Int = 1)

    @Test fun customSourceLimitsCheckAndroidHeadersAndEvictRejectedBytes() = runBlocking {
        val png = runner.targetContext.assets.open("0/0/0.png").use { it.readBytes() }
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size, options)
        val side = maxOf(options.outWidth, options.outHeight)
        val pixels = options.outWidth.toLong() * options.outHeight
        check(side > 1 && pixels > 1)
        val tile = TileId(0, 0, 0)
        var calls = 0
        val source = xyzTileSource("fixture") { calls++; png }.cached(TileMemoryCache())
        suspend fun reject(input: TileSource<*>, expected: TileErrorKind) {
            try {
                input.load(tile)
                fail("Expected a tile failure")
            } catch (e: TileLoadException) {
                assertEquals(expected, e.failure.kind)
                assertFalse(e.failure.retryable)
            }
        }
        assertArrayEquals(png, source.withImageLimits(png.size, side, pixels).load(tile))
        reject(source.withImageLimits(maxSide = side - 1), TileErrorKind.RESPONSE_TOO_LARGE)
        assertEquals(1, calls)
        reject(source.withImageLimits(maxPixels = pixels - 1), TileErrorKind.RESPONSE_TOO_LARGE)
        assertEquals(2, calls)
        reject(source.withImageLimits(maxBytes = png.size - 1), TileErrorKind.RESPONSE_TOO_LARGE)
        reject(xyzTileSource("invalid") { byteArrayOf(1, 2) }.withImageLimits(), TileErrorKind.INVALID_IMAGE)
    }

    @Test fun endingPrivateSessionStartsAtSafeLocationWithoutOldTileRequests() {
        val intent = Intent(runner.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = runner.startActivitySync(intent) as MainActivity
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    val registry = SaveableStateRegistry(null) { true }
                    val safe = GeoPoint(0.0, -120.0)
                    val privatePoint = GeoPoint(0.0, 120.0)
                    var session by mutableIntStateOf(0)
                    var current: TileMapState<GeoPoint>? = null
                    val requested = java.util.concurrent.ConcurrentLinkedQueue<TileId>()
                    val fixture = runner.targetContext.assets.open("0/0/0.png").use { it.readBytes() }
                    activity.setContent {
                        key(session) {
                            val source = remember {
                                val record = session != 0
                                xyzTileSource("local-$session") { id ->
                                    if (record) requested.add(id)
                                    fixture
                                }
                            }
                            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                                val state = rememberTileMapState(safe, 8.0, saveCamera = false)
                                SideEffect { current = state }
                                TileMap(tileSource = source, state = state, modifier = Modifier.size(160.dp))
                            }
                        }
                    }
                    suspend fun awaitReady(predicate: () -> Boolean) {
                        withTimeout(10_000) { while (!predicate()) delay(20) }
                    }
                    awaitReady { current?.isViewportSettled == true }
                    val first = checkNotNull(current)
                    first.moveTo(privatePoint)
                    awaitReady { first.isViewportSettled && first.center.longitude > 100.0 }
                    assertTrue(registry.performSave().isEmpty())
                    session++ // The app changes its session key on logout or permission revocation.
                    awaitReady { current !== first && current?.isViewportSettled == true && requested.isNotEmpty() }
                    assertEquals(safe.longitude, checkNotNull(current).center.longitude, 1.0)
                    assertTrue(requested.all { it.x < (1 shl it.z) / 2 })
                    assertTrue(registry.performSave().isEmpty())
                }
            }
        } finally { runner.runOnMainSync { activity.finish() } }
    }

    @Test fun offlineInterceptConnectionErrorAndReturn() {
        exercise(loopback, listOf(Case("cache","image",0),Case("closed","NETWORK"),Case("cache","image",0)))
    }

    @Test fun controlledHttpsMatrix() {
        val base = args.getString("fixtureBase")
        assumeTrue("Pass fixtureBase to opt into the controlled HTTPS server", !base.isNullOrEmpty())
        val origin = URI(checkNotNull(base))
        require(origin.scheme == "https" && !origin.host.isNullOrBlank() && origin.userInfo == null &&
            origin.query == null && origin.fragment == null && origin.path.isEmpty())
        exercise(base,listOf(Case("valid","image"),Case("no-content","miss"),Case("missing","miss"),
            Case("denied","HTTP_STATUS-403"),Case("unauthorized","HTTP_STATUS-401"),
            Case("redirect","HTTP_STATUS-302"),Case("limited","HTTP_STATUS-429"),
            Case("unavailable","HTTP_STATUS-503",2),Case("oversize","RESPONSE_TOO_LARGE"),
            Case("chunked","RESPONSE_TOO_LARGE"),Case("bad","INVALID_IMAGE"),
            Case("wrong-size","INVALID_IMAGE"),Case("slow","TIMEOUT"),Case("valid","image")))
    }

    @Test fun sustainedTrafficOnOwnedFixture() {
        val count = args.getString("transfers")?.toInt() ?: 0
        assumeTrue("Explicit transfers and fixtureBase required", count > 0)
        val base = checkNotNull(args.getString("fixtureBase"))
        val origin = URI(base)
        require(origin.scheme == "https" && !origin.host.isNullOrBlank() && origin.userInfo == null &&
            origin.query == null && origin.fragment == null && origin.path.isEmpty())
        require(count in 1..100000)
        exercise(base, List(count) { Case("heavy","image") })
    }

    // Keep the generated onDispose class name short enough for Windows temporary builds.
    @Composable
    private fun TrackDisposal(step: Int, report: (Int) -> Unit) {
        DisposableEffect(step) { onDispose { report(step) } }
    }

    private fun exercise(base: String, cases: List<Case>) {
        val intent = Intent(runner.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = runner.startActivitySync(intent) as MainActivity
        val png = runner.targetContext.assets.open("0/0/0.png").use { it.readBytes() }
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    val heavy = cases.first().path == "heavy"
                    if (heavy) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val begin = SystemClock.elapsedRealtime()
                    val power = activity.getSystemService(PowerManager::class.java)
                    var committed = -1
                    var disposed = -1
                    val entered = AtomicInteger(-1)
                    val returned = AtomicInteger(-1)
                    val cancelled = AtomicInteger(-1)
                    val bytes = AtomicLong()
                    var longest = 0L
                    fun report(value: String) {
                        runner.sendStatus(0, Bundle().apply { putString("stream","\n$value\n") })
                    }
                    val completed = cases.map { CompletableDeferred<String>() }
                    val attempts = cases.map { AtomicInteger() }
                    val rendered = cases.map { CompletableDeferred<TileError>() }
                    lateinit var state: TileMapState<GeoPoint>
                    var index by mutableIntStateOf(0)
                    activity.setContent {
                        val i = index
                        val test = cases[i]
                        CompositionLocalProvider(LocalDensity provides Density(1f)) {
                            key(i) {
                                TrackDisposal(i) { disposed = it }
                                SideEffect { committed = i }
                                val source = rememberUrlTileSource(
                                    "$base/${test.path}/{z}/{x}/{y}.png", zoomRange = 0..0,
                                    http = TileHttpOptions(
                                        timeoutMillis = if (test.path == "slow") 700 else 10000,
                                        maxResponseBytes = if (test.path in setOf("chunked","oversize")) 4096 else 4194304,
                                        maxRetries = if (test.tries == 2) 1 else 0
                                    ), headers = {
                                        attempts[i].incrementAndGet()
                                        mapOf("Cache-Control" to "no-cache")
                                    }
                                ).intercept { tile, next ->
                                    entered.set(i)
                                    try {
                                        val result = if (test.path == "cache") png else next(tile)
                                        if (heavy && result != null) bytes.addAndGet(result.size.toLong())
                                        returned.set(i)
                                        completed[i].complete(if (result == null) "miss" else "image")
                                        result
                                    } catch (cancel: CancellationException) {
                                        cancelled.set(i)
                                        throw cancel
                                    }
                                }
                                state = rememberTileMapState(GeoPoint(0.0,0.0),0.0)
                                state.tileError?.let { failure ->
                                    SideEffect { rendered[i].complete(failure) }
                                }
                                Box(Modifier.requiredSize(256.dp)) {
                                    TileMap(source, state = state, onTileError = {
                                        completed[i].complete(it.kind.name + (it.httpStatus?.let { s -> "-$s" } ?: ""))
                                    })
                                }
                            }
                        }
                    }
                    cases.forEachIndexed { i, test ->
                        val start = SystemClock.elapsedRealtime()
                        index = i
                        fun diagnostic(): String {
                            val view = activity.window.decorView
                            val ready = if (committed == i) state.isReady else false
                            return "step=${i+1} committed=${committed+1} disposed=${disposed+1} ready=$ready " +
                                "entered=${entered.get()+1} attempts=${attempts[i].get()} returned=${returned.get()+1} " +
                                "cancelled=${cancelled.get()+1} interactive=${power.isInteractive} " +
                                "focus=${view.hasWindowFocus()} lifecycle=${activity.lifecycle.currentState} " +
                                "size=${view.width}x${view.height} elapsedMs=${SystemClock.elapsedRealtime()-start}"
                        }
                        val outcome = withTimeoutOrNull(30000) {
                            withTimeoutOrNull(5000) { completed[i].await() } ?: run {
                                report("slow " + diagnostic())
                                completed[i].await()
                            }
                        } ?: error("No result " + diagnostic())
                        longest = maxOf(longest,SystemClock.elapsedRealtime()-start)
                        if (outcome != test.result) report("unexpected " + diagnostic())
                        assertEquals("step $i ${test.path}",test.result,outcome)
                        if (outcome !in listOf("image","miss")) {
                            val visible = withTimeout(5000) { rendered[i].await() }
                            assertEquals(outcome,visible.kind.name + (visible.httpStatus?.let { s -> "-$s" } ?: ""))
                            assertEquals(visible,state.tileError)
                            state.dismissTileError()
                            assertNull(state.tileError)
                            delay(80)
                            assertNull(state.tileError)
                        } else {
                            assertNull(state.tileError)
                        }
                        assertEquals("attempts $i",test.tries,attempts[i].get())
                        if (heavy && (i % 100 == 99 || i == cases.lastIndex)) {
                            report("completed=${i+1} bytes=${bytes.get()} maxStepMs=$longest " +
                                "elapsedMs=${SystemClock.elapsedRealtime()-begin} interactive=${power.isInteractive}")
                        }
                    }
                }
            }
        } finally { runner.runOnMainSync { activity.finish() } }
    }
}
