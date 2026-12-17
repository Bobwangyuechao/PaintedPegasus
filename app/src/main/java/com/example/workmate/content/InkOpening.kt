package com.example.workmate.content

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.media.MediaPlayer
import androidx.compose.foundation.Canvas as InkCanvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import com.example.workmate.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import kotlin.math.*
import kotlin.random.Random

@Composable
internal fun InkOpening(guides: Map<Pet, List<Pair<Float, Float>>>, finish: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scroll = remember { InkScroll(guides) }
    val elapsed = remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        val player = runCatching { MediaPlayer.create(context, R.raw.ink_opening) }.getOrNull()
        try {
            val start = withFrameNanos { it }
            runCatching { player?.start() }
            while (elapsed.value < 5f) {
                elapsed.value = withFrameNanos { (it - start) / 1e9f }
            }
            finish()
        } finally {
            player?.release()
        }
    }
    Box(Modifier.fillMaxSize()) {
        InkCanvas(Modifier.fillMaxSize()) {
            scroll.draw(drawContext.canvas.nativeCanvas, size.width, size.height, elapsed.value)
        }
        Button(onClick = finish, modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)) {
            Text("跳过")
        }
    }
}

private const val BLACK_INK = 0xff182e30.toInt()
private const val GOLD = 0xffbe8b42.toInt()
private const val PAPER = 0xfffffcf4.toInt()
private const val CINNABAR = 0xffb64633.toInt()

// Each path is a pen movement, in a 100-unit calligraphy square.
private val lettering = listOf(
    "M16 6 Q27 10 26 16|M5 30 L34 23 Q27 40 3 58|M23 45 L21 93|M25 44 L37 54|M42 25 L45 67|M43 25 L90 19 L87 63|M46 42 L86 37|M46 61 L86 56|M65 4 Q69 38 64 96",
    "M24 4 Q19 17 4 31|M18 17 L46 12|M29 18 L35 28|M64 4 Q61 14 49 27|M59 16 L94 11|M72 17 L81 27|M77 31 Q54 40 22 43|M15 58 L82 47|M7 73 L94 59|M47 40 Q43 64 44 80 C45 94 81 92 89 85 L92 73",
    "M15 15 L78 9 L70 49|M29 28 L23 54 L89 46 Q87 77 75 92 L60 84|M6 73 Q35 67 66 66",
    "M42 3 L55 12|M25 23 L23 91 L47 78|M26 23 L76 16 L74 52|M27 38 L72 32|M26 54 L73 48|M85 55 L64 69|M43 55 Q62 80 96 90"
).map { glyph -> glyph.split('|').map { PathMeasure(PathParser.createPathFromPathData(it), false) } }

private class InkScroll(guides: Map<Pet, List<Pair<Float, Float>>>) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val tip = FloatArray(2)
    private val segment = Path()
    private val animals = guides.mapValues { (_, points) ->
        Path().apply {
            points.forEachIndexed { i, (x,y) ->
                if (i == 0) moveTo(x,y) else lineTo(x,y)
            }
            close()
        }
    }
    private val mountain = List(3) { layer ->
        val rng = Random(19 + layer)
        Path().apply {
            moveTo(0f,680f)
            for (x in 0..1000 step 4) {
                val slope = abs(x - 500) / 500f
                val ridge = 410 + layer*85 - slope*(146 + 54*sin(x*.031f + layer*5) + 24*sin(x*.09f))
                lineTo(x.toFloat(), ridge + rng.nextFloat()*9)
            }
            lineTo(1000f,680f)
            close()
        }
    }
    private val points = Random(71).let { r -> FloatArray(960) { r.nextFloat() } }
    private fun ink(color: Int, opacity: Float = 1f, width: Float = 0f): Paint = paint.apply {
        this.color = color
        alpha = (opacity.coerceIn(0f,1f)*255).toInt()
        style = if (width > 0) Paint.Style.STROKE else Paint.Style.FILL
        strokeWidth = width
    }

    fun draw(c: Canvas, w: Float, h: Float, t: Float) = with(c) {
        fun phase(start: Float, duration: Float) = smoothStep((t-start)/duration)
        val burst = phase(.48f,.48f)
        val open = phase(.61f,.86f)
        val end = phase(4.4f,.6f)
        val fade = 1f - phase(4.38f,.44f)
        val half = 450f*open + 26f*end
        val top = 354f - 278f*phase(.56f,.52f) + 11f*end
        val bottom = 356f + 278f*phase(.56f,.52f) + 26f*end
        save()
        scale(w/1000f,h/720f)
        if (t > .61f) {
            save()
            clipRect(500-half,top,500+half,bottom)
            drawRoundRect(500-half,top,500+half,bottom,24*end,24*end,ink(PAPER))
            if (fade > 0f) {
                drawCircle(738f,232f,65f,ink(CINNABAR,.73f*phase(1f,.6f)*fade))
                mountain.forEachIndexed { i, path ->
                    drawPath(path,ink(BLACK_INK,(.07f+.043f*i)*fade))
                }
                for (i in points.indices step 3) {
                    val x = points[i]*1000
                    val y = points[i+1]*720
                    drawLine(x,y,x+points[i+2]*14,y-1,ink(GOLD,.21f*fade,1.1f))
                }
                for (y in listOf(top+13,bottom-13)) drawLine(0f,y,1000f,y,ink(GOLD,.7f*fade,1.6f))
                Pet.values().forEachIndexed { i, pet ->
                    val show = phase(2.7f+i*.24f,.68f)
                    save()
                    translate(112f+i*199f,413f+(1-show)*52f)
                    scale(173f,132f)
                    drawPath(animals.getValue(pet),ink(BLACK_INK,show*fade*.92f))
                    restore()
                }
                drawTitle(this,t,fade)
                val stamp = phase(3.83f,.19f)
                drawRoundRect(784f,323f,832f,371f,6f,6f,ink(CINNABAR,stamp*fade))
                drawText("印",789f,361f,ink(PAPER,stamp*fade).apply { textSize=38f })
            }
            if (end > 0f) {
                save()
                translate(24f,87f)
                scale(952f,573f)
                drawPath(animals.getValue(Pet.HORSE),ink(0xff8067aa.toInt(),end*.4f,.0016f))
                restore()
            }
            restore()
            for (x in listOf(500-half,500+half)) {
                drawRoundRect(x-11,top-14,x+11,bottom+14,9f,9f,ink(BLACK_INK,fade))
                drawRoundRect(x-8,top,x+8,bottom,6f,6f,ink(GOLD,fade))
                drawLine(x-3,top,x-3,bottom,ink(PAPER,fade*.66f,3f))
            }
        }
        if (t < 1.38f) {
            val opacity = 1f-phase(.65f,.7f)
            val y = 350f-46f*sin(phase(0f,.53f)*PI.toFloat())
            drawCircle(500f,y,27f+60*burst,ink(BLACK_INK,opacity))
            drawCircle(492f,y-9f,6f,ink(PAPER,.8f*(1-burst)))
            drawCircle(500f,y,37f+burst*198,ink(GOLD,opacity,2f))
            for (i in 0 until 168 step 3) {
                val a = points[i]*6.283f
                val r = burst*(75f+points[i+1]*342)
                drawCircle(500+cos(a)*r,350+sin(a)*r*.68f,points[i+2]*10+1,ink(BLACK_INK,opacity*burst))
            }
        }
        restore()
    }

    private fun drawTitle(c: Canvas, t: Float, fade: Float) = with(c) {
        val clock = (t-1.46f)/.55f
        var x = 247f
        var y = 237f
        lettering.forEachIndexed { i, strokes ->
            val progress = ((clock-i)/.93f).coerceIn(0f,1f)
            if (progress == 0f) return@forEachIndexed
            val left = 212f+i*143
            save()
            translate(left,219f)
            scale(1.36f,1.52f)
            val total = strokes.sumOf { it.length.toDouble() }.toFloat()
            var remaining = progress*total
            for (stroke in strokes) {
                if (remaining <= 0f) break
                val reach = min(remaining,stroke.length)
                for (k in 0..7) {
                    val from = k*stroke.length/8f
                    if (from >= reach) break
                    segment.rewind()
                    stroke.getSegment(from,min(reach,from+stroke.length/8),segment,true)
                    drawPath(segment,ink(BLACK_INK,fade,3.2f+4.8f*sin((k+.7f)*.39f)))
                }
                stroke.getPosTan(reach,tip,null)
                x = left+tip[0]*1.36f
                y = 219f+tip[1]*1.52f
                remaining -= stroke.length
            }
            restore()
        }
        if (t !in 1.08f..3.98f) return
        val enter = smoothStep((t-1.08f)/.38f)
        val leave = smoothStep((t-3.66f)/.32f)
        save()
        translate(x+490*(1-enter)+260*leave,y-182*(1-enter)-225*leave)
        rotate(33f+4*sin(t*9))
        drawLine(0f,-41f,0f,-201f,ink(BLACK_INK,1f,17f))
        drawLine(0f,-48f,0f,-192f,ink(GOLD,1f,14f))
        drawLine(-3f,-57f,-3f,-187f,ink(0xffffdd85.toInt(),1f,4f))
        drawCircle(0f,-205f,8f,ink(GOLD))
        drawPath(nib,ink(BLACK_INK))
        drawLine(-9f,-48f,9f,-48f,ink(GOLD,1f,5f))
        restore()
    }

    private val nib = PathParser.createPathFromPathData("M0 0 Q-19 -28 -8 -46 L8 -46 Q16 -27 0 0Z")
}
