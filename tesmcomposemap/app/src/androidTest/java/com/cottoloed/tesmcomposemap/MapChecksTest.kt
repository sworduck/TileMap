package com.cottoloed.tesmcomposemap

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import java.io.File
import org.junit.Assume.assumeTrue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.nio.file.Files

class MapChecksTest {
    @get:Rule val ui = createComposeRule()

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun begin(id: String) {
        tap("Сценарии")
        ui.onNodeWithText("$id · ", substring = true).performScrollTo().performClick()
        tap("К карте")
    }

    @Test fun pinTouchAndReportAreRecordedOnce() {
        ui.setContent { MapLab(null, {}, {}) }
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Мост").fetchSemanticsNodes().isNotEmpty() }
        begin("R02")
        ui.onNodeWithContentDescription("Мост").performTouchInput { click() }
        ui.onNodeWithText("Мост").assertIsDisplayed()
        tap("R02 · Итог")
        ui.onNodeWithText("Метки +1 · Фон +0", substring = true).assertExists()
        ui.onNodeWithText("Прошёл").performScrollTo().performClick()
        tap("Сценарии")
        ui.onNodeWithText("R02 PASS",substring = true).assertExists()
        ui.onNodeWithText("Копировать отчёт (1)").assertExists()
    }

    @Test fun changingStackOrderChangesTheTouchTarget() {
        ui.setContent { MapLab(null, {}, {}) }
        begin("R08")
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Вторая").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Вторая").performTouchInput { click() }
        ui.onNodeWithText("Вторая").assertExists()
        tap("Сменить порядок")
        ui.onNodeWithContentDescription("Мост").performTouchInput { click() }
        ui.onNodeWithText("Мост").assertExists()
        tap("R08 · Итог")
        ui.onNodeWithText("Метки +2 · Фон +0",substring = true).assertExists()
    }

    @Test fun cancelledAnimationDoesNotDisableDrag() {
        ui.setContent { MapLab(null, {}, {}) }
        begin("R03")
        tap("Прервать полёт")
        ui.mainClock.advanceTimeBy(500)
        ui.waitForIdle()
        fun anchorX() = ui.onNodeWithContentDescription("Мост").fetchSemanticsNode().boundsInRoot.center.x
        val x = anchorX()
        ui.onNodeWithTag("map").performTouchInput {
            swipe(center,center.copy(x = center.x + 85f),durationMillis = 500)
        }
        ui.waitUntil(5_000) { anchorX() > x + 12 }
        tap("R03 · Итог")
        ui.onNode(hasText("stop +1", substring = true) and
            hasText("Ошибки +0", substring = true)).assertExists()
    }

    @Test fun syntheticProviderGoesThroughTheRealDiskCacheWithoutPublicTraffic() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val png = context.assets.open("city/0/0/0.png").use { it.readBytes() }
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "fixture").toFile()
        val budget = RequestBudget(dir, spacingMs = 0)
        val synthetic = xyzTileSource("fixture", 0..18) { png }
        try {
            ui.setContent { MapLab(budget, {}, {}, synthetic) }
            ui.waitUntil(15_000) { budget.traffic.value.bytes > 0 }
            ui.onNodeWithText("© OpenStreetMap contributors").assertExists()
            tap("Сценарии")
            ui.onNodeWithText("O01 · Первый экран").assertExists()
            tap("Только кэш")
            ui.onNodeWithText("R06 · Повторное чтение").performScrollTo().performClick()
            tap("К карте")
            val attempts = budget.traffic.value.attempts
            tap("Перечитать")
            ui.waitUntil(15_000) { budget.traffic.value.hits > 0 }
            tap("R06 · Итог")
            ui.onNodeWithText("Сеть +0",substring = true).assertExists()
            assertEquals(attempts,budget.traffic.value.attempts)
        } finally {
            budget.stop()
            dir.deleteRecursively()
        }
    }

    @Test fun openingPanelKeepsImageStillUntilExplicitRecenter() {
        val png = InstrumentationRegistry.getInstrumentation().targetContext.assets
            .open("city/0/0/0.png").use { it.readBytes() }
        val budget = RequestBudget(null, spacingMs = 0).apply { freeze() }
        val synthetic = xyzTileSource("padding-fixture", 0..18) { png }
        ui.setContent { MapLab(budget, {}, {}, synthetic) }
        val label = "Дворцовая площадь"
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        fun tip() = ui.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.bottom
        val initial = tip()
        begin("R04")
        tap("Панель")
        ui.onNodeWithText("Закрыть панель").assertExists()
        ui.waitForIdle()
        assertEquals(initial, tip(), 2f)
        tap("К центру")
        val halfPanel = with(ui.density) { 72.dp.roundToPx() } / 2f
        ui.waitUntil(5_000) { kotlin.math.abs(initial - halfPanel - tip()) <= 2f }
        tap("Закрыть панель")
        ui.waitForIdle()
        tap("К центру")
        ui.waitUntil(5_000) { kotlin.math.abs(initial - tip()) <= 2f }
        assertEquals(0,budget.traffic.value.attempts)
    }

    @Test fun slowPanSurvivesHoldAndTheNextTapStillWorks() {
        ui.setContent { MapLab(null, {}, {}) }
        ui.waitUntil(15_000) { ui.onAllNodesWithContentDescription("Мост").fetchSemanticsNodes().isNotEmpty() }
        fun x() = ui.onNodeWithContentDescription("Мост").fetchSemanticsNode().boundsInRoot.center.x
        val before = x()
        val map = ui.onNodeWithTag("map")
        map.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(1f, 0f)) }
        ui.mainClock.advanceTimeBy(1200)
        map.performTouchInput {
            repeat(40) { moveBy(androidx.compose.ui.geometry.Offset(-4f, 0f), 55L) }
            up()
        }
        ui.waitUntil(5_000) { x() < before - 60 }
        ui.onNodeWithText("Нажмите на метку").assertExists()
        ui.onNodeWithContentDescription("Мост").performTouchInput { click() }
        ui.onNodeWithText("Мост").assertExists()
    }

    @Test fun actualOsmCacheStartsUnderPalaceSquareWithoutHttp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.noBackupFilesDir, "osm-v1")
        val center = File(directory, "16-38286-19053.png")
        assumeTrue("Requires previously viewed Petersburg tiles", center.isFile &&
            System.currentTimeMillis() - center.lastModified() in 0 until 7L * 86_400_000)
        val budget = RequestBudget(directory, spacingMs = 0).apply { freeze() }
        val fallback = xyzTileSource("cache-probe", 0..18) { error("Unexpected loader invocation") }
        ui.setContent { MapLab(budget, {}, {}, fallback) }
        ui.waitUntil(15_000) { budget.traffic.value.hits > 0 }
        assertEquals(TileId(16, 38286, 19053), budget.firstLookup)
        ui.onNodeWithContentDescription("Дворцовая площадь").assertExists()
        ui.onNodeWithText("© OpenStreetMap contributors").assertExists()
        assertEquals(0,budget.traffic.value.attempts)
        android.util.Log.i("TileMapCheck", "OSM first=center disk=true attempts=0")
    }

    @Test fun coldFixtureStartsAtCenterAndMemoryCacheSurvivesReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val png = context.assets.open("city/0/0/0.png").use { it.readBytes() }
        val requests = CopyOnWriteArrayList<TileId>()
        val calls = AtomicInteger()
        val expected = TileId(16,38286,19053)
        val source = xyzTileSource("probe", 0..18) { id ->
            requests.add(id)
            kotlinx.coroutines.delay(10)
            png
        }.cached(TileMemoryCache()).intercept { id, next -> if (id == expected) calls.incrementAndGet(); next(id) }
        lateinit var camera: TileMapState<GeoPoint>
        ui.setContent {
            camera = rememberTileMapState(GeoPoint(59.9388,30.3158),16.0)
            TileMap(source, loading = TileLoading(1), state = camera)
        }
        ui.waitUntil(15_000) { requests.size >= 9 }
        assertEquals(expected,requests.first())
        assertEquals(9,requests.take(9).distinct().size)
        assertTrue(requests.take(9).all { kotlin.math.abs(it.x-expected.x) <= 1 && kotlin.math.abs(it.y-expected.y) <= 1 })
        ui.runOnIdle { camera.reloadTiles() }
        ui.waitUntil(15_000) { calls.get() >= 2 }
        ui.waitForIdle()
        assertEquals(1,requests.count { it == expected })
        android.util.Log.i("TileMapCheck", "cold center first, ring=9, central loader calls=1")
    }
}
