package dev.tilemap

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import java.util.zip.CRC32

internal actual fun tileImageSize(bytes: ByteArray): TileImageSize? = try {
    Data.makeFromBytes(bytes).use { data ->
        Codec.makeFromData(data).use { codec -> TileImageSize(codec.width, codec.height) }
    }
} catch (_: IllegalArgumentException) {
    null
} catch (_: IllegalStateException) {
    null
}

internal actual fun pngCrc32(bytes: ByteArray, offset: Int, length: Int): Int =
    CRC32().apply { update(bytes, offset, length) }.value.toInt()
