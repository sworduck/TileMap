package example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.io.ByteArrayOutputStream

class MainActivity : ComponentActivity() {
    // Local transparent fixture. The map receives only bytes and does not depend on Android graphics.
    private val zone by lazy {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff00a48a.toInt() }
        Canvas(bitmap).drawRoundRect(4f, 4f, 252f, 252f, 42f, 42f, paint)
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PlacePicker(onConfirm = { site, id ->
                Toast.makeText(this, "$site / $id", Toast.LENGTH_SHORT).show()
            }) { path ->
                if (path == "zone.png") zone else assets.open(path).use { it.readBytes() }
            }
        }
    }
}
