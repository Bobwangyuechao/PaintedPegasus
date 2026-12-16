package com.example.workmate.content

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/** A held open hand touches once. Losing a single sensor frame must not re-arm the gesture. */
internal class PalmHold {
    private var since: Long? = null
    private var lastSeen: Long? = null
    private var latched = false

    fun update(inside: Boolean, nowMs: Long): Boolean {
        val gap = lastSeen?.let { nowMs - it }
        if (gap != null && gap > 200L) {
            since = null
            latched = false
        }
        if (!inside) {
            since = null
            return false
        }
        lastSeen = nowMs
        val start = since ?: nowMs.also { since = it }
        if (latched || nowMs - start < 360L) return false
        latched = true
        return true
    }
}

/** Close contact or a reach aligned from the headset through the open palm to the animal. */
internal fun reachesPet(eye: Vector3, palm: Vector3, target: Vector3, radius: Float): Boolean {
    val dx = palm.x - target.x
    val dy = palm.y - target.y
    val dz = palm.z - target.z
    if (dx * dx + dy * dy + dz * dz < radius * radius) return true
    val x = palm.x - eye.x
    val y = palm.y - eye.y
    val z = palm.z - eye.z
    val reach = sqrt(x * x + y * y + z * z)
    if (reach !in .34f..1.05f) return false
    val beyond = -(dx * x + dy * y + dz * z) / reach
    if (beyond <= 0f) return false
    val tolerance = radius + .055f * beyond
    return dx * dx + dy * dy + dz * dz - beyond * beyond < tolerance * tolerance
}

internal class Attention {
    private var watching = 0f
    private var cooldown = 0f

    fun reset() {
        watching = 0f
        cooldown = 0f
    }

    /** After a brief glance the head reacts. The body follows only a sustained look from the side. */
    fun update(hit: Boolean, elapsed: Float): Boolean {
        cooldown = (cooldown - elapsed).coerceAtLeast(0f)
        if (!hit) {
            watching = 0f
            return false
        }
        val firstLook = watching < .32f
        watching += elapsed
        if (firstLook && watching >= .32f && cooldown == 0f) {
            cooldown = 3.2f
            return true
        }
        return false
    }

    fun bodyTurn(delta: Float, elapsed: Float): Float {
        if (watching < .65f || abs(delta) < 12f) return 0f
        val rate = (delta * 1.65f).coerceIn(-72f, 72f)
        return rate * elapsed
    }
}
