package dev.tilemap

import android.graphics.BitmapFactory
import java.util.zip.CRC32

internal actual fun tileImageSize(bytes: ByteArray): TileImageSize? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        TileImageSize(bounds.outWidth, bounds.outHeight)
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal actual fun pngCrc32(bytes: ByteArray, offset: Int, length: Int): Int =
    CRC32().apply { update(bytes, offset, length) }.value.toInt()
