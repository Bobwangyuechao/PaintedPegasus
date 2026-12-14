package com.example.workmate.content

import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationTransitionMode
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.EulerAngles
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin

/** Shows the hologram reveal, approach and idle animation. */
class AssemblyScene private constructor(
    val root: Entity,
    private val petRoot: Entity,
    private val skinnedMesh: Entity,
    private val canter: AnimationResource,
    private val idle: AnimationResource,
    private val greeting: AnimationResource?,
    private val petOpacity: OpacityControllerComponent,
    private val hoofAudio: HoofAudio?,
    private var projection: HorseProjection?,
    private val pet: Pet,
) {
    private val transition = AnimationPlayConfig(
        transitionDuration = .24f,
        transitionMode = AnimationTransitionMode.CROSSFADE,
    )
    private var idlePlayback: AnimationPlaybackController? = null
    private var walkPlayback: AnimationPlaybackController? = null
    private var greetingEndsAt = 0L
    val entranceDuration = HORSE_PROJECTION_DURATION

    fun animateEntrance(elapsed: Float) {
        val activeProjection = projection ?: return
        activeProjection.update(elapsed)
        val blend = activeProjection.blendInto(petRoot, elapsed, pet.displayScale)
        if ((pet == Pet.CAT || pet == Pet.DOG) && walkPlayback == null) {
            // Evaluate the opening pose while the skinned mesh is still hidden.
            walkPlayback = skinnedMesh.playAnimation(canter).also { it.setSpeed(.001f) }
        }
        if (pet == Pet.CAT) {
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
        if (pet == Pet.HORSE) {
            skinnedMesh.playAnimation(canter).setSpeed(playbackRate)
            hoofAudio?.start(playbackRate)
        } else {
            val playback = walkPlayback ?: skinnedMesh.playAnimation(canter, transition)
            playback.setSpeed(.42f)
            walkPlayback = playback
        }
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
        if (pet != Pet.HORSE) {
            animatePetApproach(progress, duration)
            return
        }
        val turn = (progress / .42f).coerceIn(0f, 1f)
        val easedTurn = turn * turn * (3f - 2f * turn)
        val depth = SUMMON_START_Z + (pet.approachEndZ - SUMMON_START_Z) * progress * progress
        petRoot.components[TransformComponent::class.java]?.apply {
            position = Vector3(0f, pet.displayBaseY, depth)
            eulerAngles = EulerAngles(yaw = pet.displayFacingYaw + (HORSE_PROFILE_YAW - pet.displayFacingYaw) * (1f - easedTurn))
        }
    }

    private fun animatePetApproach(progress: Float, duration: Float) {
        val travel = (progress / .88f).coerceIn(0f, 1f)
        val t = travel * travel * (3f - 2f * travel)
        val remaining = 1f - t
        val depthSpan = pet.approachEndZ - SUMMON_START_Z
        val isDragon = pet == Pet.DRAGON
        val curvedStep = if (isDragon) -.058f else 0f
        val x = 3f * remaining * remaining * t * curvedStep
        val depth = SUMMON_START_Z + depthSpan * (.24f * remaining * remaining * t +
            2.16f * remaining * t * t + t * t * t)
        val tangentX = 3f * curvedStep * remaining * (1f - 3f * t)
        val tangentZ = depthSpan * (.24f * remaining * remaining + 3.84f * remaining * t + .84f * t * t)
        val heading = Math.toDegrees(atan2(tangentX, tangentZ).toDouble()).toFloat()
        val greet = if (isDragon) ((progress - .82f) / .18f).coerceIn(0f, 1f)
            else ((progress - .80f) / .20f).coerceIn(0f, 1f)
        val greetEase = greet * greet * (3f - 2f * greet)
        val yaw = heading + (pet.displayFacingYaw - heading) * greetEase
        val lift = if (isDragon) .062f * t + .012f * sin(t * 8f) * (1f - greetEase) else 0f
        petRoot.components[TransformComponent::class.java]?.apply {
            position = Vector3(x, pet.displayBaseY + lift, depth)
            eulerAngles = EulerAngles(yaw = yaw, roll = if (isDragon) 6f * sin(t * 6f) * (1f - greetEase) else 0f)
        }

        val variance = 6f * travel * (1f - travel) / (.88f * duration)
        val speed = hypot(tangentX, tangentZ) * variance
        val rate = if (isDragon) .65f + speed * 2.5f
            else speed / (pet.gaitMetersPerSecond * pet.displayScale)
        val idleStart = if (isDragon) .84f else .88f
        if (progress >= idleStart && idlePlayback == null) {
            idlePlayback = skinnedMesh.playAnimation(idle, transition)
            walkPlayback = null
            hoofAudio?.stop()
        } else if (idlePlayback == null) {
            val walk = walkPlayback
            val activeWalk = if (!isDragon && (walk == null || walk.isComplete() || walk.isStopped())) {
                skinnedMesh.playAnimation(canter).also { walkPlayback = it }
            } else walk
            activeWalk?.setSpeed(rate.coerceIn(.18f, 1.35f * pet.walkSpeedMultiplier))
            if (progress in 0.18f..0.72f) hoofAudio?.start(rate.coerceIn(.55f, 1.15f))
        }
    }

    fun arriveAndGreet() {
        animateApproach(1f, 1f)
        if (greeting != null) {
            skinnedMesh.playAnimation(greeting, AnimationPlayConfig(
                transitionDuration = .09f,
                transitionMode = AnimationTransitionMode.CROSSFADE,
            ))
            greetingEndsAt = System.nanoTime() + 500_000_000L
            idlePlayback = null
        } else if (idlePlayback == null) idlePlayback = skinnedMesh.playAnimation(idle, transition)
        hoofAudio?.stop()
    }

    fun keepIdlePlaying() {
        if (greetingEndsAt != 0L) {
            if (System.nanoTime() < greetingEndsAt) return
            greetingEndsAt = 0L
            idlePlayback = skinnedMesh.playAnimation(idle, transition)
            return
        }
        val playback = idlePlayback
        if (playback == null || playback.isComplete() || playback.isStopped()) {
            idlePlayback = skinnedMesh.playAnimation(idle)
        }
    }

    fun destroy() {
        hoofAudio?.close()
        root.destroy()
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
                intensityExponent = 0f,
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
            val animations = skinnedMesh.getAnimationResources()
            require(animations.size > maxOf(pet.idleClip, pet.approachClip)) { "Missing animations for ${pet.label}" }

            petRoot.components.set(AccessibilityComponent(label = "3D ${pet.label}").apply {
                isAccessibilityElement = true
                value = pet.description
            })
            val projection = HorseProjection.load(pet)
            projection.root.components.set(OpacityControllerComponent(1f))
            sceneRoot.addChild(projection.root)
            val hoofAudio = HoofAudio.load(petRoot, pet, if (pet == Pet.HORSE) "canter" else "walk")
            val approach = pet.playbackClip(animations.toList(), pet.approachClip, "Walk")
            val idle = pet.playbackClip(animations.toList(), pet.idleClip, "Idle")
            val greeting = if (pet == Pet.DRAGON) null else animations.first { it.getName() == "z_arrival" }
            return AssemblyScene(sceneRoot, petRoot, skinnedMesh, approach, idle, greeting, petOpacity, hoofAudio, projection, pet)
        }
    }
}

internal const val APPROACH_END_Z = .14f
internal const val SUMMON_START_Z = -.18f
