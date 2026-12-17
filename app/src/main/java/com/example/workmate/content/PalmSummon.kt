package com.example.workmate.content

import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.*

internal enum class PalmPhase { OFF, WAITING, FORMING, HELD, JUMP, LANDED }

// Right hand, Y up. The cross product rejects a vertical wave or a palm facing down.
internal fun palmUp(w: Vector3, index: Vector3, little: Vector3): Boolean {
    val ax = index.x-w.x
    val ay = index.y-w.y
    val az = index.z-w.z
    val bx = little.x-w.x
    val by = little.y-w.y
    val bz = little.z-w.z
    val nx = ay*bz-az*by
    val ny = az*bx-ax*bz
    val nz = ax*by-ay*bx
    return ny > .0003f && ny > .55f * sqrt(nx*nx+ny*ny+nz*nz)
}

internal fun HandPose.summoningPalm(): Vector3? {
    val center = openPalm() ?: return null
    return center.takeIf { palmUp(joint(Index.WRIST)?.position ?: return null,
        joint(Index.INDEX_INTERMEDIATE)?.position ?: return null,
        joint(Index.LITTLE_INTERMEDIATE)?.position ?: return null) }
}

internal fun blendPoint(a: Vector3, b: Vector3, t: Float) =
    Vector3(a.x+(b.x-a.x)*t, a.y+(b.y-a.y)*t, a.z+(b.z-a.z)*t)

internal class PalmSummon {
    var phase by mutableStateOf(PalmPhase.OFF)
        private set
    val busy get() = phase != PalmPhase.OFF && phase != PalmPhase.LANDED
    var simulate by mutableStateOf(false)
    var lower by mutableStateOf(false)
    val holdingSimulation get() = simulate && phase == PalmPhase.HELD && !lower
    var tracked by mutableStateOf(false)
    var groundReady by mutableStateOf(false)
    var exploring by mutableStateOf(false)
    var anchor: Vector3? = null
        private set
    var landing: Vector3? = null
        private set
    var time = 0f
        private set
    private var lost = 0f
    private var height = 0f
    private var simulatedOrigin: Vector3? = null
    private var lowering = 0f
    private var lowTime = 0f

    fun begin(enable: Boolean) {
        phase = if (enable) PalmPhase.WAITING else PalmPhase.OFF
        simulate = false
        exploring = false
        groundReady = false
        resetHand()
    }

    private fun resetHand() {
        simulatedOrigin = null
        anchor = null
        landing = null
        tracked = false
        time = 0f
        lost = 0f
        lowTime = 0f
        lowering = 0f
        lower = false
    }

    fun advance(dt: Float, right: Vector3?, demoHand: Vector3, floor: Vector3?) {
        if (!busy) return
        groundReady = floor != null
        if (phase == PalmPhase.JUMP) {
            time += dt
            if (time >= 1.12f) {
                phase = PalmPhase.LANDED
                exploring = true
            }
            return
        }
        if (simulate && lower && phase == PalmPhase.HELD) lowering += dt
        val hand = if (simulate) {
            // Keep the simulated hand fixed even if headset samples drop out.
            val origin = simulatedOrigin ?: demoHand.also { simulatedOrigin = it }
            // At arm's length a full physical drop takes the pet out of the viewport.
            Vector3(origin.x, origin.y - .10f * smoothStep(lowering / .68f), origin.z)
        } else right
        if (hand == null) {
            lost += dt
            lowTime = 0f
            if (lost > .18f) tracked = false
            if (lost > .65f || phase == PalmPhase.WAITING) {
                phase = PalmPhase.WAITING
                resetHand()
            }
            return
        }
        tracked = true
        lost = 0f
        val prev = anchor ?: hand
        anchor = blendPoint(prev, hand, 1f - exp(-dt * 19f))
        time += dt
        when (phase) {
            PalmPhase.WAITING -> if (time >= .38f) {
                phase = PalmPhase.FORMING
                height = hand.y
                time = 0f
            }
            PalmPhase.FORMING -> if (time >= 1.24f) {
                phase = PalmPhase.HELD
                time = 0f
            }
            PalmPhase.HELD -> {
                height = max(height, hand.y)
                val low = floor != null && if (simulate) lower && lowering >= .55f
                    else height-hand.y >= .27f || hand.y - floor.y < .56f
                lowTime = if (low) lowTime + dt else 0f
                if (floor != null && lowTime >= .18f && time >= .55f) {
                    landing = floor
                    time = 0f
                    phase = PalmPhase.JUMP
                }
            }
            else -> Unit
        }
    }
}

internal class PalmSeal(private val root: Entity) {
    private val seal = Entity().also { root.addChild(it); it.enabled = false }
    private val opacity = OpacityControllerComponent(0f)
    init {
        seal.components.set(opacity)
        val gold = UnlitMaterial.create(BlendingMode.ADD).apply {
            setBaseColor(Color4(1f,.59f,.12f,.94f))
        }
        for (r in listOf(.087f, .08f, .057f)) {
            seal.addChild(ModelEntity(MeshResource.createTorus(r, r-.0016f), gold))
        }
        val dash = MeshResource.createBox(Vector3(.002f,.0018f,.011f))
        repeat(32) { i ->
            val angle = i * 11.25f
            val rad = angle * PI / 180
            val mark = ModelEntity(dash, gold)
            seal.addChild(mark)
            mark.components[TransformComponent::class.java]?.apply {
                position = Vector3(.068f*sin(rad).toFloat(), 0f, .068f*cos(rad).toFloat())
                eulerAngles = EulerAngles(yaw = angle)
                if (i % 4 == 0) scaleVector = Vector3(2f,1f,1.6f)
            }
        }
    }

    fun hide() { seal.enabled = false }

    fun draw(at: Vector3, clock: Float, amount: Float) {
        if (amount <= .01f) return hide()
        opacity.opacity = amount
        val scale = amount * (1f + .035f * sin(clock * 5f))
        seal.components[TransformComponent::class.java]?.apply {
            position = root.convertPositionFrom(at, null)
            scaleVector = Vector3(scale, scale, scale)
            eulerAngles = EulerAngles(yaw = clock * 32f)
        }
        if (!seal.enabled) seal.enabled = true
    }
}
