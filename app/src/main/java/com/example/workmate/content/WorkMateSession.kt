package com.example.workmate.content

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class PaintStroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float)
data class BrushColor(val name: String, val argb: Int)
private data class TraceGroup(val strokeCount: Int, val anchorCount: Int, val closedOutline: Boolean)
private const val DEFAULT_BRUSH_ARGB = 0xFF262626.toInt()

val BRUSH_COLORS = listOf(
    BrushColor("紫色", 0xFF7656BE.toInt()), // design-style: fixed-figma-color brush-violet
    BrushColor("黑色", DEFAULT_BRUSH_ARGB), // design-style: fixed-figma-color brush-charcoal
    BrushColor("红色", 0xFFE84A5F.toInt()), // design-style: fixed-figma-color brush-red
    BrushColor("蓝色", 0xFF2F80ED.toInt()), // design-style: fixed-figma-color brush-blue
    BrushColor("绿色", 0xFF36A269.toInt()), // design-style: fixed-figma-color brush-green
    BrushColor("橙色", 0xFFF3A43B.toInt()), // design-style: fixed-figma-color brush-orange
)

/**
 * Single source of truth for the motion presets shown in the settings panel and
 * consumed by the 3D scene. Keeping the option values and their mapping here
 * prevents the "UI offers a value that playback never reads" drift.
 */
object HorseMotionConfig {
    const val SPEED_RELAXED = 0.16f
    const val SPEED_BRISK = 0.30f

    const val DEFAULT_SPEED = SPEED_RELAXED

    /** Gait animation playback rate; 1f is the authored speed. */
    fun playbackRate(speed: Float): Float = lerp(0.95f, 1.35f, speedFraction(speed))

    /** Seconds taken to approach from the portal to the viewer. The horse now
     * covers a longer stretch, so allow more time to keep the canter unhurried. */
    fun approachDuration(speed: Float): Float = lerp(2.9f, 1.7f, speedFraction(speed))

    private fun speedFraction(speed: Float): Float =
        ((speed - SPEED_RELAXED) / (SPEED_BRISK - SPEED_RELAXED)).coerceIn(0f, 1f)

    private fun lerp(start: Float, end: Float, t: Float): Float = start + (end - start) * t
}

class WorkMateSession {
    internal var openingFinished by mutableStateOf(false)
    internal val roomPlacement = RoomPlacementState()
    val drawingPrimaryColor: BrushColor?
        get() {
            val lengths = strokes.groupingBy { it.color }.fold(0f) { total, stroke ->
                total + stroke.points.zipWithNext().sumOf { (a, b) ->
                    kotlin.math.hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble())
                }.toFloat()
            }
            val primary = lengths.maxByOrNull { it.value }?.key
            return BRUSH_COLORS.firstOrNull { it.argb == primary }
        }

    var brushSize by mutableStateOf(10f)
        private set
    var brushColor by mutableStateOf(DEFAULT_BRUSH_ARGB)
        private set
    var runSpeed by mutableStateOf(HorseMotionConfig.DEFAULT_SPEED)
        private set
    var isTransformed by mutableStateOf(false)
        private set
    var isEntranceComplete by mutableStateOf(false)
        private set
    var isHorseArrived by mutableStateOf(false)
        private set
    private var draftClosed by mutableStateOf(false)
    private var replay by mutableStateOf<AlbumDrawing?>(null)
    internal var albumOpen by mutableStateOf(false)
        private set
    internal val isAlbumReplay get() = replay != null
    internal val air = AirDrawing()
    internal var airResult by mutableStateOf<List<PaintStroke>?>(null)
        private set
    val isOutlineClosed get() = isAlbumReplay || airResult != null || draftClosed

    internal fun summonAir(points: List<PaintStroke>) {
        if (points.isEmpty() || isTransformed || hasPendingSummon) return
        airResult = points
        hasPendingSummon = true
    }
    internal var hasPendingSummon by mutableStateOf(false)
        private set
    // Use immutable snapshots rather than SnapshotStateList here. WorkMateSession
    // is created from SpatialApplication.onCreate; SnapshotStateList's persistent
    // collection initialization blocked the emulator's startup thread long enough
    // to trigger an ANR before the first window appeared.
    private var draftStrokes by mutableStateOf(emptyList<PaintStroke>())
    val strokes get() = replay?.strokes ?: airResult ?: draftStrokes
    var guideIndices by mutableStateOf(emptyList<Int>())
        private set
    private var traceGroups by mutableStateOf(emptyList<TraceGroup>())

    private var draftPet by mutableStateOf(Pet.HORSE)
    val pet get() = replay?.pet ?: draftPet

    internal fun openAlbum() {
        if (!isTransformed && !hasPendingSummon) albumOpen = true
    }

    internal fun closeAlbum() {
        albumOpen = false
    }

    // A saved work only shadows the canvas. Returning restores the original undo history too.
    internal fun replayDrawing(drawing: AlbumDrawing) {
        if (!albumOpen || isTransformed || hasPendingSummon) return
        replay = drawing
        albumOpen = false
        hasPendingSummon = true
    }

    fun choosePet(selection: Pet) {
        if (isTransformed || albumOpen || isAlbumReplay || pet == selection) return
        clearDrawing()
        draftPet = selection
    }

    fun chooseBrushSize(size: Float) { brushSize = size.coerceIn(2f, 24f) }
    fun chooseBrushColor(color: Int) {
        if (BRUSH_COLORS.any { it.argb == color }) brushColor = color
    }
    fun chooseRunSpeed(speed: Float) {
        runSpeed = speed.coerceIn(HorseMotionConfig.SPEED_RELAXED, HorseMotionConfig.SPEED_BRISK)
    }
    /** Snap to the contour and follow the direction established by the second point. */
    fun addGuidePoint(index: Int, guide: List<Pair<Float, Float>>): Boolean {
        if (albumOpen || isOutlineClosed || index !in guide.indices) return false

        if (guideIndices.isEmpty()) {
            guideIndices = listOf(index)
            draftStrokes = listOf(PaintStroke(listOf(guide[index]), brushColor, brushSize))
            traceGroups = traceGroups + TraceGroup(strokeCount = 1, anchorCount = 1, closedOutline = false)
            return true
        }

        val last = guideIndices.last()
        val forwardSteps = (index - last + guide.size) % guide.size
        val direction = if (guideIndices.size > 1) traceDirection(guide.size)
            else if (forwardSteps <= guide.size / 2) 1 else -1
        val steps = ((index - last) * direction + guide.size) % guide.size
        if (steps == 0 || steps > guide.size / 2) return false

        var addedStrokes = 0
        var addedAnchors = 0
        var closed = false
        for (step in 1..steps) {
            val next = (last + step * direction + guide.size) % guide.size
            val previousPoint = guide[guideIndices.last()]
            draftStrokes = draftStrokes + PaintStroke(listOf(previousPoint, guide[next]), brushColor, brushSize)
            guideIndices = guideIndices + next
            addedStrokes++
            addedAnchors++
            if (next == guideIndices.first()) {
                draftClosed = true
                hasPendingSummon = true
                closed = true
                break
            }
        }
        if (addedStrokes == 0) return false
        traceGroups = traceGroups + TraceGroup(addedStrokes, addedAnchors, closed)
        return true
    }

    private fun traceDirection(contourSize: Int): Int =
        if (guideIndices[1] == (guideIndices[0] + 1) % contourSize) 1 else -1

    fun nextGuideIndex(contourSize: Int): Int? =
        if (isOutlineClosed || guideIndices.size < 2) null
        else (guideIndices.last() + traceDirection(contourSize) + contourSize) % contourSize

    fun undo() {
        if (albumOpen || isAlbumReplay || traceGroups.isEmpty()) return
        val group = traceGroups.last()
        traceGroups = traceGroups.dropLast(1)
        draftStrokes = draftStrokes.dropLast(group.strokeCount)
        guideIndices = guideIndices.dropLast(group.anchorCount.coerceAtMost(guideIndices.size))
        if (group.closedOutline) {
            draftClosed = false
            hasPendingSummon = false
        }
    }

    fun clearDrawing() {
        if (albumOpen || isAlbumReplay) return
        draftStrokes = emptyList()
        guideIndices = emptyList()
        traceGroups = emptyList()
        draftClosed = false
        hasPendingSummon = false
    }

    internal fun summonCompletedDrawing(): Boolean {
        if (!hasPendingSummon || !isOutlineClosed || isTransformed) return false
        hasPendingSummon = false
        isEntranceComplete = false
        isHorseArrived = false
        isTransformed = true
        return true
    }
    fun finishEntrance() { isEntranceComplete = true }
    fun finishHorseArrival() { isHorseArrived = true }
    fun redraw() {
        // A replay or spatial sketch can have an unrelated canvas draft underneath.
        if (!isAlbumReplay && airResult == null) clearDrawing()
        airResult = null
        albumOpen = isAlbumReplay
        replay = null
        isEntranceComplete = false
        isHorseArrived = false
        isTransformed = false
    }
}
