package dev.tilemap.sources

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import dev.tilemap.TileId
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cosh
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal val stops = intArrayOf(0, 500, 1200, 2200, 3300, 4500)
internal val ramp = intArrayOf(0x528B79, 0x83B08B, 0xC6CF96, 0xE2BE83, 0xAA7963, 0xF6F9FF)

private val colors = IntArray(stops.last() + 1) { h ->
    val i = stops.indexOfFirst { it >= h }.coerceAtLeast(1)
    val mix = (h - stops[i - 1]).toFloat() / (stops[i] - stops[i - 1])
    fun channel(shift: Int): Int {
        val a = ramp[i - 1] shr shift and 255
        val b = ramp[i] shr shift and 255
        return (a + (b - a) * mix).roundToInt()
    }
    Color.rgb(channel(16), channel(8), channel(0))
}

// Terrarium encodes elevation in metres. Shade the local gradient from the north-west.
// One-sided differences at the edges avoid downloading any neighbouring tiles.
internal suspend fun relief(png: ByteArray, tile: TileId): ByteArray {
    val side = 256
    val input = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size))
    val pixels = IntArray(side * side)
    try {
        require(input.width == side && input.height == side)
        input.getPixels(pixels, 0, side, 0, 0, side, side)
    } finally {
        input.recycle()
    }
    val heights = FloatArray(pixels.size) { i -> (pixels[i] and 0xffffff) / 256f - 32768f }
    val tiles = 1 shl tile.z
    val metresPerPixel = (40075016.686 / (tiles * side) /
        cosh(PI * (1 - 2 * (tile.y + 0.5) / tiles))).toFloat()
    for (y in 0 until side) {
        currentCoroutineContext().ensureActive()
        val up = (y - 1).coerceAtLeast(0)
        val down = (y + 1).coerceAtMost(side - 1)
        for (x in 0 until side) {
            val k = y * side + x
            val left = (x - 1).coerceAtLeast(0)
            val right = (x + 1).coerceAtMost(side - 1)
            val dx = (heights[y * side + right] - heights[y * side + left]) / ((right - left) * metresPerPixel)
            val dy = (heights[down * side + x] - heights[up * side + x]) / ((down - up) * metresPerPixel)
            val light = (0.56f + 0.44f * (1 + dx + dy) / sqrt(1 + dx * dx + dy * dy)).coerceIn(0.48f, 1.22f)
            val c = colors[heights[k].roundToInt().coerceIn(colors.indices)]
            pixels[k] = Color.rgb(
                (Color.red(c) * light).toInt().coerceAtMost(255),
                (Color.green(c) * light).toInt().coerceAtMost(255),
                (Color.blue(c) * light).toInt().coerceAtMost(255)
            )
        }
    }
    val output = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    return try {
        val buffer = ByteArrayOutputStream()
        check(output.compress(Bitmap.CompressFormat.PNG, 100, buffer))
        buffer.toByteArray()
    } finally {
        output.recycle()
    }
}
