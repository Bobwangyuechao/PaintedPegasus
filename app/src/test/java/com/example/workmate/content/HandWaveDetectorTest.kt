package com.example.workmate.content

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandWaveDetectorTest {
    @Test
    fun recognizesThreeAlternatingSweeps() {
        val wave = HandWaveDetector()
        assertFalse(wave.update(0f, 0))
        assertFalse(wave.update(.12f, 260))
        assertFalse(wave.update(-.03f, 550))
        assertTrue(wave.update(.11f, 840))
        assertFalse(wave.update(.11f, 870))
    }

    @Test
    fun doesNotCombineSlowOrInterruptedSweeps() {
        val wave = HandWaveDetector()
        assertFalse(wave.update(0f, 0))
        assertFalse(wave.update(.12f, 350))
        assertFalse(wave.update(null, 500))
        assertFalse(wave.update(-.12f, 700))
        assertFalse(wave.update(0f, 1000))
        assertFalse(wave.update(-.12f, 1600))
        assertFalse(wave.update(.12f, 2300))
    }

    @Test
    fun ignoresSmallHandJitter() {
        val wave = HandWaveDetector()
        repeat(10) { index ->
            assertFalse(wave.update(if (index % 2 == 0) -.02f else .02f, index * 100L))
        }
    }
}
