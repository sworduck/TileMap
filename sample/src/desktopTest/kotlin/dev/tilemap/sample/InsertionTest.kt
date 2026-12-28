@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import kotlinx.coroutines.*
import java.io.File
import kotlin.test.*

class InsertionTest {
    @Test fun firstDrawOfEveryExpectedId() = runBlocking(Dispatchers.Main) {
        val rows = mutableListOf<String>()
        val ui = scene { InsertionProbe { rows += it } }
        try {
            withTimeout(120_000) {
                while (rows.lastOrNull() != "done") ui.frames()
            }
            assertEquals(25, rows.size)
            val output = File("build/frames/insertion.csv")
            output.parentFile.mkdirs()
            output.writeText("engine,size,run,first_us,all_us,drawn\n")
            for (row in rows.dropLast(1)) {
                val columns = row.split(',')
                assertEquals(columns[1], columns.last())
                assertTrue(columns[3].toLong() in 1..columns[4].toLong())
                output.appendText("$row\n")
            }
        } finally { ui.close() }
    }
}
