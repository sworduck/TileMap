@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import dev.tilemap.*
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import java.io.File

internal const val MINT = 0xffabe9e0.toInt()
internal const val PEACH = 0xffffdc99.toInt()
internal const val WHITE = -1
internal val flat = TileMapStyle(background = Color.White, fadeInMillis = 0)
internal fun png(path: String = "A/0/0/0") =
    checkNotNull(TileId::class.java.getResourceAsStream("/$path.png")).use { it.readBytes() }

internal fun ui(block: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.Main) {
    withTimeout(45_000, block)
}

internal suspend fun withScene(
    side: Int = 256,
    workers: Int = 4,
    content: @Composable () -> Unit,
    test: suspend ImageComposeScene.() -> Unit
) {
    val scene = ImageComposeScene(side, side, Density(1f), coroutineContext = Dispatchers.Main) {
        TileMapTheme(TileMapSettings(loading = TileLoading(parallelism = workers))) {
            Box(Modifier.fillMaxSize().background(Color.White)) { content() }
        }
    }
    try { scene.test() } finally { scene.close() }
}

internal suspend fun ImageComposeScene.frames(n: Int = 1) {
    repeat(n) { render(System.nanoTime()).close(); delay(12) }
}

internal fun <T> ImageComposeScene.frame(name: String? = null, inspect: (Bitmap) -> T): T =
    render(System.nanoTime()).use { image ->
        if (name != null) {
            val output = File("build/frames/$name.png")
            output.parentFile.mkdirs()
            checkNotNull(image.encodeToData()).use { output.writeBytes(it.bytes) }
        }
        Bitmap.makeFromImage(image).use(inspect)
    }

internal fun ImageComposeScene.pixel() = frame { it.getColor(70, 70) }

internal suspend fun ImageComposeScene.until(label: String, ready: () -> Boolean) {
    check(withTimeoutOrNull(8000) {
        while (!ready()) frames()
        true
    } == true) { "Timed out waiting for $label" }
}
