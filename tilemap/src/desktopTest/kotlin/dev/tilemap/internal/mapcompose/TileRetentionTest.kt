@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import dev.tilemap.*
import dev.tilemap.internal.engine.ui.MapUI
import dev.tilemap.internal.session.TileErrors
import kotlin.test.*

class TileRetentionTest {
    @Test fun emptyReplacementsReleasePreviousImagesAndCannotFormChains() = ui {
        val space = PixelSpace("retention", 256, 256, 1)
        val adapter = MapComposeAdapter(space.grid, TileLoading(1), UnitPoint(.5, .5), 1.0, 1.0)
        val errors = TileErrors()
        var current: TileProviderAdapter? = null
        val image = png()
        adapter.configure(flat, TileMapBehavior())
        try {
            withScene(content = { MapUI(Modifier.fillMaxSize(), adapter.map) }) {
                val depths = mutableListOf<Int>()
                repeat(14) { i ->
                    val source = TileSource("frame", space, revision = i.toString()) {
                        when (i) {
                            0, 13 -> image
                            else -> if (i % 2 == 0) error("offline") else null
                        }
                    }
                    current?.invalidate()
                    val next = TileProviderAdapter(source, errors)
                    current = next
                    errors.switchTo(next.token)
                    adapter.install(next)
                    val success = i == 0 || i == 13
                    val expected = when {
                        success -> TileLoadState(1, 1)
                        i % 2 == 0 -> TileLoadState(1, failed = 1)
                        else -> TileLoadState(1, missing = 1)
                    }
                    until("revision $i") { adapter.loadState == expected }
                    frames(2)
                    assertEquals(if (success) MINT else WHITE, pixel())
                    val cell = adapter.map.tileCanvasState.tilesToRender.single()
                    depths.add(generateSequence(cell.overlaps) { it.overlaps }.count())
                }
                assertTrue(depths.all { it == 0 }, "Retained predecessor counts: $depths")
            }
        } finally {
            current?.invalidate()
            errors.close()
            adapter.shutdown()
        }
    }
}
