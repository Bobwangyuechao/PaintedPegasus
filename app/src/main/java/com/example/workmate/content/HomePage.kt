package com.example.workmate.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.example.workmate.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PET_WINDOW_ID = "MagicHorsePetPicker"
const val BRUSH_WINDOW_ID = "MagicHorseBrushTools"
const val HORSE_WINDOW_ID = "MagicHorseWorkshop"

internal val paperColor = Color(0xFFFFFCF4) // design-style: fixed-figma-color canvas-paper
private val guideInkColor = Color(BRUSH_COLORS.first().argb)
private val nextAnchorColor = Color(0xFFFFB547) // design-style: fixed-figma-color canvas-start-anchor
private val panelShape = RoundedCornerShape(24.dp)

private val horseGuide = densifyGuide(listOf(
    // Flowing tail, rounded croup and the ridge of the mane.
    .12f to .68f, .14f to .61f, .15f to .52f, .17f to .44f, .20f to .38f,
    .25f to .34f, .31f to .33f, .39f to .37f, .49f to .38f, .58f to .35f,
    .63f to .31f, .68f to .25f, .73f to .22f, .77f to .21f,
    // Ears, forehead, muzzle and jaw.
    .78f to .14f, .80f to .16f, .81f to .21f, .83f to .16f, .85f to .23f,
    .86f to .27f, .88f to .31f, .91f to .34f, .92f to .38f, .90f to .41f,
    .86f to .41f, .82f to .37f, .78f to .35f, .76f to .43f, .73f to .51f,
    // Chest, shoulder and front legs.
    .72f to .60f, .72f to .70f, .73f to .80f, .75f to .84f, .74f to .87f,
    .68f to .87f, .66f to .84f, .67f to .77f, .66f to .68f, .65f to .59f,
    .62f to .60f, .61f to .70f, .60f to .76f, .62f to .80f, .61f to .83f,
    .56f to .83f, .55f to .80f, .56f to .72f, .56f to .63f, .55f to .55f,
    // Belly, hocks and hind legs.
    .49f to .57f, .43f to .57f, .38f to .54f, .36f to .62f, .39f to .70f,
    .42f to .77f, .44f to .81f, .43f to .84f, .38f to .84f, .37f to .80f,
    .34f to .73f, .30f to .66f, .29f to .62f, .27f to .67f, .26f to .75f,
    .27f to .81f, .30f to .84f, .29f to .87f, .23f to .87f, .22f to .83f,
    .22f to .74f, .21f to .66f, .23f to .60f, .23f to .53f, .21f to .48f,
    .19f to .51f, .18f to .61f, .15f to .67f,
))

private fun densifyGuide(points: List<Pair<Float, Float>>, subdivisions: Int = 3): List<Pair<Float, Float>> {
    val contour = if (points.firstOrNull() == points.lastOrNull()) points.dropLast(1) else points
    return contour.indices.flatMap { index ->
        val previous = contour[(index - 1 + contour.size) % contour.size]
        val start = contour[index]
        val end = contour[(index + 1) % contour.size]
        val next = contour[(index + 2) % contour.size]
        (0 until subdivisions).map { step ->
            val t = step.toFloat() / subdivisions
            val t2 = t * t
            val t3 = t2 * t
            fun curve(a: Float, b: Float, c: Float, d: Float): Float =
                (0.5f * ((2f * b) + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t2 + (-a + 3f * b - 3f * c + d) * t3)).coerceIn(0f, 1f)
            curve(previous.first, start.first, end.first, next.first) to
                curve(previous.second, start.second, end.second, next.second)
        }
    }
}

private val guides = petContours.mapValues { (_, points) -> densifyGuide(points) } + (Pet.HORSE to horseGuide)

@Composable
fun CanvasWindow(session: WorkMateSession) {
    if (!session.openingFinished) {
        InkOpening(guides) { session.openingFinished = true }
        return
    }
    val pet = session.pet
    val guide = guides.getValue(pet)
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current.applicationContext
    val album = remember(context) { InkAlbum(context.filesDir.resolve("ink-album")) }
    val scope = rememberCoroutineScope()
    var albumPage by remember { mutableStateOf(0) }
    var saveFailed by remember { mutableStateOf(false) }
    var reveal by remember(pet, session.hasPendingSummon) { mutableStateOf(0f) }
    var openingAir by remember { mutableStateOf(false) }
    var airError by remember { mutableStateOf(false) }
    LaunchedEffect(navigator, session.isTransformed, session.hasPendingSummon, session.albumOpen, session.air.active) {
        if (session.air.active) {
            navigator.closeWindowContainer(PET_WINDOW_ID)
            navigator.closeWindowContainer(BRUSH_WINDOW_ID)
            return@LaunchedEffect
        }
        if (session.albumOpen) {
            navigator.closeWindowContainer(PET_WINDOW_ID)
            navigator.closeWindowContainer(BRUSH_WINDOW_ID)
            return@LaunchedEffect
        }
        if (session.hasPendingSummon) {
            val start = withFrameNanos { it }
            while (reveal < 1f) {
                reveal = withFrameNanos { ((it - start) / 1_050_000_000f).coerceIn(0f, 1f) }
            }
            withFrameNanos { }
        }
        if (session.summonCompletedDrawing()) {
            if (!session.isAlbumReplay) {
                val drawing = AlbumDrawing(session.pet, session.strokes)
                scope.launch {
                    saveFailed = try {
                        withContext(Dispatchers.IO) { album.save(drawing) }
                        false
                    } catch (_: IOException) {
                        true
                    }
                }
                navigator.closeWindowContainer(PET_WINDOW_ID)
                navigator.closeWindowContainer(BRUSH_WINDOW_ID)
            }
            navigator.openWindowContainer(HORSE_WINDOW_ID)
        } else if (!session.isTransformed) {
            // Stagger secondary surfaces so the emulator can finish creating each window.
            delay(1_200)
            navigator.openWindowContainer(PET_WINDOW_ID)
            delay(400)
            navigator.openWindowContainer(BRUSH_WINDOW_ID)
        }
    }

    if (session.air.active) {
        AirControls(session)
    } else if (session.albumOpen) {
        InkAlbumWindow(
            album = album,
            pageIndex = albumPage,
            onTurn = { albumPage = it },
            onReplay = session::replayDrawing,
            onClose = session::closeAlbum,
        )
    } else if (!session.isTransformed) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("画布 · ${pet.archiveName}", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text("从轮廓任意一点起笔，拖动或逐点点击。", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
                }
                Text(
                    if (session.isOutlineClosed) "轮廓已闭合" else "描点 ${session.guideIndices.size.coerceAtMost(guide.size)}/${guide.size}",
                    color = PicoTheme.colorScheme.labelSecondary,
                    fontSize = 12.sp,
                )
                Button(
                    enabled = !openingAir && !session.hasPendingSummon,
                    modifier = Modifier.padding(start = 16.dp),
                    onClick = {
                        openingAir = true
                        scope.launch {
                            try {
                                airError = navigator.openStage(AIR_STAGE_ID, StageStyle.Mixed) != OpenStageResult.Allowed
                                if (!airError) session.air.active = true
                            } finally {
                                openingAir = false
                            }
                        }
                    },
                ) { Text("空间绘画") }
                Button(
                    onClick = {
                        albumPage = 0
                        session.openAlbum()
                    },
                    enabled = !session.hasPendingSummon && !openingAir,
                    modifier = Modifier.padding(start = 16.dp),
                ) { Text("神笔图鉴") }
            }

            TraceCanvas(session, Modifier.weight(1f).fillMaxWidth().clip(panelShape), reveal)

            Text(
                if (session.hasPendingSummon) "正在召唤${pet.archiveName}…"
                else if (airError) "空间模式暂时无法打开，请稍后重试。"
                else if (saveFailed) "上次作品未能存入图鉴，请检查设备剩余空间。"
                else if (session.isOutlineClosed) "轮廓已完成，可撤销最后一笔后重新召唤。"
                else "描完一圈，自动召唤${pet.archiveName}并收进图鉴。",
                color = PicoTheme.colorScheme.labelSecondary,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
fun PetPickerWindow(session: WorkMateSession) {
    Column(
        modifier = Modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("选择宠物", style = PicoTheme.typography.titleMedium)
        Pet.entries.chunked(2).forEach { choices ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                choices.forEach { choice ->
                    ToggleButton(
                        checked = session.pet == choice,
                        onCheckedChange = { if (it) session.choosePet(choice) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Canvas(
                                Modifier.size(width = 72.dp, height = 54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(paperColor),
                            ) {
                                drawPath(
                                    contourPath(guides.getValue(choice), size.width, size.height),
                                    guideInkColor,
                                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
                                )
                            }
                            Text(choice.label, fontWeight = FontWeight.SemiBold)
                            Text(choice.archiveName, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (session.guideIndices.isNotEmpty()) {
            Text("切换宠物会清空当前线稿", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
        }
    }
}

private fun contourPath(points: List<Pair<Float, Float>>, width: Float, height: Float) = Path().apply {
    points.forEachIndexed { index, (x, y) ->
        if (index == 0) moveTo(x * width, y * height) else lineTo(x * width, y * height)
    }
    close()
}

@Composable
fun BrushToolsWindow(session: WorkMateSession) {
    if (!session.isTransformed) {
        GlassPanel(visible = true) {
            Column(
                Modifier.fillMaxSize().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("画笔工具", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text("选择描摹颜色与线条粗细", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
                }

                Text("颜色", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BRUSH_COLORS.take(3).forEach { option -> BrushColorButton(session, option, Modifier.weight(1f)) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BRUSH_COLORS.drop(3).forEach { option -> BrushColorButton(session, option, Modifier.weight(1f)) }
                }

                Text("线条粗细", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BRUSH_SIZES.forEach { option ->
                        ToggleButton(
                            checked = session.brushSize == option.width,
                            onCheckedChange = { checked -> if (checked) session.chooseBrushSize(option.width) },
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = "${option.name}笔，${option.width.toInt()}像素"
                            },
                        ) { Text(option.name, fontSize = 11.sp) }
                    }
                }
                Text("当前笔触", color = PicoTheme.colorScheme.labelSecondary, fontSize = 11.sp)
                Canvas(Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "当前画笔粗细预览" }) {
                    drawLine(
                        color = Color(session.brushColor),
                        start = Offset(size.width * .12f, size.height / 2),
                        end = Offset(size.width * .88f, size.height / 2),
                        strokeWidth = session.brushSize,
                        cap = StrokeCap.Round,
                    )
                }

                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { session.undo() }, enabled = session.guideIndices.isNotEmpty(), modifier = Modifier.weight(1f).semantics { contentDescription = "撤销最后一段描点连线" }) {
                        Text("撤销一步")
                    }
                    Button(onClick = { session.clearDrawing() }, enabled = session.guideIndices.isNotEmpty(), modifier = Modifier.weight(1f).semantics { contentDescription = "清空描摹画布" }) {
                        Text("清空")
                    }
                }
            }
        }
    }
}

@Composable
fun HorseWorkshopWindow(session: WorkMateSession) {
    val pet = session.pet
    val guide = guides.getValue(pet)
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val scene = remember { mutableStateOf<AssemblyScene?>(null) }
    val room = session.roomPlacement
    var openingRoom by remember { mutableStateOf(false) }
    var roomError by remember { mutableStateOf(false) }
    suspend fun enterRoom(palm: Boolean) {
        if (openingRoom || room.active) return
        openingRoom = true
        roomError = false
        room.palm.begin(palm)
        try {
            navigator.closeWindowContainer(HORSE_FILM_WINDOW_ID)
            room.active = navigator.openStage(ROOM_STAGE_ID, StageStyle.Mixed) == OpenStageResult.Allowed
            roomError = !room.active
        } finally {
            if (!room.active) room.palm.begin(false)
            openingRoom = false
        }
    }
    LaunchedEffect(scene.value, room.active) {
        if (room.active) scene.value?.silenceVoice()
        scene.value?.root?.enabled = !room.active
    }
    val primaryColor = session.drawingPrimaryColor ?: BRUSH_COLORS.first { it.argb == session.brushColor }
    val drawing = session.strokes
    val palette = remember(drawing) {
        val usedColors = drawing.map { it.color }.toSet()
        BRUSH_COLORS.filter { it.argb in usedColors }.joinToString("、") { it.name }
    }

    var drawingBounds by remember { mutableStateOf<Rect?>(null) }
    var entranceTime by remember(session.isTransformed) { mutableStateOf(0f) }
    var archiveAlpha by remember(session.isHorseArrived) { mutableStateOf(0f) }
    val showRoomControls = room.active && !room.palm.busy
    val showArchive = session.isHorseArrived && archiveAlpha > 0f

    LaunchedEffect(session.isTransformed) {
        if (session.isTransformed) {
            var entranceStartedAt = 0L
            var approachStartedAt = 0L
            while (!session.isHorseArrived) {
                delay(33)
                if (room.active || openingRoom) continue
                val activeScene = scene.value
                if (activeScene != null && !session.isEntranceComplete) {
                    val now = System.nanoTime()
                    if (entranceStartedAt == 0L) entranceStartedAt = now
                    val entranceElapsed = ((now - entranceStartedAt) / 1_000_000_000f).coerceAtMost(activeScene.entranceDuration)
                    entranceTime = entranceElapsed
                    drawingBounds?.let { activeScene.launchInk(it, drawing) }
                    activeScene.animateEntrance(entranceElapsed)
                    if (entranceElapsed >= activeScene.entranceDuration) {
                        session.finishEntrance()
                    }
                } else if (activeScene != null) {
                    val now = System.nanoTime()
                    if (approachStartedAt == 0L) {
                        activeScene.beginApproach(HorseMotionConfig.playbackRate(session.runSpeed))
                        approachStartedAt = now
                    }
                    val duration = activeScene.approachDuration(session.runSpeed)
                    val approachElapsed = (now - approachStartedAt) / 1_000_000_000f
                    activeScene.animateApproach((approachElapsed / duration).coerceIn(0f, 1f), duration)
                    if (approachElapsed >= duration) {
                        activeScene.arriveAndGreet()
                        session.finishHorseArrival()
                    }
                }
            }
        }
    }
    LaunchedEffect(scene.value, session.isHorseArrived, room.active) {
        val activeScene = scene.value ?: return@LaunchedEffect
        if (session.isHorseArrived && !room.active) {
            val start = withFrameNanos { it }
            var previous = start
            while (true) {
                val frame = withFrameNanos { it }
                activeScene.keepIdlePlaying(((frame - previous) / 1e9f).coerceAtMost(.2f))
                previous = frame
                if (archiveAlpha < 1f) {
                    archiveAlpha = smoothStep(((frame - start) / 1e9f - .5f) / .32f)
                } else delay(75)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { scene.value?.destroy() } }

    if (session.isTransformed) {
        Box(Modifier.fillMaxSize()) {
            SpatialView(
                modifier = Modifier.fillMaxSize(),
                initial = { content, _ ->
                    scene.value?.destroy()
                    val petScene = AssemblyScene.create(pet)
                    content.addEntity(petScene.root)
                    petScene.content = content
                    scene.value = petScene
                },
            )
            if (!showRoomControls) {
                Column(
                    modifier = Modifier.align(Alignment.CenterStart)
                        .padding(start = 24.dp)
                        .fillMaxWidth(.23f)
                        .clip(RoundedCornerShape(22.dp))
                        .backgroundMaterial(enable = true, style = Material.Regular)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val drawingLabel = "你的线稿"
                    Text(drawingLabel, color = PicoTheme.colorScheme.labelPrimary)
                    Canvas(
                        Modifier.fillMaxWidth().height(112.dp)
                            .onGloballyPositioned { drawingBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(10.dp))
                            .background(paperColor)
                            .semantics { contentDescription = "$drawingLabel，${pet.label}的轮廓" },
                    ) {
                        drawing.forEach {
                            drawStroke(it, size.width, size.height,
                                smoothStep(entranceTime / .32f) * (1f - smoothStep((entranceTime - .55f) / 1.8f)))
                        }
                    }
                }
            }
            if (showArchive && !showRoomControls) {
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd)
                        .alpha(archiveAlpha)
                        .padding(end = 24.dp)
                        .fillMaxWidth(.26f)
                        .clip(RoundedCornerShape(22.dp))
                        .backgroundMaterial(enable = true, style = Material.Regular)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("召唤档案", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
                    Text(pet.archiveName, color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                    Text("${stringResource(R.string.app_name)} · ${pet.label}", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
                    Text(pet.description, color = PicoTheme.colorScheme.labelPrimary, fontSize = 13.sp)
                    pet.assetCredit?.let {
                        Text(it, color = PicoTheme.colorScheme.labelSecondary, fontSize = 11.sp)
                    }
                    if (pet == Pet.HORSE) {
                        Text("动作 · 转身走近后停步，待机时会轻摆头颈。", color = PicoTheme.colorScheme.labelPrimary, fontSize = 13.sp)
                        Text("显形 · 青绿扫描从马蹄上移到马耳，完成后显露原有毛色和护甲。", color = PicoTheme.colorScheme.labelPrimary, fontSize = 13.sp)
                    }
                    Button(enabled = !room.active && !openingRoom, onClick = {
                        scene.value?.silenceVoice()
                        navigator.openWindowContainer(HORSE_FILM_WINDOW_ID)
                    }) {
                        Text(if (pet == Pet.HORSE) "观看视频" else "观看介绍")
                    }
                    Text(
                        "本次描摹 · 轮廓已闭合\n主色 ${primaryColor.name} · 用色 $palette",
                        color = PicoTheme.colorScheme.labelSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            val releasing = room.active && room.palm.busy &&
                (room.palm.phase == PalmPhase.JUMP || (room.palm.simulate && room.palm.lower))
            if (!releasing) Box(
                Modifier.align(if (showRoomControls) Alignment.BottomStart else Alignment.BottomCenter)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(if (showRoomControls) 30.dp else 22.dp))
                    .backgroundMaterial(enable = true, style = Material.Regular)
                    .padding(
                        horizontal = if (showRoomControls) 20.dp else 14.dp,
                        vertical = if (showRoomControls) 16.dp else 10.dp,
                    ),
            ) {
                if (room.active) {
                    RoomPlacementControls(room, pet) { scope.launch { navigator.closeStage() } }
                } else Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            openingRoom -> "正在准备空间互动"
                            !session.isEntranceComplete -> "${pet.archiveName}正在显形"
                            !session.isHorseArrived -> "${pet.archiveName}正在靠近"
                            !showArchive -> "${pet.archiveName}向你打招呼"
                            roomError -> "暂时无法打开房间放置"
                            else -> "${pet.archiveName}停在正前方"
                        },
                        color = PicoTheme.colorScheme.labelPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (showArchive) {
                            Button(enabled = !openingRoom, onClick = { scope.launch { enterRoom(true) } }) {
                                Text("掌心召唤")
                            }
                            Button(enabled = !openingRoom, onClick = { scope.launch { enterRoom(false) } }) {
                                Text("放到房间里")
                            }
                        }
                        Button(
                            onClick = {
                                scene.value?.destroy()
                                scene.value = null
                                session.redraw()
                                navigator.closeWindowContainer(HORSE_FILM_WINDOW_ID)
                                navigator.closeWindowContainer(HORSE_WINDOW_ID)
                            },
                        ) { Text(if (session.isAlbumReplay) "返回图鉴" else "返回描摹") }
                    }
                }
            }
        }
    } else {
        GlassPanel(visible = true) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("召唤动效设置", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("调整宠物显形后靠近的速度", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)

                Text("描摹状态", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text("已描 ${session.guideIndices.size.coerceAtMost(guide.size)} / ${guide.size} 个点", color = PicoTheme.colorScheme.labelSecondary, fontSize = 12.sp)
                Text(
                    if (session.isOutlineClosed) "轮廓已闭合，可以在中间画布生成 3D ${pet.label}。"
                    else "沿虚线描摹；轮廓闭合后即可生成。",
                    color = PicoTheme.colorScheme.labelSecondary,
                    fontSize = 12.sp,
                )

                Text("靠近速度", color = PicoTheme.colorScheme.labelPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleButton(
                        checked = session.runSpeed == HorseMotionConfig.SPEED_RELAXED,
                        onCheckedChange = { if (it) session.chooseRunSpeed(HorseMotionConfig.SPEED_RELAXED) },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "选择悠闲慢跑速度" },
                    ) { Text("悠闲慢跑") }
                    ToggleButton(
                        checked = session.runSpeed == HorseMotionConfig.SPEED_BRISK,
                        onCheckedChange = { if (it) session.chooseRunSpeed(HorseMotionConfig.SPEED_BRISK) },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "选择轻快奔驰速度" },
                    ) { Text("轻快奔驰") }
                }

                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { session.clearDrawing() },
                    enabled = session.guideIndices.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "清空当前描摹并重新开始" },
                ) { Text("重新描摹") }
            }
        }
    }
}

@Composable
private fun RoomPlacementControls(state: RoomPlacementState, pet: Pet, onExit: () -> Unit) {
    val activity = LocalContext.current.hostActivity()
    val spots = state.spots
    val colors = PicoTheme.colorScheme
    val typography = PicoTheme.typography
    val secondaryButton = ButtonDefaults.buttonColors(
        containerColor = colors.fillTertiary,
        contentColor = colors.labelPrimary,
    )
    val palm = state.palm
    if (palm.busy) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(when {
                !state.ready -> "正在准备小小的${pet.archiveName}…"
                palm.phase == PalmPhase.JUMP -> "跃入房间 · 即将自由探索"
                palm.simulate && palm.phase == PalmPhase.WAITING -> "正在凝聚掌心法阵"
                palm.phase == PalmPhase.WAITING -> "右手掌心向上，在身前摊开并停留片刻"
                !palm.tracked -> "请让右手保持在视野内"
                palm.simulate && palm.phase == PalmPhase.FORMING -> "${pet.archiveName}正在掌心显形"
                palm.phase == PalmPhase.FORMING -> "保持手掌平稳，等它抬头看你"
                !palm.groundReady -> "请看向前方空地，等待检测到可落脚的地面"
                palm.simulate -> "点击「放下宠物」，看它跳到地面"
                else -> "掌心向上，缓缓降低约 30 厘米即可放下"
            }, style = typography.bodyMedium, color = colors.labelPrimary)
            if (palm.phase != PalmPhase.JUMP) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!palm.simulate && !state.handTrackingReady && activity != null) {
                        Button(onClick = {
                            ActivityCompat.requestPermissions(activity, arrayOf(HAND_TRACKING_PERMISSION), 612)
                        }, colors = secondaryButton) { Text("授权手势") }
                    }
                    if (!palm.simulate && palm.phase == PalmPhase.WAITING) {
                        Button(enabled = state.ready, onClick = { palm.simulate = true }) { Text("模拟摊掌") }
                    } else if (palm.simulate && palm.phase == PalmPhase.HELD) {
                        Button(enabled = palm.groundReady && !palm.lower, onClick = { palm.lower = true }) { Text("放下宠物") }
                    }
                    Button(onClick = onExit, colors = secondaryButton) { Text("取消召唤") }
                }
                if (!state.demo && !palm.groundReady) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.waitingForPermission && activity != null) {
                            Button(onClick = {
                                ActivityCompat.requestPermissions(activity, arrayOf(ROOM_DATA_PERMISSION), 610)
                            }) { Text("授权地面检测") }
                        }
                        Button(onClick = state::startDemo, colors = secondaryButton) { Text("使用演示地面") }
                    }
                }
            }
        }
        return
    }
    val floorState = when {
        !state.ready -> "正在准备"
        state.demo -> "演示地面"
        state.waitingForPermission -> "等待扫描授权"
        state.floorTriangles.isNotEmpty() -> "已检测到地面"
        state.scanTimedOut -> "未检测到地面"
        else -> "正在检测地面"
    }
    val guidance = when {
        !state.ready -> null
        state.touchFeedback != null -> state.touchFeedback
        state.waveFeedback != null -> state.waveFeedback
        palm.exploring -> "正在自由探索，点击地面可接管移动"
        state.moving -> "${pet.archiveName}正在走向落点"
        state.waitingForPermission -> "授权空间数据后即可扫描地面"
        state.demo || state.floorTriangles.isNotEmpty() -> "点地面引导移动，点${pet.archiveName}互动"
        state.scanTimedOut -> "可切回演示地面继续体验"
        else -> "请看向前方空地"
    }
    Column(
        modifier = Modifier.widthIn(min = 416.dp, max = 448.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(floorState, style = typography.labelMedium, color = colors.labelSecondary)
                Text(pet.archiveName, style = typography.titleMedium, color = colors.labelPrimary)
            }
            Button(onClick = onExit, colors = secondaryButton) { Text("返回展示") }
        }
        guidance?.let {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(it, style = typography.bodyMedium, color = colors.labelPrimary)
                if (state.handTrackingReady && (spots.isNotEmpty() || state.floorTriangles.isNotEmpty())) {
                    Text("挥手呼唤，向${pet.archiveName}伸出手掌并停留", style = typography.bodySmall, color = colors.labelSecondary)
                }
            }
        }
        if (palm.phase == PalmPhase.LANDED) {
            Button(onClick = state::toggleExploration, colors = secondaryButton) {
                Text(if (palm.exploring) "暂停探索" else "自由探索")
            }
        }
        if (spots.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HorseSpot.entries.forEach { spot ->
                    ToggleButton(
                        modifier = Modifier.weight(1f),
                        checked = state.selected == spot,
                        enabled = spot in spots,
                        onCheckedChange = { state.walkTo(spot) },
                    ) { Text(spot.label) }
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.demo) {
                Button(onClick = state::startScan, colors = secondaryButton) { Text("测试平面检测") }
            } else if (state.waitingForPermission && activity != null) {
                Button(onClick = {
                    ActivityCompat.requestPermissions(activity, arrayOf(ROOM_DATA_PERMISSION), 610)
                }, colors = secondaryButton) { Text("授权扫描") }
            }
            if (!state.demo && state.ready) {
                Button(onClick = state::startDemo, colors = secondaryButton) { Text("使用演示地面") }
            }
            Button(
                onClick = {
                    activity?.let { ActivityCompat.requestPermissions(it, arrayOf(HAND_TRACKING_PERMISSION), 612) }
                },
                enabled = activity != null && !state.handTrackingReady,
            ) {
                Text(if (state.handTrackingReady) "招手呼唤已开启" else "启用招手呼唤")
            }
            if (activity != null) {
                Button(onClick = {
                    state.requestEyeTracking = true
                    ActivityCompat.requestPermissions(activity, arrayOf(EYE_TRACKING_PERMISSION), 611)
                }, enabled = !state.eyeTrackingReady, colors = secondaryButton) {
                    Text(if (state.eyeTrackingReady) "眼动已开启" else "启用眼动回应", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

internal tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

@Composable
private fun GlassPanel(visible: Boolean, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .clip(panelShape)
            .backgroundMaterial(enable = visible, style = Material.Regular),
    ) { content() }
}

@Composable
private fun BrushColorButton(session: WorkMateSession, option: BrushColor, modifier: Modifier = Modifier) {
    val isSelected = session.brushColor == option.argb
    Box(
        modifier.size(58.dp)
            .clip(CircleShape)
            .background(if (isSelected) PicoTheme.colorScheme.interaction else Color.Transparent)
            .clickable { session.chooseBrushColor(option.argb) }
            .spatialHoverEffect()
            .semantics {
                role = Role.RadioButton
                selected = isSelected
                contentDescription = "${option.name}画笔颜色"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(Color(option.argb)),
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) Text("✓", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun TraceCanvas(session: WorkMateSession, modifier: Modifier, reveal: Float) {
    val pet = session.pet
    val guide = guides.getValue(pet)
    val density = LocalDensity.current
    val snapRadiusPx = with(density) { 42.dp.toPx() }
    var pressed by remember(pet) { mutableStateOf(false) }
    var hover by remember(pet) { mutableStateOf<Offset?>(null) }
    var inkTime by remember(pet) { mutableStateOf(0L) }
    var age by remember(pet) { mutableStateOf(2f) }
    val sound = remember { BrushSound() }
    DisposableEffect(sound) { onDispose { sound.close() } }
    LaunchedEffect(inkTime) {
        if (inkTime == 0L) return@LaunchedEffect
        do {
            age = withFrameNanos { ((it - inkTime) / 330_000_000f).coerceAtLeast(0f) }
            sound.update(age)
        } while (age < 1f)
    }
    Canvas(
        modifier.background(paperColor)
            .semantics { contentDescription = "${pet.label}的描摹画布，可从轮廓任意一点开始，沿任一方向描完一圈" }
            .pointerInput(session, pet, snapRadiusPx) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        hover = when (event.type) {
                            androidx.compose.ui.input.pointer.PointerEventType.Enter,
                            androidx.compose.ui.input.pointer.PointerEventType.Move ->
                                change?.takeIf { !it.pressed }?.position
                            else -> null
                        }
                    }
                }
            }
            .pointerInput(session, pet, snapRadiusPx) {
                fun addSnappedPoint(position: Offset) {
                    val nearest = guide.indices.minByOrNull { index ->
                        val dx = position.x - guide[index].first * size.width
                        val dy = position.y - guide[index].second * size.height
                        dx * dx + dy * dy
                    } ?: return
                    val dx = position.x - guide[nearest].first * size.width
                    val dy = position.y - guide[nearest].second * size.height
                    if (dx * dx + dy * dy <= snapRadiusPx * snapRadiusPx) {
                        if (session.addGuidePoint(nearest, guide)) inkTime = System.nanoTime()
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        addSnappedPoint(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            addSnappedPoint(change.position)
                            change.consume()
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
    ) {
        val guideOpacity = if (session.airResult != null || session.isAlbumReplay) 0f else (1f - reveal * 4f).coerceAtLeast(0f)
        val guideColor = guideInkColor.copy(alpha = .58f * guideOpacity)
        drawPath(
            contourPath(guide, size.width, size.height),
            guideColor,
            style = Stroke(width = 2.8f, cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f, 8f))),
        )
        val detail = guideInkColor.copy(alpha = .55f * guideOpacity)
        if (pet == Pet.HORSE) {
            drawCircle(detail, 3.4f, Offset(size.width * .838f, size.height * .275f))
            drawCircle(detail, 2.2f, Offset(size.width * .898f, size.height * .363f))
        } else {
            val (eyeX, eyeY) = petEyes.getValue(pet)
            drawCircle(detail, 3.4f, Offset(size.width * eyeX, size.height * eyeY))
        }
        val glow = (reveal / .38f).coerceAtMost(1f)
        val fade = ((reveal - .53f) / .47f).coerceIn(0f, 1f)
        val opacity = 1f - fade * fade * (3f - 2f * fade)
        session.strokes.forEach { drawStroke(it, size.width, size.height, glow, opacity) }
        session.nextGuideIndex(guide.size)?.let { index ->
            val point = guide[index]
            val center = Offset(point.first * size.width, point.second * size.height)
            drawCircle(nextAnchorColor, 5f, center, style = Stroke(width = 1.5f))
        }
        if (guideOpacity > 0f) {
            val last = session.guideIndices.lastOrNull()?.let { guide.getOrNull(it) }
            val anchor = last?.let { Offset(it.first * size.width, it.second * size.height) }
            val tip = hover ?: anchor ?: Offset(26.dp.toPx(), size.height - 26.dp.toPx())
            paintNib(tip, Color(session.brushColor), pressed, if (tip == anchor) age else 2f,
                guideOpacity, fitPaper = true)
        }
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStroke(
    stroke: PaintStroke, width: Float, height: Float, glow: Float = 0f, opacity: Float = 1f,
) {
    if (stroke.points.isEmpty()) return
    val path = Path().apply {
        moveTo(stroke.points.first().first * width, stroke.points.first().second * height)
        stroke.points.drop(1).forEach { lineTo(it.first * width, it.second * height) }
    }
    val color = Color(stroke.color).copy(alpha = opacity)
    if (glow > 0f) {
        drawPath(path, color.copy(alpha = .12f * glow * opacity), style = Stroke(width = stroke.width + 12.dp.toPx() * glow, cap = StrokeCap.Round))
        drawPath(path, color.copy(alpha = .28f * glow * opacity), style = Stroke(width = stroke.width + 5.dp.toPx() * glow, cap = StrokeCap.Round))
    }
    drawPath(path, color, style = Stroke(width = stroke.width, cap = StrokeCap.Round))
    if (glow > 0f) {
        drawPath(path, Color.White.copy(alpha = .72f * glow * opacity), style = Stroke(width = stroke.width * .36f, cap = StrokeCap.Round))
    }
    if (stroke.points.size == 1) {
        drawCircle(color, stroke.width / 2f, Offset(stroke.points[0].first * width, stroke.points[0].second * height))
    }
}

private data class BrushSize(val name: String, val width: Float)

private val BRUSH_SIZES = listOf(
    BrushSize("细", 4f),
    BrushSize("中", 8f),
    BrushSize("粗", 14f),
    BrushSize("特粗", 22f),
)
