@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation

class ImageTileSourceSceneTest {
    private fun image(width: Int, height: Int, color: Int) = ByteArrayOutputStream().use {
        val bitmap = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val row = IntArray(width) { color }
        repeat(height) { y -> bitmap.setRGB(0, y, width, 1, row, 0, width) }
        check(ImageIO.write(bitmap, "png", it))
        it.toByteArray()
    }

    @Test fun truncatedPngAndWrongSizeCanBeRetriedWithoutChangingTheSource() = ui {
        val valid = image(256, 128, MINT)
        val inputs = listOf(valid.copyOf(valid.size / 2), image(128, 256, PEACH), valid)
        val reads = AtomicInteger()
        val errors = mutableListOf<TileErrorKind>()
        lateinit var state: TileMapState<PixelPoint>
        withScene(content = {
            val plan = rememberImageTileSource("plan", 256, 128) { inputs[reads.getAndIncrement()] }
            state = rememberTileMapState(plan)
            TileMap(plan, state = state, style = flat, onTileError = { errors.add(it.kind) })
        }) {
            repeat(2) { attempt ->
                until("result for attempt $attempt") {
                    (state.tileError != null && state.loadState.failed > 0) || state.loadState.loaded > 0
                }
                assertEquals(1, state.loadState.failed, "Attempt $attempt must fail")
                assertEquals(TileErrorKind.INVALID_IMAGE, state.tileError?.kind)
                assertEquals(WHITE, pixel())
                state.dismissTileError()
                state.retryFailedTiles { it.kind == TileErrorKind.INVALID_IMAGE }
                until("retry started") { reads.get() > attempt + 1 }
            }
            until("recovered") { state.loadState.loaded == 1 && pixel() == MINT }
            assertEquals(3, reads.get())
            // Equal callbacks can be coalesced even though both attempts failed.
            assertTrue(errors.size in 1..2 && errors.all { it == TileErrorKind.INVALID_IMAGE })
            until("cleared error") { state.tileError == null }
        }
    }

    @Test fun missingReloadLatestLoaderAndRevisionAreDistinct() = ui {
        val mint = image(256, 256, MINT)
        val peach = image(256, 256, PEACH)
        val reads = AtomicInteger()
        var data by mutableStateOf<ByteArray?>(null)
        var revision by mutableStateOf("1")
        lateinit var state: TileMapState<PixelPoint>
        lateinit var plan: TileSource<PixelPoint>
        withScene(content = {
            val snapshot = data
            plan = rememberImageTileSource("plan", 256, revision = revision) {
                reads.incrementAndGet()
                snapshot
            }
            state = rememberTileMapState(plan)
            TileMap(plan, state = state, style = flat)
        }) {
            until("missing plan") { state.loadState.missing == 1 }
            val first = plan
            assertNull(state.tileError)
            data = mint
            frames(4)
            state.retryFailedTiles()
            frames(4)
            assertSame(first, plan)
            assertEquals(1, reads.get())
            state.reloadTiles()
            until("fresh loader") { pixel() == MINT }
            data = peach
            frames(4)
            assertEquals(MINT, pixel())
            assertEquals(2, reads.get())
            revision = "2"
            until("replacement plan") { pixel() == PEACH }
            assertNotSame(first, plan)
            assertEquals(3, reads.get())
        }
    }

    @Test fun resizingTheSamePlanReplacesItsBoundsAndPixels() = ui {
        val wide = image(256, 128, MINT)
        val tall = image(128, 256, PEACH)
        var landscape by mutableStateOf(true)
        withScene(content = {
            val wideNow = landscape
            val plan = rememberImageTileSource("hall", if (wideNow) 256 else 128, if (wideNow) 128 else 256) {
                if (wideNow) wide else tall
            }
            TileMap(plan, style = flat)
        }) {
            for (wideNow in listOf(true, false, true)) {
                landscape = wideNow
                val color = if (wideNow) MINT else PEACH
                until("new center ($wideNow)") { frame { it.getColor(128, 128) } == color }
                frame { bitmap ->
                    for (edge in listOf(24, 232)) {
                        assertEquals(if (wideNow) color else WHITE, bitmap.getColor(edge, 128))
                        assertEquals(if (wideNow) WHITE else color, bitmap.getColor(128, edge))
                    }
                }
            }
        }
    }

    @Test fun resizeCancelsTheOldReadWithoutReportingAnError() = ui {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val valid = image(128, 256, PEACH)
        var old by mutableStateOf(true)
        val errors = mutableListOf<TileError>()
        withScene(content = {
            val wait = old
            val source = rememberImageTileSource("plan", if (wait) 256 else 128, 256) {
                if (wait) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
                valid
            }
            TileMap(source, style = flat, onTileError = { errors.add(it) })
        }) {
            until("old read") { started.isCompleted }
            old = false
            until("old read cancelled and new plan drawn") { cancelled.isCompleted && pixel() == PEACH }
            assertTrue(errors.isEmpty())
        }
    }
}
