package dev.tilemap

import android.graphics.BitmapFactory

internal actual fun tileImageSize(bytes: ByteArray): TileImageSize? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        TileImageSize(bounds.outWidth, bounds.outHeight)
    } catch (_: IllegalArgumentException) {
        null
    }
}
