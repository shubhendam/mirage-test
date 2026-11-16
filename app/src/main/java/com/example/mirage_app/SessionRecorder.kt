package com.example.mirage_app

import android.graphics.Bitmap
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Dumps every live frame (the exact image sent to Mirage) with its raw result and decision into
 * [directory]. Starting a session wipes the previous one. Writes happen on a background thread.
 */
class SessionRecorder(val directory: File) {

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "session-recorder") }

    fun start(info: JSONObject) = executor.execute {
        directory.deleteRecursively()
        directory.mkdirs()
        write(File(directory, "session.json"), info)
    }

    /** Takes ownership of [image] and recycles it. Keeps only the newest [MAX_FRAMES] frames. */
    fun record(index: Int, image: Bitmap, record: JSONObject) = executor.execute {
        try {
            File(directory, "${name(index)}.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            write(File(directory, "${name(index)}.json"), record)
            if (index > MAX_FRAMES) {
                File(directory, "${name(index - MAX_FRAMES)}.jpg").delete()
                File(directory, "${name(index - MAX_FRAMES)}.json").delete()
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save frame $index", e)
        } finally {
            image.recycle()
        }
    }

    fun close() = executor.shutdown()

    private fun write(file: File, json: JSONObject) {
        try {
            file.writeText(json.toString(2))
        } catch (e: IOException) {
            Log.w(TAG, "Could not write ${file.name}", e)
        }
    }

    private fun name(index: Int) = String.format(Locale.US, "frame_%05d", index)

    private companion object {
        const val TAG = "SessionRecorder"
        const val MAX_FRAMES = 1000
    }
}

fun LiveSettings.toJson(): JSONObject = JSONObject()
    .put("camera_height_m", heightM)
    .put("stop_distance_m", stopDistanceM)
    .put("path_width_m", pathWidthM)

/** Everything needed to replay one live decision offline. */
fun frameRecord(
    index: Int,
    frame: LiveFrame,
    settings: LiveSettings,
    tilt: Tilt?,
    optics: CameraOptics,
    viewWidth: Int,
    viewHeight: Int,
    input: Bitmap,
    objectsRaw: String?,
    voteRaw: String?,
): JSONObject {
    val evaluation = frame.evaluation
    val focalPx = optics.focalPx(viewWidth.toDouble(), viewHeight.toDouble())
    return JSONObject().apply {
        put("frame", index)
        put("time", java.time.Instant.now().toString())
        put("decision", frame.decision.name)
        put("frame_decision", evaluation.decision.name)
        put("reason", evaluation.reason)
        put("detect_ms", frame.detectMillis)
        put("vote_ms", frame.voteMillis ?: JSONObject.NULL)
        put("latency_ms", frame.latencyMillis)
        put("settings", settings.toJson())
        put("tilt", tilt?.let { JSONObject().put("pitch_deg", it.pitchDeg.toDouble()).put("roll_deg", it.rollDeg.toDouble()) } ?: JSONObject.NULL)
        put(
            "view",
            JSONObject()
                .put("width", viewWidth)
                .put("height", viewHeight)
                .put("focal_px", focalPx)
                .put("vertical_fov_deg", Math.toDegrees(2 * kotlin.math.atan(viewHeight / 2.0 / focalPx)))
                .put("optics_from_device", optics.fromDevice),
        )
        put("input", JSONObject().put("width", input.width).put("height", input.height))
        put("assessments", JSONArray(evaluation.assessments.map { it.toJson() }))
        put("mirage_vote", evaluation.vote?.let { vote ->
            JSONObject()
                .put("value", vote.value ?: JSONObject.NULL)
                .put("blocked", vote.blocked)
                .put("clear", vote.clear)
                .put("abstain", vote.abstain)
        } ?: JSONObject.NULL)
        put("vote_streak", frame.voteStreak)
        put("vote_triggered", evaluation.voteTriggered)
        put("error", evaluation.error ?: JSONObject.NULL)
        put("raw_objects", objectsRaw.asJsonOrText())
        put("raw_vote", voteRaw.asJsonOrText())
    }
}

// Keep the engine's exact text when it is not valid JSON (e.g. bare nan), so the dump shows what it sent.
private fun String?.asJsonOrText(): Any = this?.let { runCatching { JSONObject(it) }.getOrDefault(it) } ?: JSONObject.NULL

private fun Assessment.toJson(): JSONObject = JSONObject()
    .put("name", detection.name)
    .put("score", detection.score ?: JSONObject.NULL)
    .put("box", JSONArray(listOf(detection.left, detection.top, detection.right, detection.bottom)))
    .put("has_mask", detection.outlines.isNotEmpty())
    .put("distance_m", distanceM ?: JSONObject.NULL)
    .put("in_path", inPath)
    .put("surface", detection.isSurface)
    .put("blocking", blocking)
