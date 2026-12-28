package dev.tilemap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Draw the current map's marker. A custom marker lambda can replace this entirely. */
@Composable
fun ThemedMapMarker() {
    val draw = LocalMarker.current
    if (draw == null) DefaultMapMarker() else draw()
}

/**
 * A pin whose tip is at the bottom center of its measured bounds.
 *
 * @param color Pin fill color from the current theme by default.
 */
@Composable
fun DefaultMapMarker(color: Color = TileMapDefaults.style.markerColor) =
    DefaultMapMarker(Modifier, color)

/**
 * Customize the built-in pin without replacing its drawing or its themed default color.
 *
 * @param modifier Applied before the default size of 32 by 40 dp.
 * @param color Pin fill color from the current theme by default.
 */
@Composable
fun DefaultMapMarker(modifier: Modifier, color: Color = TileMapDefaults.style.markerColor) {
    Canvas(modifier.size(32.dp, 40.dp)) {
        val w = size.width
        val h = size.height
        val pin = Path().apply {
            moveTo(w * .5f, h * .97f)
            cubicTo(w * .39f, h * .81f, w * .04f, h * .56f, w * .04f, h * .38f)
            cubicTo(w * .04f, -h * .09f, w * .96f, -h * .09f, w * .96f, h * .38f)
            cubicTo(w * .96f, h * .56f, w * .61f, h * .81f, w * .5f, h * .97f)
            close()
        }
        drawPath(pin, color)
        drawPath(pin, Color.White, style = Stroke(2.dp.toPx()))
        drawCircle(Color.White, w * .16f, Offset(w / 2, h * .38f))
    }
}
