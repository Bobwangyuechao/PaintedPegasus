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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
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
    val palm = PalmSummon()
    private val landing by androidx.compose.runtime.derivedStateOf {
        findLanding()
    }

    fun landingPoint(): Vector3? = landing

    private fun findLanding(): Vector3? {
        if (demo) return HorseSpot.CENTER.position(0f)
        if (!demo && floorTriangles.isEmpty()) return null
        // Prefer a full-body view, then try closer or more distant floor patches.
        for (step in listOf(0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6)) {
            for (x in listOf(0f, .45f, -.45f, .9f, -.9f, 1.35f, -1.35f)) {
                floorPoint(x, -3.5f + .25f * step)?.let { return it }
            }
        }
        return null
    }

    fun roamTo(point: Vector3) { destination = point }
    fun toggleExploration() {
        palm.exploring = !palm.exploring
        if (!palm.exploring) destination = null
    }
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
    var eyeTrackingReady by mutableStateOf(false)
    var handTrackingReady by mutableStateOf(false)
    var touchFeedback by mutableStateOf<String?>(null)
    var waveFeedback by mutableStateOf<String?>(null)
        private set
    var waveTarget: Vector3? = null
        private set
    private var waveDelay = 0f

    fun reactToWave(head: Vector3, forwardX: Float, forwardZ: Float, pet: Pet) {
        palm.exploring = false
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
        if (!palm.busy) palm.begin(false)
        demo = true
        waveTarget = null
        destination = null
    }

    fun startScan() {
        palm.begin(false)
        demo = false
        waveTarget = null
        destination = null
    }

    fun walkTo(spot: HorseSpot) {
        palm.exploring = false
        clearWaveFeedback()
        waveTarget = null
        selected = spot
        spots[spot]?.let { destination = it }
    }

    fun walkTo(point: Vector3) {
        if (palm.busy) return
        palm.exploring = false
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
        palm.begin(false)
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
        eyeTrackingReady = false
        touchFeedback = null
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
        state.touchFeedback = null
        val gaze = EyeTrackingProvider()
        val head = HMDTrackingProvider()
        val hands = HandTrackingProvider()
        val leftWave = HandWaveDetector()
        val rightWave = HandWaveDetector()
        val leftHold = PalmHold()
        val rightHold = PalmHold()
        var handProviderRequested = false
        try {
            head.start()
            var handStartAttempted = false
            var lastHandData = hands.latestData
            var lastHandAt = 0L
            var rightPalm: Vector3? = null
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
                    eyeStarted = runCatching { gaze.start() }.isSuccess
                    if (!eyeStarted) state.requestEyeTracking = false
                }
                state.eyeTrackingReady = eyeStarted && gaze.state == DataProvider.State.STARTED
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
                    if (state.palm.busy) {
                        rightPalm = sample.right?.summoningPalm()?.takeIf {
                            state.palm.phase != PalmPhase.WAITING || view.isRaisedHand(it)
                        }
                    } else {
                        val left = sample.left?.openPalm()
                        val right = sample.right?.openPalm()
                        val leftWaved = leftWave.track(left?.takeIf(view::isRaisedHand), rightX, rightZ, nowMs)
                        val rightWaved = rightWave.track(right?.takeIf(view::isRaisedHand), rightX, rightZ, nowMs)
                        val canTouch = state.ready && !state.moving && state.waveTarget == null
                        val touchLeft = leftHold.update(canTouch && activeScene.reached(view.origin, left), nowMs)
                        val touchRight = rightHold.update(canTouch && activeScene.reached(view.origin, right), nowMs)
                        if (state.ready && (leftWaved || rightWaved) &&
                            (waveAt == null || nowMs - waveAt >= 2_400L)) {
                            lastWaveAt = nowMs
                            state.reactToWave(view.origin, view.forwardX, view.forwardZ, pet)
                        } else if (touchLeft || touchRight) {
                            activeScene.touch(state, if (touchLeft) left else right)
                        }
                    }
                }
                if (state.palm.busy) {
                    activeScene.animatePalm(state, elapsed, rightPalm?.takeIf { nowMs - lastHandAt < 160L },
                        headset?.let { LookRay(it.position, it.rotation) })
                    continue
                }
                state.advanceWave(elapsed)
                state.moving = activeScene.animate(state, elapsed, look)
            }
        } finally {
            gaze.stop()
            state.eyeTrackingReady = false
            if (handProviderRequested) hands.stop()
            state.handTrackingReady = false
            head.stop()
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize().pointerInput(context, scene) {
            detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { event ->
                if (state.palm.busy) return@detectSpatialTapGesture
                val activeScene = scene ?: return@detectSpatialTapGesture
                if (event.targetEntity === activeScene.petHitTarget) {
                    activeScene.touch(state)
                } else if (event.targetEntity === activeScene.floorHitTarget) {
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
    val petHitTarget: Entity,
    private val shadow: ContactShadow,
    private val trail: InkTrail,
    private val horse: Entity,
    private val animator: PetAnimator,
    private val hoofAudio: HoofAudio?,
    private val voice: PetVoice,
    private val pet: Pet,
) {
    private var tripLength = 0f
    private var position: Vector3? = null
    private var yaw = 0f
    private var speed = 0f
    private var floatTime = 0f
    private var wasWalking = false
    private var approaching = false
    private val attention = Attention()
    private var touchTime = 0f
    private var orbitCenter: Vector3? = null
    private var drawnTriangles = emptyList<FloorTriangle>()

    fun resetHorse() {
        poseHeld = false
        voice.reset()
        tripLength = 0f
        hoofAudio?.stop()
        wasWalking = false
        approaching = false
        speed = 0f
        floatTime = 0f
        touchTime = 0f
        orbitCenter = null
        attention.reset()
        trail.reset()
        shadow.hide()
        animator.reset()
        position = null
        yaw = 0f
        horse.enabled = false
    }

    fun destroy() {
        voice.close()
        hoofAudio?.close()
        root.destroy()
        trail.close()
        shadow.close()
        animator.release()
    }

    fun reached(eye: Vector3, palm: Vector3?): Boolean {
        val at = position ?: return false
        if (palm == null) return false
        val rad = Math.toRadians(yaw.toDouble()).toFloat()
        val forward = when (pet) {
            Pet.HORSE -> .43f
            Pet.DOG -> .17f
            Pet.CAT -> .15f
            Pet.DRAGON -> .45f
        }
        val face = Vector3(at.x + sin(rad) * forward, at.y + pet.lookHeight, at.z + cos(rad) * forward)
        val radius = if (pet == Pet.HORSE || pet == Pet.DRAGON) .29f else .17f
        return reachesPet(eye, palm, face, radius)
    }

    fun touch(state: RoomPlacementState, palm: Vector3? = null) {
        if (position == null || state.moving || state.waveTarget != null || touchTime > 0f) return
        state.clearWaveFeedback()
        attention.reset()
        touchTime = 1.8f
        orbitCenter = palm
        animator.touch()
        voice.respond(floatTime)
        state.touchFeedback = when (pet) {
            Pet.HORSE -> "青霆低下头，向你靠近"
            Pet.CAT -> "橘月蹭了蹭你"
            Pet.DOG -> "栗栗抬起爪子，和你击掌"
            Pet.DRAGON -> if (palm != null) "苍芽绕着掌心飞舞" else "苍芽探头向你问好"
        }
    }

    fun showFloor(state: RoomPlacementState) {
        if (state.palm.busy) {
            floorHitTarget.enabled = false
            petHitTarget.enabled = false
            demoGrid.enabled = false
            floorOutline.enabled = false
            rings.values.forEach { it.enabled = false }
            destinationRing.enabled = false
            return
        }
        petHitTarget.enabled = true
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

    private var simulatedEye: Vector3? = null
    private var poseHeld = false
    private val seal by lazy { PalmSeal(root) }
    private var wanderDelay = 2f
    private var wanderStep = 0

    fun animatePalm(state: RoomPlacementState, dt: Float, hand: Vector3?, view: LookRay?) {
        val ritual = state.palm
        val currentEye = view?.origin ?: Vector3(0f, 1.55f, 0f)
        if (!ritual.simulate || ritual.anchor == null) simulatedEye = currentEye
        val eye = if (ritual.simulate) simulatedEye ?: currentEye else currentEye
        val forwardX = view?.forwardX ?: 0f
        val forwardZ = view?.forwardZ ?: -1f
        val mock = Vector3(eye.x + forwardX * .78f, eye.y - .15f, eye.z + forwardZ * .78f)
        val previous = ritual.phase
        val floor = if (previous == PalmPhase.JUMP) ritual.landing else state.landingPoint()
        ritual.advance(dt, hand, mock, floor)
        // Continue checking the floor, but keep the whole miniature and its seal
        // at the last rendered pose until the user explicitly releases them.
        if (poseHeld) {
            if (ritual.holdingSimulation) return
            animator.resumeIdlePose()
            poseHeld = false
        }
        floatTime += dt
        if (ritual.phase == PalmPhase.WAITING) {
            if (horse.enabled) horse.enabled = false
            seal.hide()
            return
        }
        val palm = requireNotNull(ritual.anchor)
        val start = Vector3(palm.x, palm.y + .018f, palm.z)
        val jumping = ritual.phase == PalmPhase.JUMP || ritual.phase == PalmPhase.LANDED
        val birth = if (ritual.phase == PalmPhase.FORMING) ritual.time else 1.25f
        val jump = if (jumping) (ritual.time / 1.12f).coerceIn(0f,1f) else 0f
        val t = smoothStep(jump)
        val growth = smoothStep((jump-.18f)/.82f)
        seal.draw(start, floatTime, smoothStep(birth/.38f) * (1f - smoothStep(jump/.36f)))
        val size = smoothStep((birth-.25f)/.88f)
        if (size <= .01f) return
        val mini = (.084f / pet.lookHeight).coerceIn(.08f,.23f)
        val scale = pet.roomScale * size * (mini + (1f-mini)*growth)
        val at = blendPoint(start, ritual.landing ?: start, t)
        val rise = 4f*jump*(1f-jump)*.32f
        val lift = if (pet == Pet.DRAGON) .094f * scale / pet.roomScale else 0f
        val feet = Vector3(at.x, at.y + rise + lift, at.z)
        val glance = smoothStep((birth-.68f)/.55f)
        yaw = palmYaw(yaw, feet, eye, glance, t)
        val tilt = -6f * glance * (1f-t)
        horse.components[TransformComponent::class.java]?.apply {
            position = root.convertPositionFrom(feet, null)
            scaleVector = Vector3(scale, scale, scale)
            eulerAngles = EulerAngles(yaw = yaw, pitch = tilt)
        }
        if (!horse.enabled) horse.enabled = true
        if (ritual.holdingSimulation) {
            animator.holdIdlePose()
            poseHeld = true
        } else {
            if (!ritual.simulate && previous == PalmPhase.FORMING && ritual.phase == PalmPhase.HELD) {
                animator.look(eye.x < at.x)
            }
            animator.rest(dt)
        }
        if (ritual.phase == PalmPhase.LANDED) {
            position = ritual.landing
            animator.arrive()
            voice.greet(floatTime)
            wanderDelay = 2.2f
        }
    }

    private fun explore(state: RoomPlacementState, at: Vector3, dt: Float) {
        if (!state.palm.exploring || state.waveTarget != null || touchTime > 0f) return
        val goal = state.destination
        if (goal != null && hypot(at.x-goal.x, at.z-goal.z) > .018f) {
            if (state.floorPoint(goal.x, goal.z) != null) return
            state.roamTo(at)
        }
        wanderDelay -= dt
        if (wanderDelay > 0f) return
        wanderDelay = 3.5f
        repeat(12) {
            val angle = (++wanderStep) * 2.4f
            val x = at.x + .83f * cos(angle)
            val z = at.z + .83f * sin(angle)
            if (state.demo && (z > -2.85f || z < -4.6f || x < -.45f)) return@repeat
            val next = state.floorPoint(x,z) ?: return@repeat
            if ((1..8).all { i ->
                    val p = blendPoint(at, next, i/8f)
                    state.floorPoint(p.x,p.z)?.let { abs(it.y-at.y) < .06f } == true
                }) {
                state.roamTo(next)
                return
            }
        }
    }

    fun animate(state: RoomPlacementState, elapsed: Float, look: LookRay?): Boolean {
        val at = position ?: (state.spots[HorseSpot.CENTER] ?: state.spots.values.firstOrNull()
            ?: state.destination ?: return false)
        explore(state, at, elapsed)
        val goal = state.destination ?: at
        val dx = goal.x - at.x
        val dz = goal.z - at.z
        val distance = hypot(dx, dz)
        val walking = distance > .018f
        val isDragon = pet == Pet.DRAGON
        val gaitSpeed = if (pet == Pet.HORSE) WALK_METERS_PER_SECOND else pet.gaitMetersPerSecond * pet.roomScale
        val heading = Math.toDegrees(atan2(dx, dz).toDouble()).toFloat()
        val angle = shortestTurn(heading - yaw)
        val wave = state.waveTarget
        val maxTurn = if (isDragon) 95f else 142f
        val turning = walking && abs(angle) > 8f
        if (walking || wave != null) {
            attention.reset()
            if (touchTime > 0f) {
                touchTime = 0f
                state.touchFeedback = null
            }
            val delta = if (wave != null) turnTo(at, wave) else angle
            yaw += delta.coerceIn(-maxTurn * elapsed, maxTurn * elapsed)
        }

        // Slow down first on sharp turns and approach the last footfall at zero velocity.
        val alignment = (1f - abs(angle) / 90f).coerceIn(0f, 1f)
        val stoppingSpeed = kotlin.math.sqrt(2f * 1.05f * distance)
        val limit = minOf(gaitSpeed * pet.walkSpeedMultiplier * alignment, stoppingSpeed)
        val acceleration = (if (isDragon) .55f else 1.15f) * elapsed
        speed = if (walking) minOf(speed + acceleration, limit) else 0f
        val step = minOf(distance, speed * elapsed)
        val next = if (step > 0f) {
            val rad = Math.toRadians(yaw.toDouble()).toFloat()
            val x = at.x + sin(rad) * step
            val z = at.z + cos(rad) * step
            state.floorPoint(x, z) ?: state.floorPoint(at.x + dx * step / distance, at.z + dz * step / distance) ?: at
        } else at
        val travelled = hypot(next.x - at.x, next.z - at.z)
        voice.update(floatTime)
        tripLength += travelled
        val stepping = travelled > 0f
        val moving = stepping || turning
        position = next
        trail.advance(elapsed, travelled, next, yaw)

        if (stepping != wasWalking) {
            if (stepping) hoofAudio?.start(if (isDragon) .82f else 1f) else hoofAudio?.stop()
            wasWalking = stepping
        }
        if (moving) {
            approaching = true
            val ratio = speed / gaitSpeed
            val rate = if (isDragon) .65f + .35f * ratio else ratio.coerceAtLeast(if (turning) .45f else .18f)
            animator.move(rate)
        } else {
            if (approaching && !walking && wave == null) {
                animator.arrive()
                if (tripLength >= .18f) voice.greet(floatTime)
            }
            if (!walking) tripLength = 0f
            approaching = false
            val hit = look != null && wave == null && touchTime <= 0f && look.hits(next, pet.lookHeight)
            val delta = if (hit) turnTo(next, requireNotNull(look).origin) else 0f
            if (attention.update(hit, elapsed)) animator.look(delta >= 0f)
            yaw += attention.bodyTurn(delta, elapsed)
            animator.rest(elapsed)
        }
        if (touchTime > 0f) {
            touchTime = (touchTime - elapsed).coerceAtLeast(0f)
            if (touchTime == 0f) state.touchFeedback = null
        }
        floatTime += elapsed
        placeModel(next, angle, stepping)
        return moving
    }

    private fun turnTo(at: Vector3, target: Vector3) = shortestTurn(headingTo(at, target) - yaw)

    private fun placeModel(next: Vector3, angle: Float, stepping: Boolean) {
        val isDragon = pet == Pet.DRAGON
        var lift = if (isDragon) .094f + .025f * sin(floatTime * 2.6f) else 0f
        var x = next.x
        var z = next.z
        var facing = yaw
        var scale = pet.roomScale
        var shade = if (isDragon) .46f else 1f
        val palm = orbitCenter
        if (isDragon && palm != null && touchTime > 0f) {
            // The orbit starts and ends at the same ground anchor, even if the hand leaves view.
            val phase = 1f - touchTime / 1.8f
            val blend = smoothStep(minOf(phase, 1f - phase) / .34f)
            val spin = 2f * Math.PI.toFloat() * smoothStep((phase - .18f) / .64f)
            x += (palm.x + .115f * cos(spin) - x) * blend
            z += (palm.z - .12f + .075f * sin(spin) - z) * blend
            lift += (palm.y + .04f - next.y - lift) * blend
            facing -= Math.toDegrees(spin.toDouble()).toFloat()
            scale += (.095f - scale) * blend
            shade *= 1f - blend
        }
        horse.components[TransformComponent::class.java]?.apply {
            position = root.convertPositionFrom(Vector3(x, next.y + lift, z), null)
            val roll = if (isDragon && stepping) (angle * -.075f).coerceIn(-6f, 6f) else 0f
            eulerAngles = EulerAngles(yaw = facing, roll = roll)
            scaleVector = Vector3(scale, scale, scale)
        }
        if (!horse.enabled) horse.enabled = true
        shadow.place(root.convertPositionFrom(Vector3(next.x, next.y + .004f, next.z), null), yaw, shade)
    }

    companion object {
        suspend fun create(pet: Pet, ink: Int): RoomHorseScene {
            val horse = Entity.loadSuspend("asset://${pet.modelPath}")
            horse.components[TransformComponent::class.java]?.scaleVector = Vector3(pet.roomScale, pet.roomScale, pet.roomScale)
            val skeleton = horse.findSkinnedMeshEntity().first()
            val petHitTarget = Entity().apply {
                val height = pet.lookHeight / pet.roomScale
                components.set(CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(Vector3(height * .68f, height * 1.16f, height * 1.2f))),
                    physicsMaterial = PhysicsMaterialResource(),
                ))
                components.set(InteractableComponent())
                components[TransformComponent::class.java]?.position = Vector3(0f, height * .58f, 0f)
            }
            horse.addChild(petHitTarget)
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
            val hoofAudio = HoofAudio.load(horse, pet, "walk")
            return RoomHorseScene(
                root, hitTarget, demoGrid, floorOutline, outlineMaterial, rings, destination, petHitTarget,
                ContactShadow(root, pet, pet.roomScale), InkTrail(root, pet, ink), horse,
                PetAnimator(pet, skeleton), hoofAudio, PetVoice.load(horse, pet, interactive = true), pet,
            )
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

internal fun shortestTurn(delta: Float) = ((delta % 360f + 540f) % 360f) - 180f

private fun headingTo(at: Vector3, target: Vector3) =
    Math.toDegrees(atan2(target.x - at.x, target.z - at.z).toDouble()).toFloat()

internal fun palmYaw(previous: Float, feet: Vector3, eye: Vector3, glance: Float, jumpBlend: Float): Float {
    val target = headingTo(feet, eye) + (44f - 21f * glance) * (1f - jumpBlend)
    // Keep an absolute orientation continuous across the +/-180 degree boundary.
    return previous + shortestTurn(target - previous)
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
