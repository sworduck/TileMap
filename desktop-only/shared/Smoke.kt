@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package consumer

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import java.io.File

internal val png = checkNotNull(object {}.javaClass.getResourceAsStream("/A/0/0/0.png")).use { it.readBytes() }

internal suspend fun show(name: String, ready: () -> Boolean, content: @Composable () -> Unit) {
    val scene = ImageComposeScene(256, 256, Density(1f), coroutineContext = Dispatchers.Main, content = content)
    try {
        withTimeout(15000) {
            while (!ready()) {
                scene.render(System.nanoTime()).close()
                delay(16)
            }
            repeat(4) { scene.render(System.nanoTime()).close(); delay(20) }
        }
        val file = File("build/frames/$name.png")
        file.parentFile.mkdirs()
        scene.render(System.nanoTime()).use { image ->
            checkNotNull(image.encodeToData()).use { file.writeBytes(it.bytes) }
        }
        println("Rendered $name")
    } finally {
        scene.close()
    }
}
