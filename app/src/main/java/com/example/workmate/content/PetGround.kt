package com.example.workmate.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** One horizontal quad and texture shared by every instance of a mark. */
private class GroundDecal(name: String, width: Float, length: Float, paint: Canvas.() -> Unit) {
    private val texture = TextureResource(Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also {
        Canvas(it).paint()
    })
    private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setCullingMode(MaterialCullingMode.NONE)
        setBaseColor(Color4(1f, 1f, 1f, 1f))
        setBaseColorTexture(texture)
    }
    private val mesh = MeshResource.createWithMeshModel(
        MeshModel(
            positions = listOf(
                Vector3(-width / 2, 0f, length / 2), Vector3(width / 2, 0f, length / 2),
                Vector3(width / 2, 0f, -length / 2), Vector3(-width / 2, 0f, -length / 2),
            ),
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            uv0 = listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f)),
        ),
        name = name,
    )

    fun attach(parent: Entity) = ModelEntity(mesh, material).apply {
        components.set(OpacityControllerComponent(1f))
        enabled = false
        parent.addChild(this)
    }

    fun close() {
        mesh.close()
        material.close()
        texture.close()
    }
}

internal class ContactShadow(root: Entity, pet: Pet, scale: Float) {
    private val width = when (pet) {
        Pet.HORSE -> 1.48f
        Pet.CAT -> .32f
        Pet.DOG -> .44f
        Pet.DRAGON -> 1.32f
    } * scale
    private val decal = GroundDecal("pet-shadow", width, width * 1.96f) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(64f, 64f, 64f,
                intArrayOf(0x800c0a0b.toInt(), 0x470c0a0b, 0x000c0a0b),
                floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
        }
        drawCircle(64f, 64f, 64f, paint)
    }
    private val shadow = decal.attach(root)

    fun place(point: Vector3, yaw: Float, opacity: Float = 1f) {
        shadow.enabled = opacity > .01f
        shadow.components[OpacityControllerComponent::class.java]?.opacity = opacity
        shadow.components[TransformComponent::class.java]?.apply {
            position = point
            eulerAngles = EulerAngles(yaw = yaw)
        }
    }

    fun hide() { shadow.enabled = false }
    fun close() = decal.close()
}

private fun Canvas.paintPrint(pet: Pet, ink: Int) {
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    when (pet) {
        Pet.HORSE -> {
            brush.strokeCap = Paint.Cap.ROUND
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = 17f
            drawArc(20f, 14f, 108f, 112f, 139f, 262f, false, brush)
            brush.strokeWidth = 5f
            brush.alpha = 150
            drawArc(35f, 30f, 93f, 98f, 150f, 240f, false, brush)
        }
        Pet.DRAGON -> {
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = 4f
            drawCircle(64f, 64f, 41f, brush)
            brush.strokeWidth = 2f
            drawArc(9f, 9f, 119f, 119f, 22f, 235f, false, brush)
        }
        Pet.CAT, Pet.DOG -> {
            drawOval(33f, 62f, 95f, 107f, brush)
            drawCircle(64f, 70f, 18f, brush)
            val toeLength = if (pet == Pet.DOG) 16f else 12f
            for (i in 0..3) {
                val x = 22f + 28f * i
                val y = if (i == 0 || i == 3) 49f else 28f
                drawOval(x - 11f, y - toeLength, x + 11f, y + toeLength, brush)
            }
        }
    }
}

internal class InkTrail(private val root: Entity, private val pet: Pet, ink: Int) {
    private val size = when (pet) {
        Pet.HORSE -> .165f
        Pet.DOG -> .108f
        Pet.CAT -> .088f
        Pet.DRAGON -> .4f
    }
    private val decal = GroundDecal("ink-${pet.name}", size, size) { paintPrint(pet, ink) }
    private val marks = List(10) { decal.attach(root) }
    private val ages = FloatArray(marks.size)
    private var index = 0
    private var distance = 0f

    fun reset() {
        index = 0
        distance = 0f
        marks.forEach { it.enabled = false }
    }

    fun advance(elapsed: Float, step: Float, point: Vector3, yaw: Float) {
        for (i in marks.indices) {
            val mark = marks[i]
            if (!mark.enabled) continue
            ages[i] += elapsed
            val t = (ages[i] / 1.65f).coerceAtMost(1f)
            mark.components[OpacityControllerComponent::class.java]?.opacity = .92f * (1f - t * t)
            if (pet == Pet.DRAGON) {
                val radius = .35f + 1.45f * t
                mark.components[TransformComponent::class.java]?.scaleVector = Vector3(radius, 1f, radius)
            }
            mark.enabled = t < 1f
        }
        distance += step
        val separation = if (pet == Pet.DRAGON) .14f else size * 1.34f
        if (distance < separation) return
        distance %= separation
        val rad = Math.toRadians(yaw.toDouble()).toFloat()
        val side = if (pet == Pet.DRAGON) 0f else if (index % 2 == 0) size * .52f else -size * .52f
        val offsetX = side * cos(rad) - size * sin(rad)
        val offsetZ = -side * sin(rad) - size * cos(rad)
        val floor = Vector3(point.x + offsetX, point.y + .014f, point.z + offsetZ)
        val mark = marks[index]
        mark.components[TransformComponent::class.java]?.apply {
            position = root.convertPositionFrom(floor, null)
            eulerAngles = EulerAngles(yaw = yaw)
            if (pet == Pet.DRAGON) scaleVector = Vector3(.35f, 1f, .35f)
        }
        mark.components[OpacityControllerComponent::class.java]?.opacity = .92f
        mark.enabled = true
        ages[index] = 0f
        index = (index + 1) % marks.size
    }

    fun close() = decal.close()
}
