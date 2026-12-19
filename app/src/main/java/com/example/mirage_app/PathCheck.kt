package com.example.mirage_app

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

enum class Decision { Go, Stop, Unsure }

/** [minScore]: objects Mirage is less sure of than this are shown but never cause STOP. */
data class LiveSettings(
    val heightM: Double = 1.5,
    val stopDistanceM: Double = 2.0,
    val pathWidthM: Double = 0.8,
    val minScore: Double = 0.45,
)

/**
 * One Mirage object. The box and the mask [outlines] (flat x, y lists) are normalised to 0..1 of the
 * analysed frame; [outlines] is empty when the engine sent no mask.
 */
data class Detection(
    val name: String,
    val score: Double?,
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val outlines: List<DoubleArray> = emptyList(),
) {
    /**
     * Floors, mats, roads and similar flat things are what we walk on, not obstacles. Judged by the last
     * word, the noun: "woven mat" and "wooden floor" are surfaces, "floor lamp" and "street sign" are not.
     */
    val isSurface: Boolean
        get() = name.lowercase(Locale.ROOT).split(NON_LETTERS).lastOrNull { it.isNotEmpty() }
            ?.let { it in SURFACE_WORDS || it.removeSuffix("s") in SURFACE_WORDS } == true

    /**
     * Where the object meets the floor, as normalised (x, y) points: the lowest mask edge in each of
     * [columns] slices across the box, or the box's bottom corners without a mask. A box alone is a poor
     * footprint for slanted things like side walls: its bottom corner reaches into the path when the wall doesn't.
     */
    fun floorContacts(columns: Int = CONTACT_COLUMNS): List<Pair<Double, Double>> {
        if (outlines.isEmpty()) return listOf(left to bottom, right to bottom)
        return (0 until columns).mapNotNull { i ->
            val x = left + (right - left) * (i + 0.5) / columns
            var lowest: Double? = null
            for (outline in outlines) {
                val points = outline.size / 2
                for (p in 0 until points) {
                    val ax = outline[2 * p]
                    val ay = outline[2 * p + 1]
                    val bx = outline[(2 * p + 2) % outline.size]
                    val by = outline[(2 * p + 3) % outline.size]
                    if ((ax <= x && x < bx) || (bx <= x && x < ax)) {
                        val y = ay + (x - ax) * (by - ay) / (bx - ax)
                        lowest = maxOf(lowest ?: y, y)
                    }
                }
            }
            lowest?.let { x to min(it, 1.0) }
        }
    }
}

/**
 * [distanceM] is the ground distance to the nearest floor contact inside the walking path (null if none
 * is in the path); [contacts] are the floor contacts used, for drawing. [zonePoints] counts contacts inside
 * the stop zone (in the path and nearer than the stop distance). [ignoredBecause] says why an object that
 * reached the zone still doesn't cause STOP: "floor", "low score" or "edge" (only grazes the zone).
 */
data class Assessment(
    val detection: Detection,
    val distanceM: Double?,
    val inPath: Boolean,
    val blocking: Boolean,
    val contacts: List<Pair<Double, Double>> = emptyList(),
    val zonePoints: Int = 0,
    val ignoredBecause: String? = null,
)

/**
 * Mirage's answer to the `path_ahead` form field. Mirage scores every choice plus "-" (abstain);
 * [value] is null when it abstains.
 */
data class MirageVote(val value: String?, val blocked: Double, val clear: Double, val abstain: Double)

data class FrameEvaluation(
    val decision: Decision,
    val reason: String,
    val assessments: List<Assessment> = emptyList(),
    val vote: MirageVote? = null,
    /** True when [decision] is STOP only because of the [VoteTrigger]. */
    val voteTriggered: Boolean = false,
    val error: String? = null,
    /** Ground distance seen at the bottom edge of the frame, from the height and tilt; null if not computed. */
    val viewStartsM: Double? = null,
)

/**
 * Flat-ground pinhole model: a camera [heightM] above the floor, pitched [pitchDeg] below the horizon,
 * looking at a [width]×[height] image with the principal point at its centre.
 */
class GroundModel(
    private val heightM: Double,
    pitchDeg: Double,
    private val focalPx: Double,
    val width: Double,
    val height: Double,
) {
    private val pitch = Math.toRadians(pitchDeg)
    private val cx = width / 2
    private val cy = height / 2

    /** Ground distance seen at image row [v], or null if that row is at or above the horizon. */
    fun distanceAtRow(v: Double): Double? {
        // Past straight down (steep tilt, bottom rows) the ray would hit the floor behind the camera; call it 0.
        val belowHorizon = min(pitch + atan((v - cy) / focalPx), Math.PI / 2 - 1e-3)
        return if (belowHorizon <= 0.0) null else heightM / tan(belowHorizon)
    }

    fun rowAt(distanceM: Double): Double = cy + focalPx * tan(atan(heightM / distanceM) - pitch)

    fun columnAt(lateralM: Double, distanceM: Double): Double = cx + focalPx * lateralM / depth(distanceM)

    /** Sideways offset in metres (right positive) of image column [u] on the ground at [distanceM]. */
    fun lateralAt(u: Double, distanceM: Double): Double = (u - cx) * depth(distanceM) / focalPx

    private fun depth(distanceM: Double) = distanceM * cos(pitch) + heightM * sin(pitch)
}

/**
 * Objects only (fewer generated tokens) with mask outlines for the floor contacts.
 * Low `conf` on purpose: a false STOP is a nuisance, a missed obstacle is not.
 */
val LIVE_OBJECT_OPTIONS: String = JSONObject()
    .put("sections", JSONArray(listOf("objects")))
    .put("fields", JSONArray(listOf("bbox", "score", "mask")))
    .put("mask_format", "polygons")
    .put("conf", LIVE_MIN_SCORE)
    .toString()

/** The vote needs its own call: when `form` is present the engine returns only the form, no objects. */
val VOTE_OPTIONS: String = JSONObject()
    .put("form", JSONObject().put(VOTE_FIELD, JSONObject().put("enum", JSONArray(listOf("clear", "blocked")))))
    .toString()

/**
 * STOP when any non-surface object stands in the walking path closer than the stop distance.
 * Returns UNSURE instead of GO whenever the frame can't support the decision.
 */
fun evaluateFrame(
    json: String,
    width: Int,
    height: Int,
    tilt: Tilt?,
    optics: CameraOptics,
    settings: LiveSettings,
): FrameEvaluation {
    val root = parseMirageJson(json)
    val detections = parseDetections(root)
    val unassessed = detections.map { Assessment(it, distanceM = null, inPath = false, blocking = false) }

    fun unsure(reason: String) = FrameEvaluation(Decision.Unsure, reason, unassessed)
    if (tilt == null) return unsure("Waiting for the tilt sensor")
    if (abs(tilt.rollDeg) > MAX_ROLL_DEG) return unsure("Hold the phone upright (leaning ${tilt.rollDeg.roundToInt()}°)")
    if (tilt.pitchDeg < MIN_PITCH_DEG) return unsure("Tilt the phone down (${tilt.pitchDeg.roundToInt()}°)")
    if (tilt.pitchDeg > MAX_PITCH_DEG) return unsure("Tilt the phone up (${tilt.pitchDeg.roundToInt()}°)")

    val w = width.toDouble()
    val h = height.toDouble()
    val ground = GroundModel(settings.heightM, tilt.pitchDeg.toDouble(), optics.focalPx(w, h), w, h)
    val nearestVisible = ground.distanceAtRow(h)
    if (nearestVisible == null || nearestVisible > settings.stopDistanceM) {
        return unsure("Tilt down: view starts ${nearestVisible?.let(::meters) ?: "beyond the horizon"} ahead")
            .copy(viewStartsM = nearestVisible)
    }

    val assessments = detections.map { assess(it, ground, settings) }
    val blocker = assessments.filter { it.blocking }.minByOrNull { it.distanceM ?: 0.0 }
    return if (blocker != null) {
        FrameEvaluation(
            Decision.Stop,
            "${blocker.detection.name} ${blocker.distanceM?.let(::meters)} ahead",
            assessments,
            viewStartsM = nearestVisible,
        )
    } else {
        FrameEvaluation(Decision.Go, "Clear for ${meters(settings.stopDistanceM)}", assessments, viewStartsM = nearestVisible)
    }
}

/** Parses the result of a [VOTE_OPTIONS] call; null if the form is missing. */
fun parseVote(json: String): MirageVote? {
    val field = parseMirageJson(json).optJSONObject("form")?.optJSONObject(VOTE_FIELD) ?: return null
    val probabilities = field.optJSONObject("probabilities") ?: return null
    fun probability(choice: String) = probabilities.optDouble(choice).takeUnless { it.isNaN() } ?: 0.0
    return MirageVote(
        value = field.optNonBlank("value"),
        blocked = probability("blocked"),
        clear = probability("clear"),
        abstain = probability("-"),
    )
}

/**
 * Forces STOP when Mirage's `blocked` probability stays at or above [threshold] for [frames] frames in a row.
 * In the first field test it fired on doors close ahead but stayed low facing a plain wall, so it only adds STOPs.
 */
class VoteTrigger(private val threshold: Double = 0.77, val frames: Int = 3) {
    var streak = 0
        private set

    fun reset() {
        streak = 0
    }

    /** Pass null when there is no vote this frame; returns true when the vote should force STOP. */
    fun update(blocked: Double?): Boolean {
        streak = if (blocked != null && blocked >= threshold) streak + 1 else 0
        return streak >= frames
    }
}

/** STOP takes effect at once; GO needs [clearFrames] clear frames in a row. */
class DecisionFilter(private val clearFrames: Int = 2) {
    private var current = Decision.Unsure
    private var clearStreak = 0

    fun reset() {
        current = Decision.Unsure
        clearStreak = 0
    }

    fun update(frame: Decision): Decision {
        if (frame == Decision.Go) {
            clearStreak++
            if (clearStreak >= clearFrames) current = Decision.Go
        } else {
            clearStreak = 0
            current = frame
        }
        return current
    }
}

fun meters(value: Double): String = String.format(Locale.US, "%.1f m", value)

// An object is in the path when any of its floor contacts lands inside the corridor; the nearest such
// contact gives the distance. It blocks when enough contacts land inside the stop zone and it isn't a
// surface or a low-confidence detection.
private fun assess(detection: Detection, ground: GroundModel, settings: LiveSettings): Assessment {
    val half = settings.pathWidthM / 2
    val contacts = detection.floorContacts()
    val inPath = contacts.mapNotNull { (x, y) ->
        ground.distanceAtRow(y * ground.height)?.takeIf { abs(ground.lateralAt(x * ground.width, it)) <= half }
    }
    val zonePoints = inPath.count { it <= settings.stopDistanceM }
    // Without a mask there are only the two bottom corners, so one is enough.
    val needed = if (detection.outlines.isEmpty()) 1 else MIN_ZONE_POINTS
    val ignoredBecause = when {
        zonePoints == 0 -> null
        detection.isSurface -> "floor"
        // A null (NaN) score is kept: dropping it could hide a real obstacle.
        detection.score != null && detection.score < settings.minScore -> "low score"
        zonePoints < needed -> "edge"
        else -> null
    }
    return Assessment(
        detection,
        distanceM = inPath.minOrNull(),
        inPath = inPath.isNotEmpty(),
        blocking = zonePoints > 0 && ignoredBecause == null,
        contacts = contacts,
        zonePoints = zonePoints,
        ignoredBecause = ignoredBecause,
    )
}

// Boxes are [x1, y1, x2, y2] and masks lists of flat [x, y, ...] polygons, all on a 0-1000 scale of the
// input image. A box with a null (NaN) score is kept: dropping it would hide a possible obstacle.
private fun parseDetections(root: JSONObject): List<Detection> =
    root.optJSONArray("objects").orEmpty().mapNotNull { item ->
        val box = item.optJSONArray("bbox")?.takeIf { it.length() >= 4 } ?: return@mapNotNull null
        fun edge(i: Int) = (box.optDouble(i) / 1000.0).coerceIn(0.0, 1.0)
        Detection(
            name = item.optString("name", "?"),
            score = item.optDouble("score").takeUnless { it.isNaN() },
            left = edge(0),
            top = edge(1),
            right = edge(2),
            bottom = edge(3),
            outlines = item.optJSONArray("mask").polygons(),
        )
    }

private fun JSONArray?.polygons(): List<DoubleArray> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { i ->
        val polygon = optJSONArray(i) ?: return@mapNotNull null
        if (polygon.length() < 6) return@mapNotNull null
        DoubleArray(polygon.length() / 2 * 2) { polygon.optDouble(it) / 1000.0 }.takeIf { array -> array.none { it.isNaN() } }
    }
}

private const val VOTE_FIELD = "path_ahead"
private const val LIVE_MIN_SCORE = 0.3
private const val MIN_PITCH_DEG = 5f
private const val MAX_PITCH_DEG = 80f
private const val MAX_ROLL_DEG = 25f
private const val CONTACT_COLUMNS = 48

/** Floor contacts (of [CONTACT_COLUMNS] across the box) that must reach the stop zone; fewer is a graze. */
const val MIN_ZONE_POINTS = 3
private val NON_LETTERS = Regex("[^a-z]+")
/** Safe words: flat things on the floor that never cause STOP (plurals match too). */
val SURFACE_WORDS = setOf(
    // floors
    "floor", "flooring", "floorboard", "ground", "tile", "parquet", "laminate", "hardwood", "linoleum", "concrete",
    // floor coverings
    "carpet", "carpeting", "rug", "mat", "doormat", "blanket",
    // outdoors
    "road", "street", "sidewalk", "pavement", "footpath", "path", "pathway", "walkway", "driveway", "crosswalk",
    "crossing", "asphalt", "tarmac", "gravel", "cobblestone", "paving", "grass", "lawn", "turf", "dirt", "soil",
    "mud", "sand", "snow", "leaves",
    // light and marks on the floor
    "shadow", "reflection", "sunlight", "glare", "stain", "marking",
)
