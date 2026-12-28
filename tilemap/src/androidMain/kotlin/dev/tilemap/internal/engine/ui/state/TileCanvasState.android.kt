@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import dev.tilemap.internal.engine.core.Tile
import java.util.concurrent.Executors

internal actual fun Tile.sendToRecycle(recycleChannel: Channel<Tile>) {
    recycleChannel.trySend(this)
}

internal actual fun performRecycle(bitmap: ImageBitmap) {
    bitmap.asAndroidBitmap().recycle()
}

internal actual fun tileCanvasDispatcher(): CloseableCoroutineDispatcher {
    return Executors.newSingleThreadExecutor().asCoroutineDispatcher()
}
