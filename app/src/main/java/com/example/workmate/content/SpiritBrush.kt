package com.example.workmate.content

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.*
import kotlin.random.Random

internal fun brushWidth(base: Float, previous: Float, speed: Float): Float {
    val target = base * (1.32f - .77f * (speed / .85f).coerceIn(0f, 1f))
    return (previous + .42f * (target - previous)).coerceIn(2f, 24f)
}

private val gold = Color(0xFFFFCA65)
private val lacquer = Color(0xFF123D3A)

internal fun DrawScope.paintNib(
    p: Offset, ink: Color, down: Boolean, age: Float, opacity: Float, fitPaper: Boolean = false,
) {
    fun Color.fade() = copy(alpha = alpha * opacity)
    val angle = if (down) 39f else 33f
    val u = if (fitPaper) minOf(1.dp.toPx(), p.y / 110f, (size.width - p.x) / 84f)
        .coerceAtLeast(.45.dp.toPx()) else 1.dp.toPx()
    translate(p.x, p.y) {
        if (age in 0f..1f) {
            drawCircle(ink.copy(alpha = .22f * (1-age)), (5 + age * 14) * u, Offset.Zero)
            repeat(9) { i ->
                val theta = i * 2.4f
                val r = u * (6 + age * (14 + i * 2))
                val q = Offset(cos(theta)*r, sin(theta)*r - age*16*u)
                drawCircle(gold.copy(alpha = 1-age), (1.4f + i%3) * u, q)
            }
        }
        drawCircle(Color.White.fade(), 7*u, Offset.Zero, style = Stroke(2.4f*u))
        drawCircle(ink.fade(), 7*u, Offset.Zero, style = Stroke(1.4f*u))
        drawCircle(ink.fade(), 2*u, Offset.Zero)
        rotate(angle, Offset.Zero) {
            val tip = Path().apply {
                moveTo(0f, 0f)
                cubicTo(-2*u, -10*u, -12*u, -18*u, -6*u, -31*u)
                lineTo(6*u, -31*u)
                cubicTo(11*u, -17*u, 3*u, -12*u, 0f, 0f)
            }
            drawPath(tip, Brush.verticalGradient(listOf(Color(0xFFFFF4D2).fade(), ink.fade(), ink.fade()), -31*u, 0f))
            fun band(a: Float, b: Float, w: Float, c: Color) =
                drawLine(c.fade(), Offset(0f,-a*u), Offset(0f,-b*u), w*u, StrokeCap.Butt)
            band(30f, 118f, 12f, lacquer)
            drawLine(Color(0xFF589989).fade(), Offset(-3*u,-40*u), Offset(-3*u,-108*u), 2*u)
            band(29f, 36f, 14f, gold)
            band(39f, 41f, 12f, gold)
            band(105f, 107f, 12f, gold)
            band(112f, 119f, 13f, gold)
            drawCircle(Color(0xFFB84A32).fade(), 4*u, Offset(0f,-123*u))
        }
    }
}

// Lathed brush with the origin at the very end of the bristles. Dimensions in metres.
internal class SpatialBrush(parent: Entity) {
    private val body = Entity().also { parent.addChild(it); it.enabled = false }
    private val nib = part(0x242321, 0f to .0003f, .018f to .006f, .028f to .0065f)
    private var color: Int? = null
    private val motes: List<ModelEntity>
    private val anchor = parent

    init {
        part(0xffedc5, .028f to .0065f, .037f to .0055f)
        part(0x164942, .037f to .0055f, .155f to .0045f)
        part(0xffc45a, .036f to .006f, .045f to .006f)
        part(0xffc45a, .048f to .0057f, .05f to .0057f)
        part(0xffc45a, .148f to .005f, .156f to .005f, .16f to 0f)
        val mesh = MeshResource.createBox(Vector3(.0018f,.0018f,.0018f))
        val material = UnlitMaterial.create(BlendingMode.ADD).apply { tint(0xffc45a) }
        motes = List(8) { ModelEntity(mesh, material).also { body.addChild(it) } }
    }

    private fun UnlitMaterial.tint(c: Int) = setBaseColor(Color4(
        ((c shr 16) and 255)/255f, ((c shr 8) and 255)/255f, (c and 255)/255f, 1f))

    private fun part(c: Int, vararg rings: Pair<Float, Float>): UnlitMaterial {
        val vertices = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        for ((h,r) in rings) {
            val start = vertices.size
            repeat(12) { i ->
                val angle = i * PI / 6
                val x = cos(angle).toFloat() * r
                vertices.add(Vector3(.6f*h + .8f*x, .8f*h - .6f*x, sin(angle).toFloat()*r))
                if (start > 0) {
                    val a = start + i
                    val b = start + (i+1)%12
                    indices.addAll(listOf(a-12, b-12, a, a, b-12, b))
                }
            }
        }
        val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setCullingMode(MaterialCullingMode.NONE)
            tint(c)
        }
        body.addChild(ModelEntity(MeshResource.createWithMeshModel(MeshModel(vertices, indices), name="brush"), material))
        return material
    }

    fun update(point: Vector3?, argb: Int, age: Float) {
        if (point == null) {
            if (body.enabled) body.enabled = false
            return
        }
        body.enabled = true
        if (color != argb) { nib.tint(argb); color = argb }
        body.components[TransformComponent::class.java]?.position = anchor.convertPositionFrom(point, null)
        motes.forEachIndexed { i, mote ->
            mote.enabled = age in 0f..1f
            if (mote.enabled) {
                val r = .006f + age * .022f
                mote.components[TransformComponent::class.java]?.position =
                    Vector3(r*cos(i*2.4f), r*sin(i*2.4f) + age*.018f, .002f)
            }
        }
    }
}

// A short loop of filtered noise, faded by pen movement. No microphone or network.
internal class BrushSound {
    private val track = runCatching {
        val random = Random(41)
        var low = 0f
        var high = 0f
        val samples = ShortArray(22050) {
            val noise = random.nextFloat() - .5f
            low += .085f * (noise - low)
            high += .46f * (noise - high)
            ((high - low) * 8000 * min(1f, min(it, 22049-it)/120f)).toInt().toShort()
        }
        val audio = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).build()).setAudioFormat(AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setSampleRate(22050).build()).setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC).build()
        audio.write(samples, 0, samples.size)
        audio.setLoopPoints(0, samples.size, -1)
        audio.setVolume(0f)
        audio
    }.getOrNull()
    private var gain = 0f
    fun update(age: Float) {
        val audio = track ?: return
        val next = .32f * (1f - age * 2.8f).coerceIn(0f,1f)
        if (next == gain) return
        audio.setVolume(next)
        if (next == 0f) audio.pause() else if (gain == 0f) audio.play()
        gain = next
    }
    fun close() { track?.release() }
}
