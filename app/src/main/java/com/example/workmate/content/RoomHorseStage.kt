package com.example.workmate.content

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationTransitionMode
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlinx.coroutines.delay

internal const val ROOM_STAGE_ID = "MagicHorseRoom"
internal const val ROOM_DATA_PERMISSION = "com.picovr.permission.SPATIAL_DATA"
internal const val EYE_TRACKING_PERMISSION = "com.picovr.permission.EYE_TRACKING"
internal const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"
private const val FLOOR_SCAN_TIMEOUT_MS = 9_000L
private const val FLOOR_HALF_WIDTH = 1.80f
private const val FLOOR_NEAR_Z = -1.95f
private const val FLOOR_FAR_Z = -5.40f
private val usesEmulator = Build.DEVICE?.contains("emulator", ignoreCase = true) == true ||
    Build.MODEL?.contains("x86_64", ignoreCase = true) == true || Build.SUPPORTED_ABIS?.firstOrNull() == "x86_64"

internal enum class HorseSpot(val label: String, val x: Float) {
    LEFT("左前方", -.86f),
    CENTER("正前方", 0f),
    RIGHT("右前方", .86f);

    fun position(height: Float) = Vector3(x, height, -3.5f)
}

internal class RoomPlacementState {
    var active by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var waitingForPermission by mutableStateOf(false)
    var scanTimedOut by mutableStateOf(false)
    var demo by mutableStateOf(usesEmulator)
        private set
    var floorTriangles by mutableStateOf(emptyList<FloorTriangle>())
    var selected by mutableStateOf(HorseSpot.CENTER)
    var destination by mutableStateOf<Vector3?>(null)
        private set
    var moving by mutableStateOf(false)
    var requestEyeTracking by mutableStateOf(false)
    var handTrackingReady by mutableStateOf(false)
    var waveFeedback by mutableStateOf<String?>(null)
        private set
    var waveTarget: Vector3? = null
        private set
    private var waveDelay = 0f

    fun reactToWave(head: Vector3, forwardX: Float, forwardZ: Float, pet: Pet) {
        val length = hypot(forwardX, forwardZ)
        val target = if (length < .15f) null else (0..12).firstNotNullOfOrNull { step ->
            val distance = 1.35f + step * .22f
            floorPoint(head.x + forwardX / length * distance, head.z + forwardZ / length * distance)
        }
        waveTarget = target
        waveFeedback = if (target == null) {
            "收到招手 · 请面向青色范围内的空地"
        } else {
            destination = null
            waveDelay = if (pet == Pet.CAT) .58f else .32f
            "${pet.archiveName}收到招手"
        }
    }

    fun advanceWave(elapsed: Float) {
        val target = waveTarget ?: return
        waveDelay -= elapsed
        if (waveDelay <= 0f) {
            waveTarget = null
            destination = floorPoint(target.x, target.z)
        }
    }

    fun clearWaveFeedback() {
        waveFeedback = null
    }

    val spots: Map<HorseSpot, Vector3>
        get() = HorseSpot.entries.mapNotNull { spot ->
            val point = spot.position(0f)
            floorPoint(point.x, point.z)?.let { spot to it }
        }.toMap()

    fun startDemo() {
        demo = true
        waveTarget = null
        destination = null
    }

    fun startScan() {
        demo = false
        waveTarget = null
        destination = null
    }

    fun walkTo(spot: HorseSpot) {
        clearWaveFeedback()
        waveTarget = null
        selected = spot
        spots[spot]?.let { destination = it }
    }

    fun walkTo(point: Vector3) {
        clearWaveFeedback()
        floorPoint(point.x, point.z)?.let {
            waveTarget = null
            destination = it
        }
    }

    fun floorPoint(x: Float, z: Float): Vector3? {
        if (x !in -FLOOR_HALF_WIDTH..FLOOR_HALF_WIDTH || z !in FLOOR_FAR_Z..FLOOR_NEAR_Z) return null
        if (demo) return Vector3(x, 0f, z)
        val center = floorTriangles.firstNotNullOfOrNull { it.heightAt(x, z) } ?: return null
        val supported = listOf(-.32f to -.57f, -.32f to .57f, .32f to -.57f, .32f to .57f)
            .all { (dx, dz) -> floorTriangles.any { triangle ->
                triangle.heightAt(x + dx, z + dz)?.let { abs(it - center) < .05f } == true
            } }
        return if (supported) Vector3(x, center, z) else null
    }

    fun reset() {
        active = false
        ready = false
        waitingForPermission = false
        scanTimedOut = false
        demo = usesEmulator
        floorTriangles = emptyList()
        selected = HorseSpot.CENTER
        destination = null
        waveTarget = null
        moving = false
        requestEyeTracking = false
        handTrackingReady = false
        clearWaveFeedback()
    }
}

@Composable
internal fun RoomHorseStage(state: RoomPlacementState, pet: Pet, ink: Int) {
    val context = LocalContext.current
    var scene by remember { mutableStateOf<RoomHorseScene?>(null) }
    var tapToStage by remember { mutableStateOf<((Vector3) -> Vector3)?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            scene?.destroy()
            state.reset()
        }
    }

    LaunchedEffect(scene, state.demo) {
        if (scene == null || state.demo) return@LaunchedEffect
        state.waitingForPermission = true
        while (ContextCompat.checkSelfPermission(context, ROOM_DATA_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            delay(450)
        }
        state.waitingForPermission = false
        state.scanTimedOut = false
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            PlaneTrackingManager.start()
            while (true) {
                if (PlaneTrackingManager.state == TrackingState.RUNNING) {
                    state.floorTriangles = floorTriangles(PlaneTrackingManager.loadAllAnchors())
                } else {
                    state.floorTriangles = emptyList()
                }
                if (state.selected !in state.spots) {
                    state.selected = state.spots.keys.firstOrNull() ?: HorseSpot.CENTER
                }
                state.scanTimedOut = state.floorTriangles.isEmpty() &&
                    android.os.SystemClock.elapsedRealtime() - started >= FLOOR_SCAN_TIMEOUT_MS
                delay(550)
            }
        } catch (_: SecurityException) {
            state.waitingForPermission = true
        } catch (_: IllegalStateException) {
            state.scanTimedOut = true
        } finally {
            PlaneTrackingManager.stop()
        }
    }

    LaunchedEffect(scene, state.demo) {
        val activeScene = scene ?: return@LaunchedEffect
        activeScene.resetHorse()
        val gaze = EyeTrackingProvider()
        val head = HMDTrackingProvider()
        val hands = HandTrackingProvider()
        val leftWave = HandWaveDetector()
        val rightWave = HandWaveDetector()
        var handProviderRequested = false
        try {
            head.start()
            var handStartAttempted = false
            var lastHandData = hands.latestData
            var lastHandAt = 0L
            var lastWaveAt: Long? = null
            var eyeStarted = false
            var previous = withFrameNanos { it }
            while (true) {
                val frame = withFrameNanos { it }
                val elapsed = ((frame - previous) / 1_000_000_000f).coerceIn(0f, .08f)
                previous = frame
                if (!handStartAttempted &&
                    ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
                ) {
                    handStartAttempted = true
                    handProviderRequested = runCatching { hands.start() }.isSuccess
                }
                state.handTrackingReady = handProviderRequested && hands.state == DataProvider.State.STARTED
                if (!eyeStarted && state.requestEyeTracking &&
                    ContextCompat.checkSelfPermission(context, EYE_TRACKING_PERMISSION) == PackageManager.PERMISSION_GRANTED
                ) {
                    gaze.start()
                    eyeStarted = true
                }
                val eyes = if (eyeStarted) gaze.latestData?.eyePose else null
                val headset = head.latestData?.hmdPose
                val look = eyes?.let { LookRay(it.position, it.rotation) }
                    ?: headset?.let { LookRay(it.position, it.rotation) }
                val nowMs = frame / 1_000_000L
                val waveAt = lastWaveAt
                if (state.waveFeedback != null && waveAt != null && nowMs - waveAt >= 4_000L) {
                    state.clearWaveFeedback()
                }
                val sample = hands.latestData
                if (sample != null && sample !== lastHandData && headset != null) {
                    if (nowMs - lastHandAt > 220L) {
                        leftWave.track(null, 0f, 0f, nowMs)
                        rightWave.track(null, 0f, 0f, nowMs)
                    }
                    lastHandAt = nowMs
                    lastHandData = sample
                    val view = LookRay(headset.position, headset.rotation)
                    val rightX = -view.forwardZ
                    val rightZ = view.forwardX
                    val left = sample.left?.openWrist()?.takeIf(view::isRaisedHand)
                    val right = sample.right?.openWrist()?.takeIf(view::isRaisedHand)
                    val leftWaved = leftWave.track(left, rightX, rightZ, nowMs)
                    val rightWaved = rightWave.track(right, rightX, rightZ, nowMs)
                    if (state.ready && (leftWaved || rightWaved) &&
                        (waveAt == null || nowMs - waveAt >= 2_400L)) {
                        lastWaveAt = nowMs
                        state.reactToWave(view.origin, view.forwardX, view.forwardZ, pet)
                    }
                }
                state.advanceWave(elapsed)
                state.moving = activeScene.animate(state, elapsed, look)
            }
        } finally {
            gaze.stop()
            if (handProviderRequested) hands.stop()
            state.handTrackingReady = false
            head.stop()
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize().pointerInput(context, scene) {
            detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { event ->
                val activeScene = scene ?: return@detectSpatialTapGesture
                if (event.targetEntity === activeScene.floorHitTarget) {
                    val hit = event.position
                    tapToStage?.invoke(Vector3(hit.x, hit.y, hit.z))?.let(state::walkTo)
                }
            }
        },
        initial = { content, _ ->
            val room = RoomHorseScene.create(pet, ink)
            content.addEntity(room.root)
            tapToStage = { point ->
                val local = content.convertPosition(point, ViewCoordinateSpace.Local, room.root)
                room.root.convertPositionTo(local, null)
            }
            scene = room
            state.ready = true
        },
        update = { _, _ -> scene?.showFloor(state) },
    )
}

private class RoomHorseScene(
    val root: Entity,
    val floorHitTarget: Entity,
    private val demoGrid: Entity,
    private val floorOutline: Entity,
    private val floorOutlineMaterial: UnlitMaterial,
    private val rings: Map<HorseSpot, Entity>,
    private val destinationRing: Entity,
    private val inkMarks: List<ModelEntity>,
    private val horse: Entity,
    private val skeleton: Entity,
    private val idle: AnimationResource,
    private val walk: AnimationResource,
    private val hoofAudio: HoofAudio?,
    private val pet: Pet,
) {
    private var position: Vector3? = null
    private var yaw = 0f
    private var playback: AnimationPlaybackController? = null
    private var wasWalking = false
    private var speed = 0f
    private var floatTime = 0f
    private var nextMark = 0
    private var distanceSinceMark = 0f
    private val inkAges = FloatArray(inkMarks.size) { 1f }
    private val gaitTransition = AnimationPlayConfig(
        transitionDuration = .22f,
        transitionMode = AnimationTransitionMode.CROSSFADE,
    )
    private var drawnTriangles = emptyList<FloorTriangle>()

    fun resetHorse() {
        hoofAudio?.stop()
        wasWalking = false
        speed = 0f
        floatTime = 0f
        nextMark = 0
        distanceSinceMark = 0f
        inkAges.fill(1f)
        inkMarks.forEach { it.enabled = false }
        playback?.stop()
        playback = null
        position = null
        yaw = 0f
        horse.enabled = false
    }

    fun destroy() {
        hoofAudio?.close()
        root.destroy()
    }

    fun showFloor(state: RoomPlacementState) {
        val spots = state.spots
        val floorHeight = if (state.demo) 0f else state.floorTriangles.minByOrNull { abs(it.a.y) }?.a?.y
        floorHitTarget.enabled = floorHeight != null
        demoGrid.enabled = state.demo
        floorOutline.enabled = !state.demo && state.floorTriangles.isNotEmpty()
        if (floorOutline.enabled && drawnTriangles != state.floorTriangles) {
            val vertices = state.floorTriangles.flatMap { triangle ->
                listOf(triangle.a, triangle.b, triangle.c).map { point ->
                    root.convertPositionFrom(Vector3(point.x, point.y + .012f, point.z), null)
                }
            }
            val mesh = MeshResource.createWithMeshModel(
                MeshModel(vertices, vertices.indices.toList()), name = "detected-floor-outline",
            )
            val model = floorOutline.components[ModelComponent::class.java]
            if (model == null) floorOutline.components.set(ModelComponent(mesh, floorOutlineMaterial))
            else model.mesh = mesh
            drawnTriangles = state.floorTriangles
        }
        if (floorHeight != null) {
            floorHitTarget.components[TransformComponent::class.java]?.position =
                root.convertPositionFrom(Vector3(0f, floorHeight - .02f, FLOOR_CENTER_Z), null)
        }
        rings.forEach { (spot, ring) ->
            val point = spots[spot]
            ring.enabled = point != null
            if (point != null) {
                ring.components[TransformComponent::class.java]?.position =
                    root.convertPositionFrom(Vector3(point.x, point.y + .015f, point.z), null)
                ring.components[OpacityControllerComponent::class.java]?.opacity =
                    if (spot == state.selected) .75f else .38f
            }
        }
        val goal = state.destination
        destinationRing.enabled = goal != null
        if (goal != null) {
            destinationRing.components[TransformComponent::class.java]?.position =
                root.convertPositionFrom(Vector3(goal.x, goal.y + .025f, goal.z), null)
        }
    }

    fun animate(state: RoomPlacementState, elapsed: Float, look: LookRay?): Boolean {
        for ((index, mark) in inkMarks.withIndex()) {
            if (!mark.enabled) continue
            inkAges[index] += elapsed
            val fade = (1f - inkAges[index] / 1.05f).coerceAtLeast(0f)
            mark.components[OpacityControllerComponent::class.java]?.opacity = fade * fade
            mark.enabled = fade > 0f
        }
        val entering = position == null
        val at = position ?: (state.spots[HorseSpot.CENTER] ?: state.spots.values.firstOrNull()
            ?: state.destination ?: return false)
        val goal = state.destination ?: at
        val dx = goal.x - at.x
        val dz = goal.z - at.z
        val distance = hypot(dx, dz)
        val walking = distance > .018f
        val gaitSpeed = if (pet == Pet.HORSE) WALK_METERS_PER_SECOND else pet.gaitMetersPerSecond * pet.roomScale
        val heading = Math.toDegrees(atan2(dx, dz).toDouble()).toFloat()
        val angle = ((heading - yaw + 540f) % 360f) - 180f
        val isDragon = pet == Pet.DRAGON
        val isCatOrDog = pet == Pet.CAT || pet == Pet.DOG
        val stride = if (pet == Pet.HORSE) gaitSpeed else {
            val turnFactor = if (isDragon) (1f - abs(angle) / 140f).coerceIn(.15f, 1f)
                else (1f - abs(angle) / 85f).coerceIn(0f, 1f)
            val stoppingSpeed = kotlin.math.sqrt(2f * .70f * distance)
            val targetSpeed = if (walking) {
                minOf(gaitSpeed * pet.walkSpeedMultiplier * turnFactor, stoppingSpeed)
            } else 0f
            val speedChange = (if (isDragon) .55f else .92f) * elapsed
            speed += (targetSpeed - speed).coerceIn(-speedChange, speedChange)
            if (isCatOrDog) minOf(speed, targetSpeed) else speed
        }
        val fraction = if (walking) (elapsed * stride / distance).coerceAtMost(1f) else 1f
        // Four-legged pets follow their facing direction through the turn.
        val facing = Math.toRadians(yaw.toDouble())
        val nextX = at.x + if (isCatOrDog) kotlin.math.sin(facing).toFloat() * distance * fraction else dx * fraction
        val nextZ = at.z + if (isCatOrDog) kotlin.math.cos(facing).toFloat() * distance * fraction else dz * fraction
        val next = if (walking) {
            state.floorPoint(nextX, nextZ) ?: at
        } else at
        val turningToDestination = pet != Pet.HORSE && walking && abs(angle) > 8f
        val stepping = walking && next != at
        val turningInPlace = isCatOrDog && turningToDestination && abs(angle) >= 65f
        val playingGait = stepping || turningInPlace
        val wavedTo = state.waveTarget
        if (wavedTo != null) {
            val toViewer = Math.toDegrees(atan2(wavedTo.x - at.x, wavedTo.z - at.z).toDouble()).toFloat()
            val delta = ((toViewer - yaw + 540f) % 360f) - 180f
            yaw += delta.coerceIn(-110f * elapsed, 110f * elapsed)
        } else if (stepping || turningToDestination) {
            val turn = (if (pet == Pet.HORSE) 300f else if (isDragon) 95f else 125f) * elapsed
            yaw += angle.coerceIn(-turn, turn)
        } else if (pet != Pet.CAT && pet != Pet.DOG && look != null && look.hits(next, pet.lookHeight)) {
            val heading = Math.toDegrees(atan2(look.origin.x - next.x, look.origin.z - next.z).toDouble()).toFloat()
            val delta = ((heading - yaw + 540f) % 360f) - 180f
            yaw += delta.coerceIn(-90f * elapsed, 90f * elapsed)
        }
        position = next
        distanceSinceMark += hypot(next.x - at.x, next.z - at.z)
        if (nextMark < inkMarks.size && (entering || distanceSinceMark >= .16f)) {
            val mark = inkMarks[nextMark]
            mark.components[TransformComponent::class.java]?.apply {
                position = root.convertPositionFrom(Vector3(next.x, next.y + .013f, next.z), null)
                eulerAngles = EulerAngles(yaw = yaw)
            }
            mark.components[OpacityControllerComponent::class.java]?.opacity = 1f
            inkAges[nextMark] = 0f
            mark.enabled = true
            nextMark++
            distanceSinceMark = 0f
        }
        floatTime += elapsed
        horse.enabled = true
        horse.components[TransformComponent::class.java]?.apply {
            val lift = if (isDragon) .094f + .025f * kotlin.math.sin(floatTime * 2.6f) else 0f
            position = root.convertPositionFrom(Vector3(next.x, next.y + lift, next.z), null)
            val roll = if (isDragon && stepping) (angle * -.075f).coerceIn(-6f, 6f) else 0f
            eulerAngles = EulerAngles(yaw = yaw, roll = roll)
        }
        val currentPlayback = playback
        if (wasWalking != playingGait) {
            if (playingGait) hoofAudio?.start(if (isDragon) .82f else 1f) else hoofAudio?.stop()
        }
        if (currentPlayback == null || currentPlayback.isComplete() || currentPlayback.isStopped() || wasWalking != playingGait) {
            val clip = if (playingGait) walk else idle
            val continuingPetGait = isCatOrDog && wasWalking == playingGait
            playback = if (pet == Pet.HORSE || continuingPetGait) skeleton.playAnimation(clip)
                else skeleton.playAnimation(clip, gaitTransition)
            wasWalking = playingGait
        }
        if (playingGait && pet != Pet.HORSE) {
            val rate = if (isDragon) .65f + .35f * (stride / gaitSpeed) else stride / gaitSpeed
            val minimumRate = if (isCatOrDog && turningToDestination) .42f else .21f
            playback?.setSpeed(rate.coerceIn(minimumRate, 1.05f * pet.walkSpeedMultiplier))
        }
        return stepping || turningToDestination
    }

    companion object {
        suspend fun create(pet: Pet, ink: Int): RoomHorseScene {
            val horse = Entity.loadSuspend("asset://${pet.modelPath}")
            horse.components[TransformComponent::class.java]?.scaleVector = Vector3(pet.roomScale, pet.roomScale, pet.roomScale)
            val skeleton = horse.findSkinnedMeshEntity().first()
            val animations = skeleton.getAnimationResources()

            val idle = pet.playbackClip(animations.toList(), pet.idleClip, "Idle")
            val walk = pet.playbackClip(animations.toList(), pet.walkClip, "Walk")
            horse.enabled = false
            val root = Entity()
            root.addChild(horse)
            val hitTarget = Entity().apply {
                components.set(CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(Vector3(FLOOR_HALF_WIDTH * 2f, .04f, FLOOR_NEAR_Z - FLOOR_FAR_Z))),
                    physicsMaterial = PhysicsMaterialResource(),
                ))
                components.set(InteractableComponent())
                enabled = false
            }
            root.addChild(hitTarget)
            val demoGrid = createDemoGrid()
            root.addChild(demoGrid)
            val floorOutline = Entity().also(root::addChild)
            val outlineMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4(.14f, .76f, .57f, .68f))
                setPolygonFillMode(PolygonFillMode.LINE)
                setCullingMode(MaterialCullingMode.NONE)
            }
            val ringMesh = MeshResource.createTorus(.35f, .332f)
            val ringMaterial = UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4(.13f, .95f, .76f, 1f))
            }
            val rings = HorseSpot.entries.associateWith {
                ModelEntity(ringMesh, ringMaterial).apply {
                    components.set(OpacityControllerComponent(1f))
                    enabled = false
                    root.addChild(this)
                }
            }
            val destination = ModelEntity(ringMesh, ringMaterial).apply {
                components[TransformComponent::class.java]?.scaleVector = Vector3(.46f, .46f, .46f)
                enabled = false
                root.addChild(this)
            }
            val inkMaterial = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4(
                    ((ink ushr 16) and 255) / 255f, ((ink ushr 8) and 255) / 255f, (ink and 255) / 255f, .88f,
                ))
            }
            val inkMarks = List(3) {
                ModelEntity(ringMesh, inkMaterial).apply {
                    components.set(OpacityControllerComponent(0f))
                    components[TransformComponent::class.java]?.scaleVector = Vector3(.34f, .16f, .19f)
                    enabled = false
                    root.addChild(this)
                }
            }
            val hoofAudio = HoofAudio.load(horse, pet, "walk")
            return RoomHorseScene(root, hitTarget, demoGrid, floorOutline, outlineMaterial, rings, destination, inkMarks, horse, skeleton, idle, walk, hoofAudio, pet)
        }

        private fun createDemoGrid(): Entity {
            val grid = Entity()
            val width = FLOOR_HALF_WIDTH * 2f
            val depth = FLOOR_NEAR_Z - FLOOR_FAR_Z
            val across = MeshResource.createBox(Vector3(width, .002f, .008f))
            val along = MeshResource.createBox(Vector3(.008f, .002f, depth))
            val material = UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4(.06f, .41f, .36f, .48f))
            }
            repeat(9) { index ->
                val acrossLine = ModelEntity(across, material)
                acrossLine.components[TransformComponent::class.java]?.position =
                    Vector3(0f, .009f, FLOOR_FAR_Z + depth * index / 8f)
                grid.addChild(acrossLine)
                val alongLine = ModelEntity(along, material)
                alongLine.components[TransformComponent::class.java]?.position =
                    Vector3(-FLOOR_HALF_WIDTH + width * index / 8f, .009f, FLOOR_CENTER_Z)
                grid.addChild(alongLine)
            }
            return grid
        }
    }
}

private data class LookRay(val origin: Vector3, val rotation: Quat) {
    val forwardX get() = -2f * (rotation.x * rotation.z + rotation.w * rotation.y)
    val forwardZ get() = 2f * (rotation.x * rotation.x + rotation.y * rotation.y) - 1f

    fun isRaisedHand(wrist: Vector3): Boolean {
        val ahead = (wrist.x - origin.x) * forwardX + (wrist.z - origin.z) * forwardZ
        return wrist.y - origin.y in -0.62f..0.45f && ahead in .16f..1.05f
    }

    fun hits(feet: Vector3, height: Float): Boolean {
        val forwardY = -2f * (rotation.y * rotation.z - rotation.w * rotation.x)
        val dx = feet.x - origin.x
        val dy = feet.y + height - origin.y
        val dz = feet.z - origin.z
        val distance = dx * forwardX + dy * forwardY + dz * forwardZ
        return distance > 0f && dx * dx + dy * dy + dz * dz - distance * distance < .48f * .48f
    }
}

private const val FLOOR_CENTER_Z = (FLOOR_FAR_Z + FLOOR_NEAR_Z) / 2f
private const val WALK_METERS_PER_SECOND = .78f

private fun floorTriangles(anchors: Array<PlaneAnchor>): List<FloorTriangle> =
    anchors.asSequence()
        .filter { it.semantics == SemanticLabelType.FLOOR && it.planeOrientation == PlaneOrientation.HORIZONTAL_UPWARD }
        .flatMap { anchor ->
            val rotation = anchor.transform.rotation.toQuat()
            val origin = anchor.transform.position
            val vertices = anchor.vertices.map { vertex ->
                // Rotate the anchor-local vertex before adding its Stage-space origin.
                val tx = 2f * (rotation.y * vertex.z - rotation.z * vertex.y)
                val ty = 2f * (rotation.z * vertex.x - rotation.x * vertex.z)
                val tz = 2f * (rotation.x * vertex.y - rotation.y * vertex.x)
                Vector3(
                    origin.x + vertex.x + rotation.w * tx + rotation.y * tz - rotation.z * ty,
                    origin.y + vertex.y + rotation.w * ty + rotation.z * tx - rotation.x * tz,
                    origin.z + vertex.z + rotation.w * tz + rotation.x * ty - rotation.y * tx,
                )
            }
            anchor.indices.chunked(3).asSequence().mapNotNull { face ->
                if (face.size != 3 || face.any { it !in vertices.indices }) null
                else FloorTriangle(vertices[face[0]], vertices[face[1]], vertices[face[2]])
            }
        }.toList()

internal data class FloorTriangle(val a: Vector3, val b: Vector3, val c: Vector3) {
    fun heightAt(x: Float, z: Float): Float? {
        val area = (b.z - c.z) * (a.x - c.x) + (c.x - b.x) * (a.z - c.z)
        if (abs(area) < .000001f) return null
        val u = ((b.z - c.z) * (x - c.x) + (c.x - b.x) * (z - c.z)) / area
        val v = ((c.z - a.z) * (x - c.x) + (a.x - c.x) * (z - c.z)) / area
        val w = 1f - u - v
        return if (minOf(u, v, w) >= -.0001f) u * a.y + v * b.y + w * c.y else null
    }
}
