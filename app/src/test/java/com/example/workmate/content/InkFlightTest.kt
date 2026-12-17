package com.example.workmate.content

import org.junit.Assert.*
import org.junit.Test

class InkFlightTest {
    @Test fun samplesCoverEveryProjectionBand() {
        for (pet in Pet.entries) {
            val xyz = inkTargets(pet)
            assertEquals(104 * 3, xyz.size)
            assertTrue(xyz.all { it.isFinite() })
            val bands = xyz.toList().chunked(12)
            val heights = bands.map { (it[1] + it[4] + it[7] + it[10]) / 4 }
            assertTrue(pet.name, heights.zipWithNext().all { (a, b) -> b > a })
        }
    }

    @Test fun sparksLandWithTheScanBeforeThePetApproaches() {
        repeat(104) { i ->
            val time = inkArrival(i)
            val scan = smoothStep((time - INK_SCAN_START) / (INK_SCAN_END - INK_SCAN_START))
            assertEquals(i / 4, (scan * 26).toInt())
            assertTrue(time > .8f && time + .3f < HORSE_PROJECTION_DURATION)
        }
    }
}
