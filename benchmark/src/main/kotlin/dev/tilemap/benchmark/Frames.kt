package dev.tilemap.benchmark

import android.content.Intent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.os.SystemClock
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Frames {
    @get:Rule val rule = MacrobenchmarkRule()

    // Some OEMs expose the Compose node to shell dumps but not to cross-app UiAutomator.
    // Read only the current demo process and require the exact number of drawn ids.
    private fun awaitScene(device: UiDevice, pkg: String, case: String) {
        val deadline = SystemClock.elapsedRealtime() + 120_000
        val expected = case.takeLastWhile(Char::isDigit).toIntOrNull() ?: 0
        val pid = device.executeShellCommand("pidof $pkg").trim().toIntOrNull()
            ?: error("Demo process missing")
        while (SystemClock.elapsedRealtime() < deadline) {
            val lines = device.executeShellCommand("logcat -d --pid=$pid -v raw -s TileMapFrames:I")
            val row = lines.lineSequence().lastOrNull { it.trimEnd().endsWith(", case=$case") }
            if (row != null) {
                check(row.startsWith("size=$expected, drawn=$expected,")) { "Incomplete scene $row" }
                // Allow the six final frames of FrameProbe to settle before warmup.
                SystemClock.sleep(400)
                return
            }
            SystemClock.sleep(250)
        }
        error("No readiness report from $case")
    }

    private fun pan(case: String) {
        val pkg = "dev.tilemap.demo"
        val count = InstrumentationRegistry.getArguments().getString("iterations")?.toInt() ?: 5
        rule.measureRepeated(
            packageName = pkg,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.None(),
            iterations = count,
            setupBlock = {
                if (iteration == 0) {
                    pressHome()
                    startActivityAndWait(Intent().apply {
                        setClassName(pkg, "$pkg.MainActivity")
                        putExtra("profileCase", case)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    })
                    awaitScene(device, pkg, case)
                    // Warm up the gesture path before starting the first measured iteration.
                    val x = device.displayWidth / 2
                    val y = device.displayHeight / 2
                    check(device.swipe(x + 100, y, x - 100, y, 36)) { "Swipe injection failed" }
                    check(device.swipe(x - 100, y, x + 100, y, 36)) { "Swipe injection failed" }
                    device.waitForIdle()
                }
            }
        ) {
            val x = device.displayWidth / 2
            val y = device.displayHeight / 2
            check(device.swipe(x + 160, y, x - 160, y, 64)) { "Swipe injection failed" }
            check(device.swipe(x - 160, y, x + 160, y, 64)) { "Swipe injection failed" }
            device.waitForIdle()
        }
    }

    @Test fun base0() = pan("base-0")
    @Test fun map0() = pan("map-0")
    @Test fun base100() = pan("base-100")
    @Test fun map100() = pan("map-100")
    @Test fun base1000() = pan("base-1000")
    @Test fun map1000() = pan("map-1000")
    @Test fun base7000() = pan("base-7000")
    @Test fun map7000() = pan("map-7000")
    @Test fun baseTrack() = pan("base-track")
    @Test fun mapTrack() = pan("map-track")
    @Test fun baseStandard100() = pan("base-standard100")
    @Test fun mapStandard100() = pan("map-standard100")
    @Test fun baseStandard1000() = pan("base-standard1000")
    @Test fun mapStandard1000() = pan("map-standard1000")
    @Test fun baseActions1000() = pan("base-actions1000")
    @Test fun mapActions1000() = pan("map-actions1000")
    @Test fun defaultTrack() = pan("default-track")
}
