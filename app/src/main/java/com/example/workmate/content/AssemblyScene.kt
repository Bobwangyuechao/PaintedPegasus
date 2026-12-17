package com.example.workmate.content

import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.EulerAngles
import kotlin.math.sin

/** Shows the hologram reveal, approach and idle animation. */
class AssemblyScene private constructor(
    val root: Entity,
    private val petRoot: Entity,
    private val animator: PetAnimator,
    private val shadow: ContactShadow,
    private val petOpacity: OpacityControllerComponent,
    private val hoofAudio: HoofAudio?,
    private val voice: PetVoice,
    private var projection: HorseProjection?,
    private val pet: Pet,
) {
    lateinit var content: com.pico.spatial.core.container.SpatialViewContent
    private var ink: InkFlight? = null
    private var launched = false

    internal fun launchInk(bounds: androidx.compose.ui.geometry.Rect, drawing: List<PaintStroke>) {
        if (launched || bounds.isEmpty || drawing.none { it.points.isNotEmpty() }) return
        val target = projection ?: return
        launched = true
        ink = InkFlight(content, root, target.root, pet, bounds, drawing)
    }

    private var canterSpeed = 1f
    val entranceDuration = HORSE_PROJECTION_DURATION

    fun animateEntrance(elapsed: Float) {
        val activeProjection = projection ?: return
        if (elapsed > INK_SCAN_END + .3f) {
            ink?.destroy()
            ink = null
        } else ink?.update(elapsed)
        activeProjection.update(elapsed)
        val blend = activeProjection.blendInto(petRoot, elapsed, pet.displayScale)
        if (pet == Pet.CAT || pet == Pet.DOG) {
            // Prepare the exact first walking pose before revealing the skinned coat.
            animator.prepareWalk()
            // The scan and the skinned coat occupy the same surface. Rendering
            // both together can cause overlapping fragments around the head.
            val reveal = elapsed >= entranceDuration
            activeProjection.root.enabled = !reveal
            petOpacity.opacity = if (reveal) 1f else 0f
            return
        }
        petOpacity.opacity = blend
        activeProjection.root.components[OpacityControllerComponent::class.java]?.opacity = 1f - blend
    }

    fun beginApproach(playbackRate: Float) {
        projection?.root?.destroy()
        projection = null
        petOpacity.opacity = 1f
        canterSpeed = playbackRate
        if (pet == Pet.HORSE) hoofAudio?.start(playbackRate)
    }

    fun approachDuration(speed: Float): Float {
        val preset = HorseMotionConfig.approachDuration(speed)
        if (pet != Pet.DOG && pet != Pet.CAT) return preset
        val distance = pet.approachEndZ - SUMMON_START_Z + .025f
        val gaitSpeed = pet.gaitMetersPerSecond * pet.displayScale
        val multiplier = pet.walkSpeedMultiplier
        return maxOf(preset, 1.45f * distance / (gaitSpeed * HorseMotionConfig.playbackRate(speed))) / multiplier
    }

    fun animateApproach(progress: Float, duration: Float) {
        val t = smoothStep(progress)
        val speed = 6f * progress * (1f - progress) * (pet.approachEndZ - SUMMON_START_Z) / duration
        val dragon = pet == Pet.DRAGON
        val profile = if (pet == Pet.HORSE || dragon) HORSE_PROFILE_YAW else 0f
        val turn = smoothStep(progress / .43f)
        val settle = smoothStep((progress - .64f) / .36f)
        val yaw = profile * (1f - turn) + pet.displayFacingYaw * settle
        val depth = SUMMON_START_Z + (pet.approachEndZ - SUMMON_START_Z) * t
        val x = if (dragon) -.035f * sin(t * Math.PI.toFloat()) else 0f
        val lift = if (dragon) .062f * t + .012f * sin(t * 8f) * (1f - settle) else 0f
        petRoot.components[TransformComponent::class.java]?.apply {
            position = Vector3(x, pet.displayBaseY + lift, depth)
            eulerAngles = EulerAngles(yaw = yaw, roll = if (dragon) 5f * sin(t * 6f) * (1f - settle) else 0f)
        }
        shadow.place(Vector3(x, pet.displayBaseY, depth), yaw, turn * if (dragon) .46f else 1f)

        val rate = when (pet) {
            Pet.HORSE -> canterSpeed * (.65f + .45f * turn) * (1f - .8f * settle)
            Pet.DRAGON -> .65f + speed * 2.5f
            else -> (speed / (pet.gaitMetersPerSecond * pet.displayScale)).coerceIn(.18f, 2.55f)
        }
        animator.move(rate, canter = pet == Pet.HORSE)
        if (progress > .94f) hoofAudio?.stop()
        else if (progress >= .13f) hoofAudio?.start(rate.coerceIn(.60f, 1.15f))
    }

    fun arriveAndGreet() {
        animator.arrive()
        hoofAudio?.stop()
        voice.greet()
    }

    private var idleSeconds = 0f
    fun keepIdlePlaying(elapsed: Float) {
        idleSeconds += elapsed
        voice.update(idleSeconds)
        animator.rest(elapsed, showcase = true)
    }

    fun silenceVoice() = voice.stop()

    fun destroy() {
        voice.close()
        hoofAudio?.close()
        root.destroy()
        shadow.close()
        animator.release()
    }

    companion object {
        suspend fun create(pet: Pet): AssemblyScene {
            val sceneRoot = Entity()
            val envTexture = TextureResource.load(
                "env/StinsonBeach.hdr",
                LoadType.FROM_ASSETS,
                ImageBasedLightingGenerationOption(),
            )
            val iblLight = Entity()
            iblLight.components.set(StageEnvironmentLightingComponent(
                source = ImageBasedLightSource.Single(envTexture),
                intensityExponent = .35f,
            ))
            sceneRoot.addChild(iblLight)

            val petRoot = Entity.loadSuspend("asset://${pet.modelPath}")
            val petOpacity = OpacityControllerComponent(0f)
            petRoot.components.set(petOpacity)
            petRoot.components[TransformComponent::class.java]?.apply {
                scaleVector = Vector3(.0001f, .0001f, .0001f)
                position = Vector3(0f, pet.displayBaseY, SUMMON_START_Z)
            }
            sceneRoot.addChild(petRoot)
            val skinnedMesh = petRoot.findSkinnedMeshEntity().firstOrNull()
                ?: error("${pet.label} model has no skinned mesh")
            petRoot.components.set(AccessibilityComponent(label = "3D ${pet.label}").apply {
                isAccessibilityElement = true
                value = pet.description
            })
            val projection = HorseProjection.load(pet)
            projection.root.components.set(OpacityControllerComponent(1f))
            sceneRoot.addChild(projection.root)
            val hoofAudio = HoofAudio.load(petRoot, pet, if (pet == Pet.HORSE) "canter" else "walk")
            return AssemblyScene(
                sceneRoot, petRoot, PetAnimator(pet, skinnedMesh), ContactShadow(sceneRoot, pet, pet.displayScale),
                petOpacity, hoofAudio, PetVoice.load(petRoot, pet, interactive = false), projection, pet,
            )
        }
    }
}

internal fun smoothStep(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal const val APPROACH_END_Z = .14f
internal const val SUMMON_START_Z = -.18f
