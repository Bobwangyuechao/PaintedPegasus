package com.example.workmate.content

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class SpiritBrushTest {
    @Test fun speedChangesWidthWithinAlbumLimits() {
        assertTrue(brushWidth(10f, 10f, .02f) > brushWidth(10f, 10f, 1f))
        for (size in listOf(2f, 10f, 24f)) {
            assertTrue(brushWidth(size, size, 0f) in 2f..24f)
            assertTrue(brushWidth(size, size, 3f) in 2f..24f)
        }
    }

    @Test fun smoothingPreservesEndpointsAndPenLifts() {
        val session = WorkMateSession()
        val air = session.air
        air.add(Vector3(0f, 0f, -1f), session)
        air.add(Vector3(.01f, .006f, -1f), session)
        air.add(Vector3(.02f, 0f, -1f), session)
        air.end()
        val line = air.lines.single()
        assertEquals(0f, line.points.first().x, 0f)
        assertEquals(.02f, line.points.last().x, 0f)
        assertTrue(line.points[1].y < .006f)
        assertEquals(line.widths.drop(1), air.projection().map { it.width })
        air.add(Vector3(.08f, 0f, -1f), session)
        assertEquals(2, air.lines.size)
        air.undo()
        assertEquals(3, air.count)
    }
}
