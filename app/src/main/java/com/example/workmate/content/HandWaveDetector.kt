package com.example.workmate.content

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPose
import kotlin.math.abs

/** Recognizes three alternating sweeps of a raised, open hand. */
internal class HandWaveDetector {
    private var extreme = 0f
    private var direction = 0
    private var strokes = 0
    private var startedAt = 0L
    private var wrist: Vector3? = null
    private var lateral = 0f

    fun track(position: Vector3?, rightX: Float, rightZ: Float, nowMs: Long): Boolean {
        val previous = wrist
        wrist = position
        if (position == null || previous == null || position.distanceSquared(previous) > .28f * .28f) {
            lateral = 0f
            return update(null, nowMs)
        }
        lateral += (position.x - previous.x) * rightX + (position.z - previous.z) * rightZ
        return update(lateral, nowMs)
    }

    fun update(horizontal: Float?, nowMs: Long): Boolean {
        if (horizontal == null || !horizontal.isFinite()) {
            strokes = 0
            return false
        }
        if (strokes == 0 || nowMs - startedAt > 1_550L) {
            extreme = horizontal
            direction = 0
            strokes = 1
            startedAt = nowMs
            return false
        }
        val delta = horizontal - extreme
        val nextDirection = if (delta > 0f) 1 else -1
        if (nextDirection == direction) {
            extreme = horizontal
        } else if (abs(delta) >= .075f) {
            extreme = horizontal
            direction = nextDirection
            strokes++
        }
        if (strokes < 4) return false
        strokes = 0
        return true
    }
}

private val fingers = listOf(
    Index.INDEX_TIP to Index.INDEX_INTERMEDIATE,
    Index.MIDDLE_TIP to Index.MIDDLE_INTERMEDIATE,
    Index.RING_TIP to Index.RING_INTERMEDIATE,
    Index.LITTLE_TIP to Index.LITTLE_INTERMEDIATE,
)

internal fun HandPose.openPalm(): Vector3? {
    val wrist = joint(Index.WRIST)?.position ?: return null
    val index = joint(Index.INDEX_TIP)?.position ?: return null
    val thumb = joint(Index.THUMB_TIP)?.position ?: return null
    if (index.distanceSquared(thumb) < .032f * .032f) return null
    val extended = fingers.count { (tipIndex, middleIndex) ->
        val tip = joint(tipIndex)?.position ?: return@count false
        val middle = joint(middleIndex)?.position ?: return@count false
        wrist.distanceSquared(tip) > 1.25f * wrist.distanceSquared(middle)
    }
    if (extended < 3) return null
    val finger = joint(Index.MIDDLE_INTERMEDIATE)?.position ?: return wrist
    return Vector3(
        wrist.x + (finger.x - wrist.x) * .48f,
        wrist.y + (finger.y - wrist.y) * .48f,
        wrist.z + (finger.z - wrist.z) * .48f,
    )
}

private fun Vector3.distanceSquared(other: Vector3): Float {
    val dx = x - other.x
    val dy = y - other.y
    val dz = z - other.z
    return dx * dx + dy * dy + dz * dz
}
