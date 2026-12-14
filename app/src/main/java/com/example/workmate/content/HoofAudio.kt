package com.example.workmate.content

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.ecs.resource.ResourceLoadingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class HoofAudio private constructor(
    private val emitter: Entity,
    private val sound: AudioResource,
) {
    private var player: AudioPlayerController? = null

    fun start(rate: Float = 1f, loop: Boolean = true) {
        if (player != null) return
        val controller = emitter.prepareAudio(sound)
        controller.setLoop(loop)
        controller.setPlaybackSpeed(rate)
        if (controller.play()) {
            player = controller
            Log.i("HoofAudio", "Playing ${sound.getName()}")
        } else {
            controller.close()
            Log.w("HoofAudio", "Playback failed for ${sound.getName()}")
        }
    }

    fun stop() {
        player?.let {
            it.stop()
            it.close()
        }
        player = null
    }

    fun close() {
        stop()
        sound.close()
    }

    companion object {
        suspend fun load(emitter: Entity, pet: Pet, gait: String): HoofAudio? {
            val file = if (pet == Pet.HORSE) "hoof-$gait.mp3" else "${pet.name.lowercase()}-$gait.wav"
            return loadFile(emitter, file, if (gait == "walk") 1f else .75f)
        }

        suspend fun loadFile(emitter: Entity, file: String, volume: Float): HoofAudio? {
            val sound = try {
                withContext(Dispatchers.IO) { AudioResource.load(file, "asset://audio/$file") }
            } catch (error: ResourceLoadingException) {
                Log.w("HoofAudio", "Unable to load $file", error)
                return null
            }
            emitter.components.set(ObjectAudioComponent().apply {
                this.volume = volume
                if (file.startsWith("hoof-walk") || file.endsWith("-walk.wav")) soundRadiusLevel = 1.5f
            })
            return HoofAudio(emitter, sound)
        }
    }
}
