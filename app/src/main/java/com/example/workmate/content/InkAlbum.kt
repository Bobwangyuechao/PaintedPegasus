package com.example.workmate.content

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class AlbumDrawing(val pet: Pet, val strokes: List<PaintStroke>)

/** One private file per drawing. Only the visible page is decoded when browsing. */
internal class InkAlbum(private val folder: File) {
    data class Page(val file: File, val createdAt: Long)

    fun pages(): List<Page> {
        if (!folder.exists()) return emptyList()
        val files = folder.listFiles { file -> file.extension == "ink" && file.isFile }
            ?: throw IOException("Cannot read album")
        return files.map { Page(it, it.lastModified()) }.sortedByDescending { it.createdAt }
    }

    fun save(drawing: AlbumDrawing) {
        // Keep the actual coordinates so later revisions of a pet's guide do not alter old work.
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(FORMAT_VERSION)
            output.writeUTF(drawing.pet.name)
            output.writeInt(drawing.strokes.size)
            for (stroke in drawing.strokes) {
                output.writeInt(stroke.color)
                output.writeFloat(stroke.width)
                output.writeInt(stroke.points.size)
                for ((x, y) in stroke.points) {
                    output.writeFloat(x)
                    output.writeFloat(y)
                }
            }
        }
        val data = bytes.toByteArray()
        val id = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val target = folder.resolve("$id.ink")
        if (target.isFile && target.readBytes().contentEquals(data)) return

        Files.createDirectories(folder.toPath())
        val pending = File.createTempFile("page-", ".tmp", folder)
        try {
            pending.writeBytes(data)
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            pending.delete()
        }
    }

    fun read(page: Page): AlbumDrawing = DataInputStream(page.file.inputStream().buffered()).use { input ->
        if (input.readInt() != FORMAT_VERSION) throw IOException("Unsupported album page")
        val name = input.readUTF()
        val pet = Pet.entries.firstOrNull { it.name == name } ?: throw IOException("Unknown pet")
        val count = input.readInt()
        if (count !in 1..4096) throw IOException("Invalid stroke count")
        val strokes = List(count) {
            val color = input.readInt()
            val width = input.readFloat()
            val size = input.readInt()
            if (width !in 2f..24f || size !in 1..2) throw IOException("Invalid stroke")
            val points = List(size) {
                val x = input.readFloat()
                val y = input.readFloat()
                if (x !in 0f..1f || y !in 0f..1f) throw IOException("Invalid point")
                x to y
            }
            PaintStroke(points, color, width)
        }
        AlbumDrawing(pet, strokes)
    }

    fun remove(page: Page) {
        Files.deleteIfExists(page.file.toPath())
    }

    private companion object {
        const val FORMAT_VERSION = 1
    }
}
