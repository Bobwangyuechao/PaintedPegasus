package com.example.workmate.content

import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import androidx.compose.ui.graphics.Color
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

private val emulatorPointer = android.os.Build.HARDWARE == "ranchu"

internal class AirLine(val color: Int, val width: Float, val windowInk: Boolean) {
    val points = mutableListOf<Vector3>()
    val widths = mutableListOf<Float>()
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

    var tip: Vector3? = null
    var lastInk = 0L
    fun age(now: Long) = if (lastInk == 0L) 2f else ((now - lastInk) / 330_000_000f).coerceAtLeast(0f)

    fun end() {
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
        lastInk = 0L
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
            if (armed && distance > .16f * .16f) end()
        }
        val line = current ?: AirLine(session.brushColor, session.brushSize, emulatorPointer && !armed).also {
            lines.add(it)
            current = it
        }
        val now = java.lang.System.nanoTime()
        val previous = line.points.lastOrNull()
        val speed = if (previous == null) 0f else kotlin.math.sqrt(distanceSquared(previous, p)) /
            ((now - lastInk) / 1e9f).coerceAtLeast(.004f)
        line.widths.add(if (previous == null) line.width else brushWidth(line.width, line.widths.last(), speed))
        // Smooth only the interior sample, never the live nib or either endpoint.
        val i = line.points.lastIndex
        if (i > 0 && (line.windowInk || i % 48 != 0)) {
            val a = line.points[i-1]
            val b = line.points[i]
            if (distanceSquared(a, b) < .025f * .025f && distanceSquared(b, p) < .025f * .025f) {
                line.points[i] = Vector3((a.x + 4*b.x + p.x)/6, (a.y + 4*b.y + p.y)/6,
                    (a.z + 4*b.z + p.z)/6)
            }
        }
        line.points.add(p)
        lastInk = now
        if (!line.windowInk) tip = p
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
            if (line.points.size == 1) {
                val dot = project(line.points.first())
                return@flatMap listOf(PaintStroke(listOf(dot, dot), line.color, line.width))
            }
            (1 until line.points.size).map { i ->
                PaintStroke(listOf(project(line.points[i-1]), project(line.points[i])), line.color, line.widths[i])
            }
        }
    }
}

private fun distanceSquared(a: Vector3, b: Vector3): Float {
    val x = a.x - b.x
    val y = a.y - b.y
    val z = a.z - b.z
    return x*x + y*y + z*z
}

// The emulator provides window-local mouse positions. Keep input and ink in
// that same transparent layer so moving the camera cannot shift the nib.
@Composable
private fun EmulatorInk(session: WorkMateSession) {
    val air = session.air
    val depth = air.depth
    var cursor by remember(air.armed) { mutableStateOf<Offset?>(null) }
    var pressed by remember { mutableStateOf(false) }
    var hovering by remember { mutableStateOf(false) }
    var burst by remember(air.armed) { mutableStateOf<Offset?>(null) }
    var age by remember { mutableFloatStateOf(2f) }
    LaunchedEffect(air.version) {
        if (air.armed || air.count == 0) { burst = null; return@LaunchedEffect }
        do { age = withFrameNanos { air.age(it) } } while (age < 1f)
    }
    val hover = Modifier.pointerInput(air.armed) {
        if (air.armed) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val pointer = event.changes.firstOrNull()
                val pos = pointer?.position
                hovering = pointer != null && !pointer.pressed && !pointer.previousPressed &&
                    (event.type == androidx.compose.ui.input.pointer.PointerEventType.Move ||
                        event.type == androidx.compose.ui.input.pointer.PointerEventType.Enter)
                cursor = if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Exit ||
                    pos == null || pos.y > size.height - 158.dp.toPx()) null else pos
            }
        }
    }
    val input = if (air.armed) Modifier else Modifier.pointerInput(depth) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            pressed = true
            fun record(p: Offset) {
                burst = p
                cursor = p
                air.add(Vector3((p.x - size.width / 2f) / size.width,
                    1.43f + (size.height / 2f - p.y) / size.width, -depth), session)
            }
            down.consume()
            record(down.position)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    record(change.position)
                    change.consume()
                    if (!change.pressed) break
                }
            } finally {
                pressed = false
                air.end()
            }
        }
    }
    Canvas(Modifier.fillMaxSize().then(hover).then(input)) {
        if (air.version == 0) return@Canvas
        fun screen(p: Vector3) = Offset(center.x + p.x * size.width,
            center.y + (1.43f - p.y) * size.width)
        for (line in air.lines.filter { it.windowInk }.sortedBy { it.points.first().z }) {
            val color = Color(line.color)
            val width = line.width * 1.15f / -line.points.first().z
            var last = screen(line.points.first())
            drawCircle(color, width / 2f, last)
            for (i in 1 until line.points.size) {
                val next = screen(line.points[i])
                drawLine(color, last, next, line.widths[i] * width / line.width, androidx.compose.ui.graphics.StrokeCap.Round)
                last = next
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        if (!air.armed) {
            val ink = Color(session.brushColor)
            burst?.let { if (age < 1f) drawCircle(ink.copy(alpha = .15f*(1-age)), (5+12*age).dp.toPx(), it) }
            val opacity = if (pressed || hovering) 1f else if (burst == null) 0f
                else 1f - smoothStep((age - .38f) / .62f)
            if (opacity > 0f) cursor?.let { paintNib(it, ink, pressed, if (burst == it) age else 2f, opacity) }
        }
    }
}

// The transparent window receives emulator mouse events before the mixed Stage.
@Composable
private fun AirPointerInput(session: WorkMateSession) {
    val air = session.air
    val depth = air.depth
    val head = remember { HMDTrackingProvider() }
    DisposableEffect(head) {
        val started = runCatching { head.start() }.isSuccess
        onDispose { if (started) head.stop() }
    }
    var windowPoint by remember { mutableStateOf<((Offset) -> Vector3)?>(null) }
    SpatialView(modifier = Modifier.fillMaxSize(), initial = { content, _ ->
        val anchor = Entity()
        content.addEntity(anchor)
        windowPoint = { p ->
            val local = content.convertPosition(Vector3(p.x, p.y, 0f), ViewCoordinateSpace.Local, anchor)
            anchor.convertPositionTo(local, null)
        }
    })
    Spacer(Modifier.fillMaxSize().pointerInput(depth) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val eye = head.latestData?.hmdPose?.position
            val convert = windowPoint
            fun point(p: Offset): Vector3 {
                if (eye != null && convert != null) {
                    val hit = convert(p)
                    val t = (-depth - eye.z) / (hit.z - eye.z)
                    if (t in .05f..10f) {
                        return Vector3(eye.x + (hit.x - eye.x) * t, eye.y + (hit.y - eye.y) * t, -depth)
                    }
                }
                // Tracking can be unavailable during startup. Use the full window center.
                return Vector3((p.x - size.width / 2f) * depth / size.width,
                    1.43f + (size.height / 2f - p.y) * depth / size.width, -depth)
            }
            down.consume()
            air.add(point(down.position), session)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    air.add(point(change.position), session)
                    change.consume()
                }
            } finally {
                air.end()
            }
        }
    })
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        if (emulatorPointer) EmulatorInk(session)
        else if (!air.armed) AirPointerInput(session)
        Column(
            Modifier.padding(bottom = 12.dp).clip(RoundedCornerShape(26.dp))
                .backgroundMaterial(enable = true, style = Material.Regular).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    air.count >= 4096 -> "笔迹已满，撤销或完成召唤"
                    air.armed -> "右手捏合落笔，松开停笔"
                    else -> "在上方空间拖动落笔"
                })
                Spacer(Modifier.width(6.dp))
                BRUSH_COLORS.forEach { brush ->
                    ToggleButton(checked = session.brushColor == brush.argb, onCheckedChange = {
                        air.end()
                        session.chooseBrushColor(brush.argb)
                    }, modifier = Modifier.size(44.dp).semantics { contentDescription = brush.name }) {
                        Canvas(Modifier.size(18.dp)) { drawCircle(Color(brush.argb)) }
                    }
                }
                if (!air.tracking) {
                    Button(onClick = {
                        activity?.let { ActivityCompat.requestPermissions(it, arrayOf(HAND_TRACKING_PERMISSION), 613) }
                    }) { Text("启用手势") }
                } else {
                    ToggleButton(checked = air.armed, onCheckedChange = { air.end(); air.armed = it }) {
                        Text(if (air.armed) "暂停手绘" else "开启手绘")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!air.armed) {
                    listOf("近" to .85f, "中" to 1.15f, "远" to 1.45f).forEach { (name, distance) ->
                        ToggleButton(checked = air.depth == distance, onCheckedChange = { air.depth = distance }) { Text(name) }
                    }
                }
                Button(onClick = air::undo, enabled = air.count > 0) { Text("撤销") }
                Button(onClick = air::clear, enabled = air.count > 0) { Text("清空") }
                Button(onClick = { exit(false) }) { Text("返回画布") }
                Button(onClick = { exit(true) }, enabled = air.count >= 2 && !closing) { Text("召唤" + session.pet.archiveName) }
            }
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
            air.tip = null
            air.armed = false
            air.tracking = false
            air.end()
            air.active = false
            renderer?.close()
        }
    }
    LaunchedEffect(renderer) {
        val scene = renderer ?: return@LaunchedEffect
        val sound = BrushSound()
        try {
            var rendered = -1
            while (true) {
                val age = withFrameNanos { air.age(it) }
                sound.update(age)
                scene.brush.update(if (air.armed || !emulatorPointer && age < 1f) air.tip else null,
                    session.brushColor, age)
                if (rendered != air.version) {
                    scene.update(air.lines.filterNot { it.windowInk })
                    rendered = air.version
                }
            }
        } finally {
            sound.close()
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
                    if (air.armed) air.tip = null
                    pinching = false
                }
                if (sample == null || sample === previous) continue
                previous = sample
                lastFrame = now
                air.tracking = true
                if (!air.armed) continue
                val index = sample.right?.joint(Index.INDEX_TIP)?.position
                val thumb = sample.right?.joint(Index.THUMB_TIP)?.position
                air.tip = index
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
    val brush = SpatialBrush(root)
    private class Section(val line: AirLine, var end: Int, val entity: ModelEntity)
    private val sections = mutableListOf<Section>()

    fun update(lines: List<AirLine>) {
        var slot = 0
        for (line in lines) {
            for (start in 0 until line.points.lastIndex.coerceAtLeast(1) step 48) {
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
        if (start == end) {
            val center = line.points[start]
            for (i in 0 until 12) {
                val angle = i * Math.PI / 6
                vertices.add(root.convertPositionFrom(Vector3(
                    center.x + radius * kotlin.math.cos(angle).toFloat(),
                    center.y + radius * kotlin.math.sin(angle).toFloat(), center.z,
                ), null))
                if (i >= 2) indices.addAll(listOf(0, i - 1, i))
            }
            return MeshResource.createWithMeshModel(MeshModel(vertices, indices), name = "ink-dot")
        }
        // Crossed strips keep the brush visible from above and from either side.
        for (i in start..end) {
            val r = line.widths[i] * .00048f
            val axes = listOf(Vector3(r, 0f, 0f), Vector3(0f, r, 0f), Vector3(0f, 0f, r))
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
