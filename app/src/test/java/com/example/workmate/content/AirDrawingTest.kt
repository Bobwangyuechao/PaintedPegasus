package com.example.workmate.content

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class AirDrawingTest {
    @Test fun airSketchKeepsColorsAndDoesNotReplaceTheCanvasDraft() {
        val session = WorkMateSession()
        session.addGuidePoint(0, listOf(.3f to .4f))
        val original = session.strokes
        val air = session.air
        repeat(2) { layer ->
            session.chooseBrushColor(BRUSH_COLORS[layer].argb)
            air.add(Vector3(0f, 1f, -1f - layer), session)
            air.add(Vector3(.08f, 1.03f, -1f - layer), session)
            air.end()
        }
        val strokes = air.projection()
        assertEquals(BRUSH_COLORS.take(2).map { it.argb }, strokes.map { it.color })
        session.summonAir(strokes)
        assertTrue(session.summonCompletedDrawing())
        assertFalse(session.summonCompletedDrawing())
        session.redraw()
        assertEquals(original, session.strokes)
        air.undo()
        assertEquals(1, air.projection().size)
        air.clear()
        assertTrue(air.projection().isEmpty())
    }
}
