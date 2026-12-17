package com.example.workmate.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.AnimationTransitionMode
import com.pico.spatial.core.ecs.animation.SpatialAnimation
import com.pico.spatial.core.ecs.resource.AnimationResource

/** One timeline per skeleton. Walking can interrupt a reaction, and touch takes priority over gaze. */
internal class PetAnimator(private val pet: Pet, private val skeleton: Entity) {
    private val clips = skeleton.getAnimationResources().associateBy { it.getName() }
    private val loops = mutableMapOf<String, AnimationResource>()
    private val walk = if (pet == Pet.HORSE) "walk_loop" else "Walk"
    private val idle = if (pet == Pet.HORSE) "idle_loop" else "Idle"
    private var active: String? = null
    private var playback: AnimationPlaybackController? = null
    private var restingSeconds = 0f
    private var nextLife = 6f
    private var reactionRemaining = 0f

    fun reset() {
        playback?.stop()
        playback = null
        active = null
        restingSeconds = 0f
        reactionRemaining = 0f
        nextLife = 6f
    }

    fun release() {
        loops.values.forEach { it.close() }
        loops.clear()
    }

    private fun play(name: String, fade: Float, loop: Boolean) {
        val clip = clips.getValue(name)
        val resource = if (loop) loops.getOrPut(name) { clip.repeat(SpatialAnimation.INFINITE) } else clip
        val transition = AnimationPlayConfig(
            transitionDuration = if (active == null) 0f else fade,
            transitionMode = AnimationTransitionMode.CROSSFADE,
        )
        playback = skeleton.playAnimation(resource, transition)
        active = name
    }

    private fun loop(name: String, rate: Float, fade: Float = .19f) {
        val current = playback
        if (active != name || current == null || current.isComplete() || current.isStopped()) {
            play(name, fade, loop = true)
        }
        playback?.setSpeed(rate)
    }

    fun prepareWalk() {
        if (active == null) loop(walk, .001f)
    }

    fun holdIdlePose() {
        if (active == null) play(idle, 0f, loop = true)
        playback?.pause()
    }

    fun resumeIdlePose() {
        playback?.resume()
    }

    /** Relative to the animal's authored walking speed, independent of its scale on screen. */
    fun move(walkRate: Float, canter: Boolean = false) {
        restingSeconds = 0f
        reactionRemaining = 0f
        val trotSpeed = pet.trotMetersPerSecond
        val shouldTrot = trotSpeed != null && "Trot" in clips &&
            useTrot(walkRate, active == "Trot")
        when {
            canter -> loop("canter_loop", walkRate, .14f)
            shouldTrot -> loop("Trot", walkRate * pet.gaitMetersPerSecond / requireNotNull(trotSpeed), .15f)
            else -> loop(walk, walkRate, .15f)
        }
    }

    fun arrive() = react("z_arrival", .5f, .11f)

    fun touch() = react("Touch", 1.8f, .19f)

    fun look(left: Boolean) {
        if (reactionRemaining <= 0f || active == "Life") {
            react(if (left) "LookLeft" else "LookRight", 1.6f, .2f)
        }
    }

    private fun react(name: String, seconds: Float, fade: Float) {
        if (name !in clips) return
        play(name, fade, loop = false)
        restingSeconds = 0f
        reactionRemaining = seconds
    }

    fun rest(elapsed: Float, showcase: Boolean = false) {
        if (reactionRemaining > 0f) {
            reactionRemaining -= elapsed
            if (reactionRemaining > 0f) return
        }
        restingSeconds += elapsed
        if (restingSeconds >= nextLife && "Life" in clips) {
            nextLife = 8f + kotlin.random.Random.nextFloat() * 5f
            val seconds = if (pet == Pet.CAT || pet == Pet.DOG) 3.6f else 3.2f
            react("Life", seconds, .36f)
        } else {
            loop(if (showcase && "Showcase" in clips) "Showcase" else idle, 1f, .27f)
        }
    }
}

// Separate thresholds prevent repeated crossfades when speed fluctuates mid-turn.
internal fun useTrot(walkRate: Float, trotting: Boolean) = walkRate > if (trotting) 1.16f else 1.42f
