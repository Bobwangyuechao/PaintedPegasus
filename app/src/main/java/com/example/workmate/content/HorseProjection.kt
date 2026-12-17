package com.example.workmate.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

/** A stationary projection of the pet's bind pose, sliced along its vertical axis. */
internal class HorseProjection private constructor(
    val root: Entity,
    private val slices: List<OpacityControllerComponent>,
    private val scans: List<OpacityControllerComponent>,
    private val rain: List<Entity>,
    private val rainOpacity: List<OpacityControllerComponent>,
    private val pet: Pet,
) {
    fun update(elapsed: Float) {
        val scan = easedRange(elapsed, INK_SCAN_START, INK_SCAN_END) * slices.size
        slices.forEachIndexed { index, opacity ->
            opacity.opacity = ((scan - index) * 1.4f).coerceIn(0f, 1f)
        }
        val scanFade = 1f - easedRange(elapsed, 2.55f, 3.03f)
        scans.forEachIndexed { index, opacity ->
            opacity.opacity = (1f - kotlin.math.abs(scan - index - .75f)).coerceAtLeast(0f) * scanFade
        }

        val settle = easedRange(elapsed, 3.5f, HORSE_PROJECTION_DURATION)
        val rainScale = mix(.115f, HORSE_MODEL_SCALE, settle)
        val modelScale = if (pet == Pet.HORSE) rainScale else mix(.067f, HORSE_MODEL_SCALE, settle)
        val rainCorrection = rainScale / modelScale
        root.components[TransformComponent::class.java]?.apply {
            val size = modelScale
            scaleVector = Vector3(size, size, size)
            val startDepth = if (pet == Pet.HORSE) .055f else SUMMON_START_Z
            val baseY = if (pet == Pet.HORSE) mix(-.095f, HORSE_BASE_Y, settle) else pet.displayBaseY
            position = Vector3(0f, baseY, mix(startDepth, SUMMON_START_Z, settle))
            val yaw = when (pet) {
                Pet.DOG, Pet.CAT -> 0f
                Pet.HORSE, Pet.DRAGON -> HORSE_PROFILE_YAW
            }
            eulerAngles = EulerAngles(yaw = yaw)
        }
        val rainFade = easedRange(elapsed, .54f, 1.25f) * (1f - easedRange(elapsed, 3.35f, 4.10f))
        rain.forEachIndexed { index, column ->
            val side = if (index % 2 == 0) -1f else 1f
            val fall = (elapsed * (.44f + index % 4 * .08f) + index * .31f) % 1f
            column.components[TransformComponent::class.java]?.apply {
                position = Vector3(
                    (.40f + index % 3 * .17f) * rainCorrection,
                    (.42f - fall * 2.4f) * rainCorrection,
                    side * (1.55f + index / 2 * .25f) * rainCorrection,
                )
                scaleVector = Vector3(rainCorrection, rainCorrection, rainCorrection)
            }
            rainOpacity[index].opacity = rainFade
        }
    }

    fun blendInto(horse: Entity, elapsed: Float, modelScale: Float): Float {
        val transform = root.components[TransformComponent::class.java] ?: return 0f
        horse.components[TransformComponent::class.java]?.apply {
            position = transform.position
            val scale = transform.scaleVector.x * modelScale / HORSE_MODEL_SCALE
            scaleVector = Vector3(scale, scale, scale)
            eulerAngles = transform.eulerAngles
        }
        return easedRange(elapsed, 3.68f, HORSE_PROJECTION_DURATION)
    }

    companion object {
        suspend fun load(pet: Pet): HorseProjection {
            val path = if (pet == Pet.HORSE) "warhorse/horse-projection.glb" else "pets/${pet.name.lowercase()}-projection.glb"
            val root = Entity.loadSuspend("asset://$path")
            val group = requireNotNull(root.findEntity("horse_projection"))
            val slices = List(26) { hideUntilReveal(requireNotNull(group.findEntity("surface_$it"))) }
            val scans = List(slices.size - 1) { hideUntilReveal(requireNotNull(group.findEntity("scan_$it"))) }
            val rain = List(12) { requireNotNull(group.findEntity("rain_$it")) }
            return HorseProjection(root, slices, scans, rain, rain.map(::hideUntilReveal), pet).also { it.update(0f) }
        }

        private fun hideUntilReveal(entity: Entity) = OpacityControllerComponent(0f).also {
            entity.components.set(it)
        }

        private fun mix(from: Float, to: Float, amount: Float) = from + (to - from) * amount

        private fun easedRange(value: Float, from: Float, to: Float): Float {
            val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

internal const val HORSE_PROJECTION_DURATION = 4.24f
internal const val HORSE_MODEL_SCALE = .048f
internal const val HORSE_BASE_Y = -.04f
internal const val HORSE_PROFILE_YAW = -75f
