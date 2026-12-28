package dev.tilemap.roads

import android.os.Build
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint

// Legacy HWUI can blend overlapping translucent segments differently from individual paths.
internal actual val supportsTranslucentSegments: Boolean = Build.VERSION.SDK_INT >= 29

internal actual val segmentWriter: SegmentWriter? = SegmentWriter { canvas, points, paint ->
    val target = canvas.nativeCanvas
    if (target.isHardwareAccelerated) {
        target.drawLines(points, 0, points.size, paint.nativePaint)
        true
    } else false
}

// Legacy HWUI creates a texture for the bounds of a stroked path BEFORE clipping it
// to the viewport. A larger shape is silently dropped by the GLES path cache.
internal actual fun legacyPathLimit(canvas: Canvas): Int {
    if (Build.VERSION.SDK_INT >= 28) return 0
    val target = canvas.nativeCanvas
    return if (target.isHardwareAccelerated)
        minOf(8192, target.maximumBitmapWidth, target.maximumBitmapHeight) else 0
}
