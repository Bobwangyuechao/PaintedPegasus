package com.example.workmate.content

import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val AIR_STAGE_ID = "InkPediaAirDrawing"

internal class AirLine(val color: Int, val width: Float) {
    val points = mutableListOf<Vector3>()
}

internal class AirDrawing {
    var active by mutableStateOf(false)
    var tracking by mutableStateOf(false)
    var armed by mutableStateOf(false)
    var version by mutableIntStateOf(0)
        private set
    val lines = mutableListOf<AirLine>()
    private var current: AirLine? = null
    var count by mutableIntStateOf(0)
        private set
    var depth by mutableFloatStateOf(1.15f)

    fun end() {
        if (current?.points?.size == 1) undo()
        current = null
    }

    fun undo() {
        current = null
        if (lines.isEmpty()) return
        count -= lines.removeAt(lines.lastIndex).points.size
        version++
    }

    fun clear() {
        lines.clear()
        count = 0
        current = null
        version++
    }

    fun add(p: Vector3, session: WorkMateSession) {
        if (count >= 4096 || !p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return
        val last = current?.points?.lastOrNull()
        if (last != null) {
            val distance = distanceSquared(last, p)
            if (distance < .004f * .004f) return
            if (distance > .16f * .16f) end()
        }
        val line = current ?: AirLine(session.brushColor, session.brushSize).also {
            lines.add(it)
            current = it
        }
        line.points.add(p)
        count++
        version++
    }

    // Fit the front elevation to the album page, preserving the aspect ratio and pen lifts.
    fun projection(): List<PaintStroke> {
        val points = lines.flatMap { it.points }
        if (points.isEmpty()) return emptyList()
        val left = points.minOf { it.x }
        val right = points.maxOf { it.x }
        val top = points.maxOf { it.y }
        val bottom = points.minOf { it.y }
        val span = maxOf(.04f, right - left, (top - bottom) * 1.55f)
        fun project(p: Vector3) = (.5f + (p.x - (left + right) / 2) * .84f / span) to
            (.5f - (p.y - (top + bottom) / 2) * 1.55f * .84f / span)
        return lines.flatMap { line ->
            line.points.zipWithNext { a, b -> PaintStroke(listOf(project(a), project(b)), line.color, line.width) }
        }
    }
}

private fun distanceSquared(a: Vector3, b: Vector3): Float {
    val x = a.x - b.x
    val y = a.y - b.y
    val z = a.z - b.z
    return x*x + y*y + z*z
}

@Composable
internal fun AirControls(session: WorkMateSession) {
    val air = session.air
    val activity = LocalContext.current.hostActivity()
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun exit(summon: Boolean) {
        if (closing) return
        air.armed = false
        air.end()
        val result = if (summon) air.projection() else emptyList()
        closing = true
        scope.launch {
            navigator.closeStage()
            air.active = false
            if (result.isNotEmpty()) {
                session.summonAir(result)
                air.clear()
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("空间绘画 · " + session.pet.archiveName)
            Spacer(Modifier.weight(1f))
            if (!air.tracking) {
                Button(onClick = {
                    activity?.let { ActivityCompat.requestPermissions(it, arrayOf(HAND_TRACKING_PERMISSION), 613) }
                }) { Text("启用手势") }
            } else {
                ToggleButton(checked = air.armed, onCheckedChange = { air.end(); air.armed = it }) {
                    Text(if (air.armed) "暂停手绘" else "开启手绘")
                }
            }
            Button(onClick = { exit(false) }) { Text("返回画布") }
        }
        Text(when {
            air.count >= 4096 -> "已达笔迹上限，可撤销或完成召唤"
            air.armed -> "右手拇指与食指捏合起笔，松开停笔。先松手，再操作按钮。"
            else -> "拖动画区自由画线，切换远近分层作画。也可开启手绘，直接在空中落笔。"
        })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BRUSH_COLORS.forEach { brush ->
                ToggleButton(checked = session.brushColor == brush.argb, onCheckedChange = {
                    air.end()
                    session.chooseBrushColor(brush.argb)
                }) {
                    Canvas(Modifier.size(22.dp)) { drawCircle(Color(brush.argb)) }
                    Text(brush.name)
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().weight(1f).background(paperColor.copy(alpha = if (air.armed) .32f else .92f), RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp)).pointerInput(air.armed) {
                if (air.armed) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun point(p: Offset) = Vector3((p.x / size.width - .5f) * .9f,
                        1.35f + (.5f - p.y / size.height) * .50f, -air.depth)
                    air.add(point(down.position), session)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        air.add(point(change.position), session)
                        change.consume()
                    }
                    air.end()
                }
            }) {
            air.version
            if (air.armed) {
                air.projection().forEach { drawStroke(it, size.width, size.height) }
            } else {
                fun screen(p: Vector3) = Offset((.5f + p.x / .9f) * size.width, (.5f - (p.y - 1.35f) / .50f) * size.height)
                air.lines.forEach { line ->
                    line.points.zipWithNext { a, b ->
                        drawLine(Color(line.color), screen(a), screen(b), line.width, StrokeCap.Round,
                            alpha = if (a.z == -air.depth) 1f else .35f)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("近" to .85f, "中" to 1.15f, "远" to 1.45f).forEach { (name, distance) ->
                ToggleButton(checked = air.depth == distance, enabled = !air.armed,
                    onCheckedChange = { air.depth = distance }) { Text(name) }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = air::undo, enabled = air.count > 0) { Text("撤销") }
            Button(onClick = air::clear, enabled = air.count > 0) { Text("清空") }
            Button(onClick = { exit(true) }, enabled = air.count >= 2 && !closing) { Text("完成并召唤" + session.pet.archiveName) }
        }
    }
}

@Composable
internal fun AirStage(session: WorkMateSession) {
    val air = session.air
    val context = LocalContext.current
    var renderer by remember { mutableStateOf<AirRenderer?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            air.armed = false
            air.tracking = false
            air.end()
            air.active = false
            renderer?.close()
        }
    }
    LaunchedEffect(renderer) {
        val scene = renderer ?: return@LaunchedEffect
        var rendered = -1
        while (true) {
            withFrameNanos { }
            if (rendered != air.version) {
                scene.update(air.lines)
                rendered = air.version
            }
        }
    }
    LaunchedEffect(Unit) {
        while (ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            delay(350)
        }
        val provider = HandTrackingProvider()
        if (runCatching { provider.start() }.isFailure) return@LaunchedEffect
        try {
            var pinching = false
            var previous = provider.latestData
            var lastFrame = 0L
            while (true) {
                val now = withFrameNanos { it }
                val sample = provider.latestData
                if (now - lastFrame > 180_000_000L || !air.armed) {
                    if (pinching) air.end()
                    pinching = false
                }
                if (sample == null || sample === previous) continue
                previous = sample
                lastFrame = now
                air.tracking = true
                if (!air.armed) continue
                val index = sample.right?.joint(Index.INDEX_TIP)?.position
                val thumb = sample.right?.joint(Index.THUMB_TIP)?.position
                val limit = if (pinching) .036f else .022f
                if (index == null || thumb == null || distanceSquared(index, thumb) > limit * limit) {
                    if (pinching) air.end()
                    pinching = false
                    continue
                }
                pinching = true
                air.add(Vector3((index.x + thumb.x) / 2, (index.y + thumb.y) / 2,
                    (index.z + thumb.z) / 2), session)
            }
        } finally {
            provider.stop()
        }
    }
    SpatialView(modifier = Modifier.fillMaxSize(), initial = { content, _ ->
        val scene = AirRenderer()
        content.addEntity(scene.root)
        renderer = scene
    })
}

/** Rebuild only the last short section as the tip moves. Completed sections stay in world space. */
private class AirRenderer {
    val root = Entity()
    private class Section(val line: AirLine, var end: Int, val entity: ModelEntity)
    private val sections = mutableListOf<Section>()

    fun update(lines: List<AirLine>) {
        var slot = 0
        for (line in lines) {
            for (start in 0 until line.points.lastIndex step 48) {
                val end = minOf(start + 48, line.points.lastIndex)
                val old = sections.getOrNull(slot)
                if (old?.line !== line) {
                    discardFrom(slot)
                    // The SDK releases an entity's material when its last owner is destroyed.
                    val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                        setCullingMode(MaterialCullingMode.NONE)
                        setBaseColor(Color4(((line.color ushr 16) and 255) / 255f,
                            ((line.color ushr 8) and 255) / 255f, (line.color and 255) / 255f, 1f))
                    }
                    val mesh = ribbon(line, start, end)
                    val entity = ModelEntity(mesh, material)
                    root.addChild(entity)
                    sections.add(Section(line, end, entity))
                } else if (old.end != end) {
                    val model = requireNotNull(old.entity.components[ModelComponent::class.java])
                    model.mesh = ribbon(line, start, end)
                    old.end = end
                }
                slot++
            }
        }
        discardFrom(slot)
    }

    private fun ribbon(line: AirLine, start: Int, end: Int): MeshResource {
        val vertices = mutableListOf<Vector3>()
        val indices = mutableListOf<Int>()
        val radius = line.width * .00048f
        // Crossed strips keep the brush visible from above and from either side.
        val axes = listOf(Vector3(radius, 0f, 0f), Vector3(0f, radius, 0f), Vector3(0f, 0f, radius))
        for (i in start..end) {
            val p = root.convertPositionFrom(line.points[i], null)
            for (axis in axes) {
                val n = vertices.size
                vertices.add(Vector3(p.x - axis.x, p.y - axis.y, p.z - axis.z))
                vertices.add(Vector3(p.x + axis.x, p.y + axis.y, p.z + axis.z))
                if (i > start) indices.addAll(listOf(n-6, n-5, n, n, n-5, n+1))
            }
        }
        return MeshResource.createWithMeshModel(MeshModel(vertices, indices), name = "air-ink")
    }

    private fun discardFrom(slot: Int) {
        while (sections.size > slot) {
            val section = sections.removeAt(sections.lastIndex)
            section.entity.destroy()
        }
    }

    fun close() {
        discardFrom(0)
        root.destroy()
    }
}
