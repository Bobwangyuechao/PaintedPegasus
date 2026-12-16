package com.example.workmate.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetInteractionTest {
    @Test
    fun steadyPalmFiresOnceAndTrackingGapsResetTheHold() {
        val hold = PalmHold()
        for (ms in listOf(0L, 120L, 240L)) assertFalse(hold.update(true, ms))
        assertTrue(hold.update(true, 360L))
        assertFalse(hold.update(true, 460L))
        assertFalse(hold.update(false, 480L))
        assertFalse(hold.update(true, 540L))
        for (ms in listOf(900L, 1020L, 1140L)) assertFalse(hold.update(true, ms))
        assertTrue(hold.update(true, 1260L))
    }

    @Test
    fun headReactsBeforeBodyAndLookingAwayStopsTheTurn() {
        val attention = Attention()
        assertFalse(attention.update(true, .2f))
        assertTrue(attention.update(true, .2f))
        assertEquals(0f, attention.bodyTurn(50f, .02f), .001f)
        assertFalse(attention.update(true, .3f))
        assertTrue(attention.bodyTurn(50f, .02f) > 0f)
        attention.update(false, .1f)
        assertEquals(0f, attention.bodyTurn(50f, .02f), .001f)
    }

    @Test
    fun turnAcrossNorthAndGaitChangesStayContinuous() {
        assertEquals(-2f, shortestTurn(358f), .001f)
        assertEquals(2f, shortestTurn(-358f), .001f)
        assertFalse(useTrot(1.3f, false))
        assertTrue(useTrot(1.3f, true))
    }
}
