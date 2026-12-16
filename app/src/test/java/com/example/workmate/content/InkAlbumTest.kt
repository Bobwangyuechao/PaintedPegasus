package com.example.workmate.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class InkAlbumTest {
    @get:Rule val folder = TemporaryFolder()
    private val contour = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)

    private fun finishDrawing(pet: Pet): AlbumDrawing {
        val session = WorkMateSession()
        session.choosePet(pet)
        listOf(2, 1, 0).forEach { session.addGuidePoint(it, contour) }
        session.chooseBrushColor(BRUSH_COLORS.last().argb)
        session.chooseBrushSize(22f)
        listOf(3, 2).forEach { session.addGuidePoint(it, contour) }
        assertTrue(session.summonCompletedDrawing())
        return AlbumDrawing(session.pet, session.strokes)
    }

    @Test
    fun repeatedSaveKeepsOriginalDateAndBrushesAcrossRestarts() {
        val directory = folder.root.resolve("pages")
        val drawing = finishDrawing(Pet.DOG)
        InkAlbum(directory).save(drawing)
        val reopened = InkAlbum(directory)
        val page = reopened.pages().single()
        reopened.save(drawing)
        assertEquals(page, reopened.pages().single())
        assertEquals(drawing, reopened.read(page))
        reopened.save(finishDrawing(Pet.CAT))
        assertEquals(2, reopened.pages().size)
        reopened.remove(page)
        assertEquals(Pet.CAT, reopened.read(reopened.pages().single()).pet)
    }

    @Test
    fun damagedOrUnfinishedPageDoesNotBlockOtherDrawings() {
        val album = InkAlbum(folder.root)
        folder.newFile("incomplete.tmp")
        album.save(finishDrawing(Pet.CAT))
        val broken = album.pages().single()
        broken.file.writeBytes(byteArrayOf(1))
        album.save(finishDrawing(Pet.DRAGON))
        assertThrows(IOException::class.java) { album.read(broken) }
        val other = album.pages().single { it.file != broken.file }
        assertEquals(Pet.DRAGON, album.read(other).pet)
    }

    @Test
    fun replayResumesDraftWithUndoAndDoesNotTriggerAnExtraSummon() {
        val session = WorkMateSession()
        val saved = finishDrawing(Pet.CAT)
        session.addGuidePoint(1, contour)
        session.addGuidePoint(2, contour)
        val original = session.strokes
        session.openAlbum()
        session.replayDrawing(saved)
        session.clearDrawing()
        assertTrue(session.summonCompletedDrawing())
        assertFalse(session.summonCompletedDrawing())
        assertTrue(session.isAlbumReplay)
        assertEquals(saved.strokes, session.strokes)
        assertEquals(Pet.CAT, session.pet)
        session.redraw()
        assertTrue(session.albumOpen)
        session.closeAlbum()
        assertFalse(session.isAlbumReplay)
        assertFalse(session.isOutlineClosed)
        assertFalse(session.hasPendingSummon)
        assertEquals(Pet.HORSE, session.pet)
        assertEquals(original, session.strokes)
        session.undo()
        assertEquals(listOf(1), session.guideIndices)
    }
}
