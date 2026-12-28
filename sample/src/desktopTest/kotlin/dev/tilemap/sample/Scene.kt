@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.io.Buffer
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.ui.MapUI
import ovh.plrapps.mapcompose.ui.layout.Forced
import ovh.plrapps.mapcompose.ui.state.MapState

internal const val WHITE = -1
internal const val RED = -0x10000
internal const val BLUE = -0xffff01
internal fun tile(name: String = "A") = Buffer().apply { write(readFixture("$name/0/0/0.png")) }

internal fun state(workers: Int = 2) = MapState(3, 1024, 1024, 256, workers) {
    minimumScaleMode(Forced(0.25))
    maxScale(1.0)
    scale(1.0)
}.apply {
    disableFadeIn()
    setMapBackground(Color.White)
}

internal suspend fun withMap(
    map: MapState = state(),
    side: Int = 512,
    block: suspend ImageComposeScene.(MapState) -> Unit
) {
    val ui = scene(side) { MapUI(Modifier.fillMaxSize(), map) }
    try {
        ui.frames(3)
        ui.block(map)
    } finally {
        ui.close()
        map.shutdown()
    }
}
