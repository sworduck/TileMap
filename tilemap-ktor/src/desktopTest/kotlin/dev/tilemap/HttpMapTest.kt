@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap

import dev.tilemap.internal.http.*
import dev.tilemap.internal.session.TileFailure
import kotlinx.coroutines.*
import kotlin.test.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.Bitmap
import io.ktor.client.HttpClient

private fun onMain(block: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.Main) {
    withTimeout(30_000, block)
}

private suspend fun Server.screen(
    content: @Composable () -> Unit, check: suspend ImageComposeScene.(List<HttpClient>) -> Unit
) {
    val clients = java.util.concurrent.CopyOnWriteArrayList<HttpClient>()
    val create = { client().also { clients.add(it) } }
    val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
        CompositionLocalProvider(LocalTileClientFactory provides create) { content() }
    }
    try { scene.check(clients) } finally { scene.close() }
    withTimeout(5000) {
        for (client in clients) client.coroutineContext.job.join()
    }
}

private suspend fun ImageComposeScene.frames(n: Int = 1) {
    repeat(n) { render(System.nanoTime()).close(); delay(14) }
}

private fun ImageComposeScene.mint() = render(System.nanoTime()).use { image ->
    Bitmap.makeFromImage(image).use { it.getColor(70, 70) == 0xffabe9e0.toInt() }
}

private suspend fun ImageComposeScene.until(condition: () -> Boolean) = withTimeout(8000) {
    while (!condition()) frames()
}

private val still = TileMapStyle(fadeInMillis = 0, background = Color.White)
private val middle = GeoPoint(0.0, 0.0)
private val origin = TileId(0, 0, 0)

class HttpMapTest {
    @Test fun lateSuccessCannotReplaceTheNewSource() = lateResponse(switch = true, status = 200)
    @Test fun lateFailureCannotReachTheNewSource() = lateResponse(switch = true, status = 503)
    @Test fun closingMapWhileLoadingDoesNotDeliverALateFailure() = lateResponse(switch = false, status = 503)

    private fun lateResponse(switch: Boolean, status: Int) = onMain {
        val release = java.util.concurrent.CountDownLatch(1)
        val finished = CompletableDeferred<Unit>()
        // Both sources use the same origin and tile address, only the URL path changes.
        Server {
            if (requestURI.path.startsWith("/old/")) {
                try {
                    if (release.await(15, java.util.concurrent.TimeUnit.SECONDS)) reply(status, jpg)
                } finally {
                    finished.complete(Unit)
                }
            } else reply()
        }.use { server ->
            var layer by mutableStateOf<String?>("old")
            lateinit var camera: TileMapState<GeoPoint>
            val errors = mutableListOf<TileError>()
            server.screen(content = {
                camera = rememberTileMapState(middle, 0.0)
                layer?.let { name ->
                    val source = rememberUrlTileSource(
                        server.url.replace("/{z}", "/$name/{z}"), zoomRange = 0..0,
                        http = TileHttpOptions(timeoutMillis = 20_000, maxRetries = 0)
                    )
                    TileMap(source, state = camera, style = still, onTileError = { errors += it })
                }
            }) { clients ->
                try {
                    until { server.requests.size == 1 && camera.loadState.pending == 1 }
                    val old = clients.single()
                    layer = if (switch) "new" else null
                    if (switch) until { camera.loadState.loaded == 1 && mint() }
                    else until { !camera.isReady }
                    assertFalse(finished.isCompleted)
                    release.countDown()
                    finished.await()
                    old.coroutineContext.job.join()
                    frames(8)
                    assertTrue(errors.isEmpty())
                    assertNull(camera.tileError)
                    if (switch) {
                        assertTrue(mint())
                        assertEquals(TileLoadPhase.Complete, camera.loadState.phase)
                        assertEquals(listOf("/old/0/0/0.png", "/new/0/0/0.png"), server.requests.map { it.path })
                    } else {
                        assertEquals(TileLoadPhase.Preparing, camera.loadState.phase)
                        assertFalse(camera.tryRetryFailedTiles())
                        assertEquals(1, server.requests.size)
                    }
                } finally {
                    release.countDown()
                }
            }
        }
    }

    @Test fun retryOnlyTheTemporaryFailureThenMoveAwayFromMissingCoverage() = onMain {
        val repaired = java.util.concurrent.atomic.AtomicBoolean(false)
        Server {
            when (requestURI.path) {
                "/1/0/0.png" -> reply(404)
                "/1/1/0.png" -> reply(if (repaired.get()) 200 else 503)
                else -> reply()
            }
        }.use { server ->
            lateinit var camera: TileMapState<GeoPoint>
            val errors = mutableListOf<TileError>()
            server.screen(content = {
                camera = rememberTileMapState(middle, 1.0)
                val source = rememberUrlTileSource(server.url, zoomRange = 0..1,
                    http = TileHttpOptions(maxRetries = 0))
                TileMap(source, state = camera, style = still, onTileError = { errors += it })
            }) {
                until { camera.loadState.phase == TileLoadPhase.Incomplete && errors.isNotEmpty() }
                val before = camera.loadState
                assertEquals(4, before.visible)
                assertEquals(2, before.loaded)
                assertEquals(1, before.missing)
                assertEquals(1, before.failed)
                assertEquals(503, errors.single().httpStatus)
                val start = camera.center
                repaired.set(true)
                assertTrue(camera.tryRetryFailedTiles { it.retryable })
                until { camera.loadState.loaded == 3 && camera.tileError == null }
                assertEquals(start, camera.center)
                assertEquals(1, camera.loadState.missing)
                assertEquals(0, camera.loadState.failed)
                assertEquals(5, server.requests.size)
                assertEquals("/1/1/0.png", server.requests.last().path)
                camera.moveTo(middle, 0.0)
                until { camera.loadState.visible == 1 && camera.loadState.phase == TileLoadPhase.Complete }
                assertEquals(1, server.requests.count { it.path == "/1/0/0.png" })
                assertEquals(1, errors.size)
            }
        }
    }

    @Test fun retryAfterDecoderRejectionBypassesJustTheFailedDiskEntry() = onMain {
        val dir = java.nio.file.Files.createTempDirectory("tilemap-repair-ui").toFile()
        val cache = TileDiskCache(dir.path, "repair")
        try {
            Server { attempt ->
                responseHeaders.add("Content-Type", "image/png")
                responseHeaders.add("Cache-Control", "max-age=3600")
                // Valid PNG dimensions and IHDR, no image data. Only the decoder rejects it.
                reply(bytes = if (attempt == 1) png.copyOf(33) else png)
            }.use { server ->
                lateinit var camera: TileMapState<GeoPoint>
                val factory = { server.cached(cache, "1") }
                server.screen({
                    camera = rememberTileMapState(middle, 0.0)
                    val tiles = urlSource(server.url, 0..0, 256, "1", TileHttpOptions(maxRetries = 0),
                        factory) { emptyMap() }
                    TileMap(tiles, state = camera, style = still)
                }) {
                    // The error callback can arrive before the render frame contains the failure.
                    // Enable retry from loadState, just as a visible retry button would.
                    until { camera.tileError?.kind == TileErrorKind.INVALID_IMAGE && camera.loadState.failed == 1 }
                    assertEquals(1, server.requests.size)
                    val selected = mutableListOf<TileId>()
                    camera.retryFailedTiles { selected += it.tile; it.tile == origin }
                    assertEquals(listOf(origin), selected)
                    until { camera.loadState.loaded == 1 && camera.tileError == null }
                    assertEquals(2, server.requests.size)
                    camera.reloadTiles()
                    frames(12)
                    until { camera.loadState.loaded == 1 && camera.tileError == null }
                    assertEquals(2, server.requests.size)
                }
            }
        } finally {
            delay(200)
            dir.deleteRecursively()
        }
    }

    @Test fun slowOverlayAndIndependentHttpRecovery() = onMain {
        val baseCalls = java.util.concurrent.atomic.AtomicInteger()
        val base = xyzTileSource("base", 0..0) { baseCalls.incrementAndGet(); png }
        val finished = CompletableDeferred<Unit>()
        Server { n ->
            when (n) {
                1 -> { Thread.sleep(5000); finished.complete(Unit); reply(503) }
                2 -> reply(404)
                3 -> reply(200, byteArrayOf(1, 2, 3))
                else -> reply()
            }
        }.use { server ->
            lateinit var camera: TileMapState<GeoPoint>
            lateinit var overlay: TileOverlayState
            val errors = mutableListOf<TileError>()
            server.screen(content = {
                camera = rememberTileMapState(middle, 0.0)
                overlay = rememberTileOverlayState()
                val layer = rememberUrlTileSource(server.url, zoomRange = 0..0,
                    http = TileHttpOptions(timeoutMillis = 15000, maxRetries = 0))
                TileMap(base, state = camera, style = still, onTileError = { fail("base error") }) {
                    tileOverlay("test", layer, state = overlay) { errors.add(it) }
                }
            }) {
                until { server.requests.size == 1 && camera.loadState.loaded == 1 && mint() }
                assertFalse(finished.isCompleted)
                assertEquals(1, overlay.loadState.pending)
                until { overlay.tileError?.httpStatus == 503 && overlay.loadState.failed == 1 }
                assertTrue(overlay.tileError!!.retryable)
                overlay.reloadTiles()
                until { overlay.loadState.missing == 1 }
                assertNull(overlay.tileError)
                overlay.reloadTiles()
                until { overlay.tileError?.kind == TileErrorKind.INVALID_IMAGE }
                overlay.reloadTiles()
                until { overlay.loadState.loaded == 1 }
                assertNull(overlay.tileError)
                assertEquals(2, errors.size)
                assertNull(camera.tileError)
                assertEquals(4, server.requests.size)
                assertEquals(1, baseCalls.get())
            }
        }
    }

    @Test fun osmPreviewAndDefaultsDoNotRequireAndroidOrAnActiveConnection() = onMain {
        assertEquals("MyApp", desktopAppName("C:\\Apps\\MyApp.exe", "ignored secret"))
        assertEquals("com.example.App", desktopAppName(null, "com.example.App --private"))
        val sources = mutableListOf<TileSource<GeoPoint>>()
        var identity by mutableStateOf("example.app")
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            val source = rememberOsmTileSource(userAgent = identity)
            SideEffect { sources += source }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) {
                val preview = rememberOsmTileSource()
                check(preview.id == "osm-preview")
                OsmMap()
            }
        }
        try {
            scene.frames(4)
            assertEquals(0..19, sources.first().space.grid.zoomRange)
            identity = "example.app/2"
            scene.frames(4)
            assertTrue(sources.size >= 2)
            assertSame(sources.first(), sources.last())
        } finally {
            scene.close()
        }
    }

    @Test fun osmCustomSourceKeepsCameraAndClickTargetsWhenSwitchingGrids() = onMain {
        val base = xyzTileSource("base", 0..19) { png }
        val loaded = java.util.concurrent.atomic.AtomicBoolean()
        val topo = xyzTileSource("topo", 0..17) { loaded.set(true); png }
        var source by mutableStateOf(base)
        lateinit var camera: TileMapState<GeoPoint>
        val opened = mutableListOf<String>()
        val taps = mutableListOf<GeoPoint>()
        val viewports = mutableListOf<MapViewport<GeoPoint>>()
        val handler = object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) { opened += uri }
        }
        val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides handler) {
                camera = rememberTileMapState(middle, 10.0)
                OsmMap(state = camera, tileSource = source, url = "ignored", userAgent = "",
                    center = GeoPoint(10.0,10.0), zoom = 5.0, style = still,
                    onMapClick = { taps += it }, onViewportIdle = { viewports += it })
            }
        }
        try {
            scene.until { viewports.isNotEmpty() && scene.mint() }
            assertEquals(10.0, viewports.first().zoom, 0.01)
            val moscow = GeoPoint(55.755, 37.623)
            camera.moveTo(moscow, 15.0)
            scene.until { camera.zoom > 14.99 }
            source = topo
            scene.until { camera.isReady && loaded.get() && scene.mint() }
            assertEquals(15.0, camera.zoom, 0.01)
            assertEquals(moscow.latitude, camera.center.latitude, 0.0001)
            assertEquals(moscow.longitude, camera.center.longitude, 0.0001)
            for (target in listOf(Offset(160f, 244f), Offset(100f, 80f))) {
                scene.sendPointerEvent(PointerEventType.Press, target, type = PointerType.Touch)
                scene.frames(2)
                scene.sendPointerEvent(PointerEventType.Release, target, type = PointerType.Touch)
                scene.frames(26)
            }
            assertEquals(listOf("https://www.openstreetmap.org/copyright"), opened)
            assertEquals(1, taps.size)
        } finally {
            scene.close()
        }
    }

    @Test fun stateOnlySupportsCustomUiDismissRetrySourceChangeAndDetach() = onMain {
        Server { n -> if (n == 3) reply(404) else reply(403) }.use { server ->
            lateinit var camera: TileMapState<GeoPoint>
            var revision by mutableStateOf("one")
            var mounted by mutableStateOf(true)
            val rendered = mutableListOf<Int?>()
            server.screen(content = {
                camera = rememberTileMapState(middle,0.0)
                if (mounted) {
                    val source = rememberUrlTileSource(server.url, zoomRange = 0..0, revision = revision)
                    TileMap(source,state = camera,style = still)
                    val status = camera.tileError?.httpStatus
                    SideEffect { rendered.add(status) }
                }
            }) {
                until { rendered.lastOrNull() == 403 }
                withContext(Dispatchers.Default) {
                    assertFailsWith<IllegalStateException> { camera.dismissTileError() }
                }
                camera.dismissTileError()
                frames(6)
                assertNull(rendered.last())
                assertEquals(1,server.requests.size)
                camera.reloadTiles()
                until { rendered.lastOrNull() == 403 }
                revision = "two"
                until { server.requests.size == 3 && rendered.lastOrNull() == null }
                frames(6)
                assertNull(camera.tileError)
                camera.reloadTiles()
                until { rendered.lastOrNull() == 403 }
                mounted = false
                until { !camera.isReady }
                assertNull(camera.tileError)
                camera.dismissTileError()
                assertEquals(4,server.requests.size)
            }
        }
    }

    @Test fun shortcutAndFactoryShareRendererAndDoNotRefetchForStyle() = onMain {
        Server { reply() }.use { server ->
            for (shortcut in listOf(true, false)) {
                val count = server.requests.size
                var style by mutableStateOf(still)
                lateinit var camera: TileMapState<GeoPoint>
                val errors = mutableListOf<TileError>()
                val clicks = mutableListOf<GeoPoint>()
                val click: (GeoPoint) -> Unit = { clicks.add(it) }
                val content: MapScope<GeoPoint>.() -> Unit = {
                    marker("center", middle, anchor = Offset(.5f,.5f))
                    polyline("path", listOf(GeoPoint(0.0, -25.0), GeoPoint(0.0, 25.0)))
                }
                server.screen(content = {
                    camera = rememberTileMapState(middle, 0.0)
                    TileMapTheme(style, TileMapBehavior(panEnabled = false, zoomEnabled = false), marker = {
                        val tint = TileMapDefaults.style.markerColor
                        Box(Modifier.size(12.dp).drawBehind { drawRect(tint) })
                    }) {
                        if (shortcut) TileMap(url = server.url, state = camera, onMapClick = click,
                            onTileError = { errors += it }, content = content)
                        else TileMap(rememberUrlTileSource(server.url), state = camera, onMapClick = click,
                            onTileError = { errors += it }, content = content)
                    }
                }) { clients ->
                    fun themed() = render(System.nanoTime()).use { image ->
                        Bitmap.makeFromImage(image).use {
                            it.getColor(128,128) == style.markerColor.toArgb() &&
                                it.getColor(140,128) == style.lineColor.toArgb()
                        }
                    }
                    until { camera.isReady && mint() && themed() }
                    val before = camera
                    style = still.copy(markerColor = Color.Red, lineColor = Color.Blue)
                    until { themed() }
                    assertSame(before, camera)
                    val target = Offset(72f,84f)
                    sendPointerEvent(PointerEventType.Press, target, type = PointerType.Touch)
                    frames(2)
                    sendPointerEvent(PointerEventType.Release, target, type = PointerType.Touch)
                    frames(28)
                    assertEquals(camera.screenToPoint(target), clicks.single())
                    assertTrue(mint())
                    assertTrue(errors.isEmpty())
                    assertEquals(1, clients.size)
                    assertEquals(count + 1, server.requests.size)
                    assertEquals("/0/0/0.png", server.requests.last().path)
                    assertEquals(0.0, camera.zoom, 0.001)
                }
            }
        }
    }

    @Test fun cacheHitDoesNotOpenClientAndRevisionDoesNotReplaceIt() = onMain {
        Server { reply() }.use { server ->
            var revision by mutableStateOf("first")
            var token by mutableStateOf("first-token")
            var max by mutableIntStateOf(3)
            lateinit var source: TileSource<GeoPoint>
            server.screen(content = {
                val credential = token
                source = rememberUrlTileSource(server.url, revision = revision,
                    http = TileHttpOptions(maxRetries = 0, maxConcurrentRequests = max)) {
                    mapOf("Authorization" to credential)
                }
            }) { clients ->
                frames(2)
                val first = source
                val cached = first.intercept { _, _ -> png }
                assertContentEquals(png, cached.load(origin))
                assertNull(first.intercept { _, _ -> null }.load(origin))
                assertTrue(clients.isEmpty())
                assertTrue(server.requests.isEmpty())
                val miss = first.intercept { tile, next -> next(tile) }
                assertContentEquals(png, miss.load(origin))
                assertEquals(1, server.requests.size)
                token = "second-token"
                max = 2
                frames(3)
                assertSame(first, source)
                assertContentEquals(png, miss.load(origin))
                assertEquals("second-token", server.requests.last().auth)
                revision = "second"
                frames(3)
                assertEquals(first.id, source.id)
                assertEquals("second", source.revision)
                assertNotSame(first, source)
                assertFalse(source.id.contains("secret"))
                assertContentEquals(png, source.load(origin))
                assertEquals(1, clients.size)
            }
        }
    }

    @Test fun oneSanitizedErrorThenManualRecoveryWithoutMovement() = onMain {
        Server { n -> if (n <= 2) reply(503) else reply() }.use { server ->
            val errors = mutableListOf<TileError>()
            lateinit var camera: TileMapState<GeoPoint>
            server.screen(content = {
                camera = rememberTileMapState(middle, 0.0)
                TileMap(server.url, state = camera, style = still, onTileError = { errors += it })
            }) {
                until { errors.isNotEmpty() && camera.isViewportSettled }
                val error = errors.single()
                assertEquals(TileErrorKind.HTTP_STATUS, error.kind)
                assertEquals(503, error.httpStatus)
                assertEquals(error, camera.tileError)
                assertTrue(error.retryable)
                assertEquals(origin, error.tile)
                assertTrue("secret" !in error.toString() && "127.0.0.1" !in error.toString())
                val original = camera.viewport
                camera.reloadTiles()
                assertNull(camera.tileError)
                until { mint() }
                assertNull(camera.tileError)
                frames(8)
                assertEquals(original, camera.viewport)
                assertEquals(1, errors.size)
                assertEquals(3, server.requests.size)
            }
        }
    }

    @Test fun oldLayerCannotRetryDuringRevisionOrPublishAfterDisposal() = onMain {
        Server { n -> if (n == 1) reply(502) else reply() }.use { server ->
            var revision by mutableStateOf("A")
            val errors = mutableListOf<TileError>()
            server.screen(content = {
                val source = rememberUrlTileSource(server.url, zoomRange = 0..0, revision = revision)
                TileMap(source, style = still, onTileError = { errors += it })
            }) { clients ->
                until { server.requests.size == 1 }
                revision = "B"
                until { mint() }
                frames(40)
                assertEquals(2, server.requests.size)
                assertEquals(1, clients.size)
                assertTrue(errors.isEmpty())
            }
        }
    }

    @Test fun twoMapsHaveIndependentClientsAndErrorQueues() = onMain {
        Server { reply(403) }.use { server ->
            val first = mutableListOf<TileError>()
            val second = mutableListOf<TileError>()
            var visible by mutableStateOf(true)
            server.screen(content = {
                if (visible) TileMap(server.url, onTileError = { first += it })
                TileMap(server.url, onTileError = { second += it })
            }) { clients ->
                until { first.isNotEmpty() && second.isNotEmpty() }
                assertEquals(2, clients.size)
                assertNotEquals(first.single().sourceId, second.single().sourceId)
                visible = false
                frames(5)
                assertEquals(1, clients.count { it.coroutineContext.job.isActive })
                assertEquals(2, server.requests.size)
            }
        }
    }
}
