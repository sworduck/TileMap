package dev.tilemap.sample

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

internal fun readFixture(path: String): ByteArray =
    checkNotNull(Fixture::class.java.getResourceAsStream("/$path")) { path }.use { it.readBytes() }

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "TileMap Lab",
        state = rememberWindowState(width = 820.dp, height = 820.dp)
    ) {
        MapLab(::readFixture)
    }
}
