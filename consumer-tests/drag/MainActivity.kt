package example

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var down = 0L
        setContent {
            DragChecks({ Log.i("TileMapDrag", it) }) { action, at ->
                val now = SystemClock.uptimeMillis()
                if (action == MotionEvent.ACTION_DOWN) down = now
                val event = MotionEvent.obtain(down, now, action, at.x, at.y, 0)
                try {
                    dispatchTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
        }
    }
}
