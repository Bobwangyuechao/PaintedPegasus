package com.example.workmate.content

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.workmate.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay

const val HORSE_FILM_WINDOW_ID = "MagicHorseFilm"

@Composable
fun HorseFilmWindow(pet: Pet) {
    val resource = when (pet) {
        Pet.HORSE -> R.raw.horse_intro
        Pet.DOG -> R.raw.dog_intro
        Pet.DRAGON -> R.raw.dragon_intro
        Pet.CAT -> R.raw.cat_intro
    }
    val navigator = LocalSpatialNavigator.current
    val video = remember(resource) { HorseFilmPlayer(resource) }
    DisposableEffect(video) { onDispose(video::release) }
    LaunchedEffect(video) {
        while (true) {
            video.refreshPosition()
            delay(250)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (pet) {
                    Pet.DOG -> "${pet.archiveName} · 比格犬介绍"
                    Pet.DRAGON -> "${pet.archiveName} · 龙的介绍"
                    Pet.CAT -> "${pet.archiveName} · 虎斑猫介绍"
                    else -> "青霆 · 战马介绍"
                },
                style = PicoTheme.typography.titleMedium,
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = {
                video.release()
                navigator.closeWindowContainer(HORSE_FILM_WINDOW_ID)
            }) { Text("关闭视频") }
        }
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                modifier = Modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)),
                factory = { context -> TextureView(context).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            video.prepare(context, texture)
                        }
                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            video.release()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                } },
            )
            when (video.state) {
                FilmState.LOADING -> Text("正在加载短片")
                FilmState.FAILED -> Text("视频暂时无法播放，请关闭窗口后重试")
                else -> Unit
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = video::togglePlayback, enabled = video.ready) {
                Text(when (video.state) {
                    FilmState.PLAYING -> "暂停"
                    else -> "继续播放"
                })
            }
            if (video.ready) {
                Text("${formatFilmTime(video.position)} / ${formatFilmTime(video.duration)}",
                    color = PicoTheme.colorScheme.labelSecondary)
            }
        }
    }
}

private enum class FilmState { LOADING, PLAYING, PAUSED, FAILED }

private class HorseFilmPlayer(@RawRes private val resource: Int) {
    private var player: MediaPlayer? = null
    private var videoSurface: Surface? = null

    var state by mutableStateOf(FilmState.LOADING)
        private set
    var position by mutableStateOf(0)
        private set
    var duration by mutableStateOf(0)
        private set

    val ready: Boolean
        get() = state == FilmState.PLAYING || state == FilmState.PAUSED

    fun prepare(context: Context, texture: SurfaceTexture) {
        release()
        state = FilmState.LOADING
        position = 0
        duration = 0
        try {
            val next = MediaPlayer()
            player = next
            context.resources.openRawResourceFd(resource).use { asset ->
                next.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
            }
            val surface = Surface(texture)
            videoSurface = surface
            next.setSurface(surface)
            next.isLooping = true
            next.setOnPreparedListener {
                duration = it.duration
                it.start()
                state = FilmState.PLAYING
            }
            next.setOnErrorListener { _, _, _ ->
                release()
                state = FilmState.FAILED
                true
            }
            next.prepareAsync()
        } catch (_: Exception) {
            release()
            state = FilmState.FAILED
        }
    }

    fun togglePlayback() {
        val active = player ?: return
        when (state) {
            FilmState.PLAYING -> {
                active.pause()
                state = FilmState.PAUSED
            }
            FilmState.PAUSED -> {
                active.start()
                state = FilmState.PLAYING
            }
            else -> Unit
        }
    }

    fun refreshPosition() {
        if (state == FilmState.PLAYING) position = player?.currentPosition ?: 0
    }

    fun release() {
        player?.release()
        player = null
        videoSurface?.release()
        videoSurface = null
    }
}

private fun formatFilmTime(millis: Int): String {
    val seconds = millis / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
