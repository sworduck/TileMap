package dev.tilemap.sample

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FixtureTest {
    @Test fun rowIsY() {
        assertEquals("A/2/3/1.png", Fixture.Mint.path(row = 1, column = 3, level = 2))
        assertEquals("B/2/1/3.png", Fixture.Apricot.path(row = 3, column = 1, level = 2))
    }

    @Test fun finiteGrids() {
        for (fixture in Fixture.entries) {
            val paths = buildSet {
                repeat(fixture.levels) { z ->
                    val side = if (fixture == Fixture.Warehouse) 4 else 1 shl z
                    repeat(side) { y -> repeat(side) { x -> add(fixture.path(y, x, z)) } }
                    assertFailsWith<IllegalArgumentException> { fixture.path(side, 0, z) }
                    assertFailsWith<IllegalArgumentException> { fixture.path(0, side, z) }
                }
            }
            assertEquals(if (fixture == Fixture.Warehouse) 16 else 21, paths.size)
            assertFailsWith<IllegalArgumentException> { fixture.path(-1, 0, 0) }
            assertFailsWith<IllegalArgumentException> { fixture.path(0, 0, fixture.levels) }
        }
    }
}
