// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.ui.view

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.nativeCanvas


internal actual class PaintPlatform(val paint: Paint)

internal actual fun makePaintPlatform(): PaintPlatform {
    return PaintPlatform(
        Paint().apply { isAntiAlias = false }
    )
}

internal actual fun updateFilterBitmap(paintPlatform: PaintPlatform, isFilteringBitmap: () -> Boolean) {
    paintPlatform.paint.isFilterBitmap = isFilteringBitmap()
}

internal actual fun setTilePaintProperties(
    paintPlatform: PaintPlatform,
    alpha: Float,
    colorFilter: ColorFilter?
) {
    paintPlatform.paint.apply {
        this.alpha = (alpha * 255).toInt()
        this.colorFilter = colorFilter?.asAndroidColorFilter()
    }
}

/* Sharing Rect instance -- safe as long as composition is done from the main thread */
internal val dest = Rect()
internal actual fun drawTileIntoCanvas(
    canvas: Canvas,
    bitmap: ImageBitmap,
    paintPlatform: PaintPlatform,
    l: Int,
    t: Int,
    width: Int,
    height: Int,
    x0: Int,
    y0: Int
) {
    val r = l + width
    val b = t + height

    /* The change of referential is done by offsetting coordinates by (x0, y0) */
    dest.set(l - x0, t - y0, r - x0, b - y0)

    canvas.nativeCanvas.drawBitmap(bitmap.asAndroidBitmap(), null, dest, paintPlatform.paint)
}
