package com.example.workmate.content

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class PalmSummonTest {
    @Test fun palmYawDoesNotAlternateDuringBirthLoweringOrJump() {
        val eye = Vector3(0f, 1.55f, 0f)
        var yaw = 44f
        for (frame in 0..300) {
            val glance = (frame / 60f).coerceAtMost(1f)
            val jump = ((frame - 180) / 90f).coerceIn(0f, 1f)
            val feet = Vector3(0f, 1.4f - frame * .004f, -.78f - 2.72f * jump)
            val next = palmYaw(yaw, feet, eye, glance, jump)
            assertTrue("frame $frame: $yaw to $next", kotlin.math.abs(next - yaw) < .4f)
            if (frame in 60..180) assertEquals(23f, next, .001f)
            yaw = next
        }
        assertEquals(0f, yaw, .001f)
    }

    @Test fun palmYawCrossesBehindViewerWithoutFullTurn() {
        val yaw = palmYaw(179f, Vector3(.01f, 0f, 1f), Vector3(0f, 1f, 0f), 1f, 1f)
        assertTrue(yaw in 180f..181f)
    }

    private val hand = Vector3(.15f,1.2f,-.46f)
    private val lowered = Vector3(.15f,.85f,-.46f)
    private val floor = Vector3(0f,0f,-2.05f)

    @Test fun palmNormalRejectsBackOfHandAndWaves() {
        val wrist = Vector3(0f,0f,0f)
        val i = Vector3(.03f,0f,-.1f)
        val l = Vector3(-.03f,0f,-.1f)
        assertTrue(palmUp(wrist,i,l))
        assertFalse(palmUp(wrist,l,i))
        assertFalse(palmUp(wrist,i,i))
        assertFalse(palmUp(wrist,Vector3(.03f,.1f,0f),Vector3(-.03f,.1f,0f)))
    }

    @Test fun lostTrackingAndMissingFloorCannotRelease() {
        val p = PalmSummon()
        p.begin(true)
        repeat(50) { p.advance(.05f,hand,hand,null) }
        assertEquals(PalmPhase.HELD,p.phase)
        repeat(14) { p.advance(.05f,lowered,hand,null) }
        assertEquals(PalmPhase.HELD,p.phase)
        repeat(4) { p.advance(.05f,null,hand,floor) }
        assertFalse(p.tracked)
        assertEquals(PalmPhase.HELD,p.phase)
        repeat(12) { p.advance(.05f,null,hand,floor) }
        assertEquals(PalmPhase.WAITING,p.phase)
        assertNull(p.anchor)
    }

    @Test fun handAndDemoLandOnSameFloorAndReset() {
        for (demo in listOf(true,false)) {
            val p = PalmSummon()
            p.begin(true)
            p.simulate = demo
            repeat(50) { p.advance(.05f,if (demo) null else hand,hand,floor) }
            assertEquals(PalmPhase.HELD,p.phase)
            assertEquals(demo, p.holdingSimulation)
            p.lower = demo
            assertFalse(p.holdingSimulation)
            repeat(18) { p.advance(.05f,if (demo) null else lowered,hand,floor) }
            assertEquals(PalmPhase.JUMP,p.phase)
            repeat(25) { p.advance(.05f,null,hand,floor) }
            assertEquals(PalmPhase.LANDED,p.phase)
            assertSame(floor,p.landing)
            assertTrue(p.exploring)
            p.begin(false)
            assertFalse(p.exploring || p.busy || p.simulate || p.lower)
        }
    }

    @Test fun simulatedPalmStaysFixedUntilReleasedAndResetsBetweenSummons() {
        val p = PalmSummon()
        for (origin in listOf(hand, lowered)) {
            p.begin(true)
            p.simulate = true
            p.advance(.05f, null, origin, floor)
            repeat(120) {
                p.advance(.05f, lowered, if (it % 2 == 0) floor else hand, floor)
                val at = requireNotNull(p.anchor)
                assertEquals(origin.x, at.x, .0001f)
                assertEquals(origin.y, at.y, .0001f)
                assertEquals(origin.z, at.z, .0001f)
            }
            assertEquals(PalmPhase.HELD, p.phase)
        }
    }

    @Test fun explicitDestinationTakesControl() {
        val state = RoomPlacementState()
        state.startDemo()
        state.palm.exploring = true
        state.walkTo(HorseSpot.LEFT)
        assertFalse(state.palm.exploring)
        assertNotNull(state.destination)
        state.startScan()
        assertNull(state.landingPoint())
    }
}
