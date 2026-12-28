package dev.tilemap.roads

import android.annotation.TargetApi
import android.graphics.RenderNode
import android.os.Build
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas

internal actual val polylineRecorder: (() -> PolylineRecording)? =
    if (Build.VERSION.SDK_INT >= 29) ({ AndroidPolylineRecording() }) else null

@TargetApi(29)
private class AndroidPolylineRecording : PolylineRecording {
    private var node: RenderNode? = null
    private var lastStroke = Float.NaN

    override fun draw(canvas: Canvas, width: Int, height: Int, stroke: Float, record: (Canvas) -> Unit): Boolean {
        val target = canvas.nativeCanvas
        if (!target.isHardwareAccelerated || width <= 0 || height <= 0) return false
        val block = node ?: RenderNode("TileMap roads").also {
            // Paths use the map's local origin, which is allowed to be outside this viewport.
            it.clipToBounds = false
            node = it
        }
        val resized = block.setPosition(0, 0, width, height)
        if (resized || stroke != lastStroke || !block.hasDisplayList()) {
            lastStroke = Float.NaN
            val output = block.beginRecording()
            try {
                record(Canvas(output))
            } finally {
                block.endRecording()
            }
            lastStroke = stroke
        }
        target.drawRenderNode(block)
        return true
    }

    override fun release() {
        node?.discardDisplayList()
        node = null
    }
}
