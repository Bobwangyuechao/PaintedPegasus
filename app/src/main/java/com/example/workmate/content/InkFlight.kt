package com.example.workmate.content

import androidx.compose.ui.geometry.Rect
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val INK_SCAN_START = .85f
internal const val INK_SCAN_END = 2.95f

// Invert the projection's smoothStep so each spark lands as its band lights up.
internal fun inkArrival(index: Int): Float {
    val fraction = (index + .5f) / 104f
    var low = 0f
    var high = 1f
    repeat(14) {
        val mid = (low + high) / 2
        if (smoothStep(mid) < fraction) low = mid else high = mid
    }
    return INK_SCAN_START + high * (INK_SCAN_END - INK_SCAN_START)
}

internal class InkFlight(
    content: SpatialViewContent, scene: Entity, projection: Entity, pet: Pet,
    bounds: Rect, drawing: List<PaintStroke>,
) {
    private val root = Entity()
    private class Spark(
        val model: ModelEntity, val transform: TransformComponent, val start: Vector3, val end: Vector3,
        val arrival: Float, val radius: Float, val lane: Float,
    )
    private val sparks: List<Spark>

    init {
        scene.addChild(root)
        val targets = inkTargets(pet)
        val mesh = MeshResource.createBox(Vector3(1f, 1f, 1f))
        val materials = mutableMapOf<Int, UnlitMaterial>()
        val strokes = drawing.filter { it.points.isNotEmpty() }
        sparks = List(targets.size / 3) { i ->
            val stroke = strokes[i * strokes.size / 104]
            val (x, y) = stroke.points[(i * 17) % stroke.points.size]
            val start = content.convertPosition(
                Vector3(bounds.left + bounds.width * x, bounds.top + bounds.height * y, 0f),
                ViewCoordinateSpace.Local, scene,
            )
            val j = i * 3
            val end = projection.convertPositionTo(Vector3(targets[j], targets[j+1], targets[j+2]), scene)
            val material = materials.getOrPut(stroke.color) {
                val color = stroke.color
                fun lit(shift: Int) = .18f + .82f * ((color ushr shift) and 255) / 255f
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4(lit(16), lit(8), lit(0), 1f))
                }
            }
            val model = ModelEntity(mesh, material)
            root.addChild(model)
            val transform = requireNotNull(model.components[TransformComponent::class.java])
            model.enabled = false
            Spark(model, transform, start, end, inkArrival(i), stroke.width.coerceIn(6f, 18f) * .00034f, i % 4 - 1.5f)
        }
    }

    fun update(seconds: Float) {
        for (spark in sparks) {
            val remaining = spark.arrival - seconds
            if (remaining >= .8f) continue
            if (remaining <= -.25f) {
                if (spark.model.enabled) spark.model.enabled = false
                continue
            }
            if (!spark.model.enabled) spark.model.enabled = true
            val t = smoothStep(1f - remaining / .8f)
            val arc = 4f * t * (1f - t)
            val twist = (PI * (2 * t + spark.lane * .5f)).toFloat()
            val a = spark.start
            val b = spark.end
            spark.transform.position = Vector3(
                a.x + (b.x - a.x) * t,
                a.y + (b.y - a.y) * t + arc * (.065f + .024f * sin(twist)),
                a.z + (b.z - a.z) * t + arc * (.04f + .025f * cos(twist)),
            )
            val r = spark.radius * (smoothStep(t * 6f) * (1f - smoothStep(-remaining / .25f))).coerceAtLeast(.01f)
            spark.transform.scaleVector = Vector3(r * (1f + arc * 2f), r, r)
        }
    }

    fun destroy() = root.destroy()
}
