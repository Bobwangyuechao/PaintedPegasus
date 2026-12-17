package com.example.workmate.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceStartTest {
    @Test
    fun eachClosureAutomaticallySummonsAtMostOnce() {
        val contour = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        val session = WorkMateSession()
        listOf(0, 1, 2, 3).forEach { assertTrue(session.addGuidePoint(it, contour)) }
        assertFalse(session.summonCompletedDrawing())

        assertTrue(session.addGuidePoint(0, contour))
        assertTrue(session.summonCompletedDrawing())
        assertTrue(session.isTransformed)
        assertFalse(session.summonCompletedDrawing())

        session.redraw()
        assertFalse(session.isOutlineClosed)
        assertTrue(session.strokes.isEmpty())
        assertTrue(session.guideIndices.isEmpty())
        assertFalse(session.summonCompletedDrawing())
        session.undo()
        assertTrue(session.strokes.isEmpty())
        listOf(2, 3, 0, 1, 2).forEach { assertTrue(session.addGuidePoint(it, contour)) }
        assertTrue(session.summonCompletedDrawing())
    }

    @Test
    fun closesAtTheChosenStartInEitherDirection() {
        val contour = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        for (order in listOf(listOf(2, 3, 0, 1, 2), listOf(2, 1, 0, 3, 2))) {
            val session = WorkMateSession()
            order.dropLast(1).forEach { assertTrue(session.addGuidePoint(it, contour)) }
            assertFalse(session.isOutlineClosed)
            assertEquals(2, session.nextGuideIndex(contour.size))
            assertTrue(session.addGuidePoint(order.last(), contour))
            assertTrue(session.isOutlineClosed)
            assertEquals(contour[2], session.strokes.last().points.last())
            session.undo()
            assertFalse(session.isOutlineClosed)
            assertEquals(2, session.nextGuideIndex(contour.size))
        }
    }
}
