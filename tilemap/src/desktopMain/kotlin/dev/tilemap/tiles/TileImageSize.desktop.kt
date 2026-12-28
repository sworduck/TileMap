package dev.tilemap

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

internal actual fun tileImageSize(bytes: ByteArray): TileImageSize? = try {
    Data.makeFromBytes(bytes).use { data ->
        Codec.makeFromData(data).use { codec -> TileImageSize(codec.width, codec.height) }
    }
} catch (_: IllegalArgumentException) {
    null
} catch (_: IllegalStateException) {
    null
}
