@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.jetbrains.skia.Bitmap
import java.io.File

internal fun onUi(block: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.Main) {
    withTimeout(45_000, block)
}

internal fun scene(side: Int = 512, content: @Composable () -> Unit) =
    ImageComposeScene(side, side, Density(1f), coroutineContext = Dispatchers.Main, content = content)

internal suspend fun ImageComposeScene.frames(count: Int = 1) {
    repeat(count) {
        render(System.nanoTime()).close()
        delay(12)
    }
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

internal fun ImageComposeScene.pixel(x: Int, y: Int) = frame { it.getColor(x, y) }

internal suspend fun ImageComposeScene.until(description: String, ready: () -> Boolean) {
    check(withTimeoutOrNull(6_000) {
        while (!ready()) frames()
        true
    } == true) { "Timed out: $description" }
}

internal suspend fun ImageComposeScene.tap(x: Int, y: Int) {
    val position = Offset(x.toFloat(), y.toFloat())
    sendPointerEvent(PointerEventType.Press, position, type = PointerType.Touch)
    frames(2)
    sendPointerEvent(PointerEventType.Release, position, type = PointerType.Touch)
    frames(28)
}
