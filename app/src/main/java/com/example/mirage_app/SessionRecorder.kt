package com.example.mirage_app

import android.graphics.Bitmap
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** One recorded live session: a folder of frames under [SessionRecorder.root]. */
data class SessionSummary(val name: String, val directory: File, val frames: Int, val bytes: Long)

/**
 * Dumps every live frame (the exact image sent to Mirage) with its raw result and decision into its own
 * folder per session under [root], named by start time. Old sessions are kept until deleted from the
 * sessions screen. Writes happen on a background thread.
 */
class SessionRecorder(val root: File) {

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "session-recorder") }

    /** Creates a new session folder and returns it; pass it to [record] for that session's frames. */
    fun start(info: JSONObject): File {
        val directory = uniqueFolder(SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date()))
        executor.execute {
            directory.mkdirs()
            write(File(directory, "session.json"), info)
        }
        return directory
    }

    /** Takes ownership of [image] and recycles it. Keeps only the newest [MAX_FRAMES] frames of a session. */
    fun record(directory: File, index: Int, image: Bitmap, record: JSONObject) = executor.execute {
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

    /** Newest first. Blocking file I/O: call off the main thread. */
    fun list(): List<SessionSummary> {
        adoptLegacySession()
        return root.listFiles { file -> file.isDirectory }.orEmpty()
            .map { folder ->
                val files = folder.listFiles().orEmpty()
                SessionSummary(
                    name = folder.name,
                    directory = folder,
                    frames = files.count { it.name.endsWith(".jpg") },
                    bytes = files.sumOf { it.length() },
                )
            }
            .sortedByDescending { it.name }
    }

    /** Blocking file I/O: call off the main thread. */
    fun delete(session: SessionSummary): Boolean =
        session.directory.parentFile == root && session.directory.deleteRecursively()

    fun close() = executor.shutdown()

    // Builds before this one kept a single session in a sibling "live_session" folder; move it in.
    private fun adoptLegacySession() {
        val legacy = File(root.parentFile, "live_session")
        if (!legacy.isDirectory) return
        root.mkdirs()
        val started = File(legacy, "session.json").takeIf { it.exists() }?.lastModified() ?: legacy.lastModified()
        legacy.renameTo(uniqueFolder(SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(started))))
    }

    private fun uniqueFolder(base: String): File =
        generateSequence(1) { it + 1 }.map { File(root, if (it == 1) base else "${base}_$it") }.first { !it.exists() }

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
    .put("min_score", minScore)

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
        put("brightness", frame.brightness)
        put("view_starts_m", evaluation.viewStartsM ?: JSONObject.NULL)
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
    .put("zone_points", zonePoints)
    .put("ignored", ignoredBecause ?: JSONObject.NULL)
    .put("blocking", blocking)
