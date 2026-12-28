@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ClusterChoiceTest {
    private data class Pin(val id: String, val name: String, val x: Double) {
        val point get() = PixelPoint(x, 128.0)
    }

    private val lake = Pin("a", "Lake", 80.0)
    private val pier = Pin("b", "Pier", 80.0)
    private val park = Pin("c", "Park", 210.0)
    private val initial = listOf(lake, pier, park)
    private val source = TileSource("city", PixelSpace("city", 256, 256, 1)) { null }
    private val camera = TileMapState(PixelPoint(128.0, 128.0), 0.0)

    @Test fun observerPreservesSelectionAndLatestModelsAcrossRefresh() = ui {
        var items by mutableStateOf(initial)
        var selected by mutableIntStateOf(0)
        val calls = mutableListOf<Pair<Int, Pin>>()
        val observed = mutableListOf<String>()
        var opened = 0
        var choice: ClusterChoice<PixelPoint, Pin>? = null
        var shown = emptyList<MarkerCluster<PixelPoint, Pin>>()
        withScene(content = {
            val handler = selected
            val clusters = rememberMarkerClusters(camera, items, Pin::id, Pin::point,
                interaction = ClusterInteraction(
                    onTap = { observed.add(it.id) },
                    chooser = { current ->
                        DisposableEffect(Unit) {
                            opened++
                            onDispose { choice = null }
                        }
                        SideEffect { choice = current }
                    }
                ),
                contentDescription = Pin::name, onItemClick = { calls.add(handler to it) })
            SideEffect { shown = clusters.groups }
            TileMap(source, state = camera) { clusteredMarkers(clusters) }
        }) {
            until("rendered") { shown.size == 2 }
            frames(5)
            touch(80, 128)
            val original = assertNotNull(choice)
            assertEquals(listOf("g:a"), observed)
            items = listOf(park.copy(name = "Garden", x = 200.0), pier, lake)
            until("other marker refreshed") { shown.last().items.first().name == "Garden" }
            assertNotNull(choice)
            val renamed = pier.copy(name = "New Pier")
            items = listOf(lake, renamed, park)
            selected = 2
            until("new label") { choice?.group?.items?.last() == renamed }
            val latest = assertNotNull(choice)
            assertEquals("New Pier", latest.contentDescription(latest.group.items.last()))
            assertEquals(1, opened)
            val selectOriginal = assertNotNull(original.onSelect)
            selectOriginal(park)
            assertTrue(calls.isEmpty())
            selectOriginal(pier)
            latest.onSelect!!(lake)
            until("closed") { choice == null }
            assertEquals(listOf(2 to renamed), calls)
            touch(80, 128)
            assertNotNull(choice)
            original.onDismiss()
            selectOriginal(pier)
            frames(2)
            assertNotNull(choice).onDismiss()
            until("dismissed") { choice == null }
            assertEquals(1, calls.size)
        }
    }

    @Test fun membershipMovementContextAndRemovalInvalidateOldRows() = ui {
        var items by mutableStateOf(initial)
        var epoch by mutableIntStateOf(0)
        var show by mutableStateOf(true)
        var choice: ClusterChoice<PixelPoint, Pin>? = null
        var latest: MarkerClusters<PixelPoint, Pin>? = null
        val calls = mutableListOf<Pin>()
        withScene(content = {
            if (show) {
                val clusters = rememberMarkerClusters(camera, items, Pin::id, Pin::point,
                    interaction = ClusterInteraction(dataKey = epoch, chooser = { current ->
                        DisposableEffect(Unit) {
                            choice = current
                            onDispose { choice = null }
                        }
                    }), onItemClick = calls::add)
                SideEffect { latest = clusters }
                TileMap(source, state = camera) { clusteredMarkers(clusters) }
            }
        }) {
            for (change in listOf("remove", "replace", "move", "add", "clear", "access", "dispose")) {
                items = initial
                until("group ready for $change") { latest?.groups?.firstOrNull()?.items == initial.take(2) }
                val snapshot = checkNotNull(latest)
                snapshot.expand(snapshot.groups.first())
                until("opened before $change") { choice != null }
                val old = checkNotNull(choice)
                when (change) {
                    "remove" -> items = listOf(lake, park)
                    "replace" -> items = listOf(lake, pier.copy(id = "d"), park)
                    "move" -> items = listOf(lake, pier.copy(x = 82.0), park)
                    "add" -> items = initial + pier.copy(id = "d")
                    "clear" -> items = emptyList()
                    "access" -> epoch++
                    "dispose" -> show = false
                }
                until("invalidated after $change") { choice == null }
                val selectOld = assertNotNull(old.onSelect)
                selectOld(lake)
                selectOld(pier)
                frames(3)
                assertTrue(calls.isEmpty(), change)
            }
        }
    }

    @Test fun observerKeepsZoomAndReplacementRetainsItsOldMeaning() = ui {
        val space = PixelSpace("world", 2048, 2048, 4)
        val state = TileMapState(PixelPoint(1024.0, 1024.0), 2.0)
        val tiles = TileSource("world", space) { null }
        val points = listOf(980, 1068)
        var override by mutableStateOf(false)
        val events = mutableListOf<String>()
        var count = 0
        withScene(content = {
            val groups = rememberMarkerClusters(
                state, points, Int::toString, { PixelPoint(it.toDouble(), 1024.0) },
                interaction = ClusterInteraction(onTap = { events.add("tap") }),
                onClusterClick = if (override) { _ -> events.add("custom") } else null
            )
            SideEffect { count = groups.groups.size }
            TileMap(tiles, state = state) { clusteredMarkers(groups) }
        }) {
            until("one group") { count == 1 }
            frames(5)
            touch(128, 128)
            until("default zoom") { state.zoom >= 2.99 && count == 2 }
            assertEquals(listOf("tap"), events)
            override = true
            state.moveTo(state.center, 2.0)
            until("joined") { count == 1 }
            frames(5)
            touch(128, 128)
            assertEquals(listOf("tap", "tap", "custom"), events)
            assertEquals(2.0, state.zoom, 0.01)
        }
    }

    @Test fun selectionDuringProjectionIsValidatedBeforeDelivery() = ui {
        for (scenario in listOf("rename", "remove", "move", "dismiss", "epoch", "dispose")) {
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val selected = mutableListOf<Pin>()
            var items by mutableStateOf(initial)
            var epoch by mutableIntStateOf(0)
            var show by mutableStateOf(true)
            var choice: ClusterChoice<PixelPoint, Pin>? = null
            var groups = emptyList<MarkerCluster<PixelPoint, Pin>>()
            val project: (Pin) -> PixelPoint = { pin ->
                if (pin.name == "Garden") {
                    started.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
                pin.point
            }
            try {
                withScene(content = {
                    if (show) {
                        val result = rememberMarkerClusters(camera, items, Pin::id, project,
                            interaction = ClusterInteraction(dataKey = epoch, chooser = { current ->
                                DisposableEffect(Unit) {
                                    onDispose { choice = null }
                                }
                                SideEffect { choice = current }
                            }), onItemClick = selected::add)
                        SideEffect { groups = result.groups }
                        TileMap(source, state = camera) { clusteredMarkers(result) }
                    }
                }) {
                    until("initial $scenario") { groups.size == 2 }
                    frames(4)
                    touch(80, 128)
                    val old = assertNotNull(choice)
                    val update = pier.copy(name = "Updated", x = if (scenario == "move") 81.0 else pier.x)
                    items = listOfNotNull(lake, update.takeUnless { scenario == "remove" }, park.copy(name = "Garden"))
                    until("projection held") { started.count == 0L }
                    val select = assertNotNull(old.onSelect)
                    select(pier)
                    select(lake)
                    when (scenario) {
                        "dismiss" -> old.onDismiss()
                        "epoch" -> epoch++
                        "dispose" -> show = false
                    }
                    frames(3)
                    assertTrue(selected.isEmpty())
                    release.countDown()
                    until("closed $scenario") { choice == null }
                    frames(5)
                    assertEquals(if (scenario == "rename") listOf(update) else emptyList(), selected, scenario)
                }
            } finally { release.countDown() }
        }
    }

    @Test fun readOnlyCoincidentGroupSurvivesZoomButClosesIfClusteringIsDisabled() = ui {
        val point = PixelPoint(256.0, 256.0)
        val state = TileMapState(point, 0.0)
        val tiles = TileSource("world", PixelSpace("world", 512, 512, 2)) { null }
        var choice: ClusterChoice<PixelPoint, String>? = null
        var groups: MarkerClusters<PixelPoint, String>? = null
        var enabled by mutableStateOf(true)
        var opened = 0
        withScene(content = {
            val result = rememberMarkerClusters(
                state, listOf("a", "b"), { it }, { point },
                interaction = ClusterInteraction(chooser = { current ->
                    DisposableEffect(Unit) {
                        opened++
                        choice = current
                        onDispose { choice = null }
                    }
                }), options = ClusterOptions(enabled = enabled)
            )
            SideEffect { groups = result }
            TileMap(tiles, state = state) { clusteredMarkers(result) }
        }) {
            until("coincident") { groups?.groups?.size == 1 }
            frames(4)
            touch(128, 128)
            val first = assertNotNull(choice)
            assertNull(first.onSelect)
            state.moveTo(point, 1.0)
            until("same group at z1") { groups?.level == 1 }
            assertNotNull(choice)
            assertEquals(1, opened)
            enabled = false
            until("split") { groups?.groups?.size == 2 && choice == null }
        }
    }
}
