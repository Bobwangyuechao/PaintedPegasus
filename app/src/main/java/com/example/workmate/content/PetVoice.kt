package com.example.workmate.content

import com.pico.spatial.core.ecs.Entity

// Calls and footsteps use separate spatial emitters so changing one gain never
// replaces the other emitter's ObjectAudioComponent.
internal class PetVoice private constructor(
    private val call: HoofAudio?,
    private val touch: HoofAudio?,
) {
    private var lastCall = -10f
    private var lastTouch = -10f
    private var playing: HoofAudio? = null
    private var endsAt = 0f

    fun greet(seconds: Float = 0f) {
        if (seconds - lastCall < 6f || seconds - lastTouch < 2f) return
        lastCall = seconds
        play(call, seconds)
    }

    fun respond(seconds: Float) {
        if (seconds - lastTouch < 2.5f) return
        lastTouch = seconds
        play(touch ?: call, seconds)
    }

    private fun play(sound: HoofAudio?, seconds: Float) {
        stop()
        playing = sound
        sound?.start(loop = false)
        endsAt = seconds + 2f
    }

    fun update(seconds: Float) {
        if (playing != null && seconds >= endsAt) stop()
    }

    fun stop() {
        playing?.stop()
        playing = null
    }

    fun reset() {
        stop()
        lastCall = -10f
        lastTouch = -10f
    }

    fun close() {
        call?.close()
        touch?.close()
        playing = null
    }

    companion object {
        suspend fun load(parent: Entity, pet: Pet, interactive: Boolean): PetVoice {
            suspend fun clip(action: String, gain: Float): HoofAudio? {
                val emitter = Entity()
                parent.addChild(emitter)
                return HoofAudio.loadFile(emitter, "${pet.name.lowercase()}-$action.wav", gain)
            }
            val call = clip("call", if (pet == Pet.DRAGON) .68f else .55f)
            return PetVoice(call, if (interactive) clip("touch", .56f) else null)
        }
    }
}
