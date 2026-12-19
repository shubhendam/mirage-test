package com.example.mirage_app

import android.app.Application
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors

sealed interface LoadState {
    data object Idle : LoadState
    data object Loading : LoadState
    data class Loaded(val millis: Long) : LoadState
    data class Failed(val message: String) : LoadState
}

enum class Screen { Load, Viewfinder, Live, Sessions }

/** [millis] covers only the engine call that generates the record, not formatting or UI. */
data class InferenceResult(val text: String, val millis: Long)

/**
 * One analysed live frame. [decision] is smoothed across frames; [evaluation] is this frame alone.
 * [detectMillis] and [voteMillis] are the two Mirage calls; [latencyMillis] runs from grabbing the frame
 * to the decision. [voteStreak] counts consecutive frames with a high `blocked` vote. [brightness] is the
 * input's mean luma, 0..255.
 */
data class LiveFrame(
    val decision: Decision,
    val evaluation: FrameEvaluation,
    val detectMillis: Long,
    val voteMillis: Long?,
    val latencyMillis: Long,
    val voteStreak: Int,
    val brightness: Double,
)

class MirageViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = MirageEngine(application)

    // The native engine is not thread-safe and may keep thread-local state, so pin it to one thread.
    private val engineExecutor = Executors.newSingleThreadExecutor { Thread(it, "mirage-engine") }
    private val engineDispatcher = engineExecutor.asCoroutineDispatcher()

    private val recorder = SessionRecorder(File(application.getExternalFilesDir(null) ?: application.filesDir, "sessions"))

    // Only touched on the engine thread.
    private val decisionFilter = DecisionFilter()
    private val voteTrigger = VoteTrigger()

    private val toneGenerator: ToneGenerator? =
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, BEEP_VOLUME)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Beep unavailable", e)
            null
        }

    var loadState by mutableStateOf<LoadState>(LoadState.Idle)
        private set
    var screen by mutableStateOf(Screen.Load)
        private set
    var isDescribing by mutableStateOf(false)
        private set
    var result by mutableStateOf<InferenceResult?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var liveSettings by mutableStateOf(LiveSettings())
    var mirageVote by mutableStateOf(true)
    var liveFrame by mutableStateOf<LiveFrame?>(null)
        private set
    var liveFps by mutableStateOf<Double?>(null)
        private set
    var savedFrames by mutableIntStateOf(0)
        private set
    private var sessionFolder by mutableStateOf<File?>(null)
    val sessionDirectory: String get() = (sessionFolder ?: recorder.root).absolutePath
    val sessionsRoot: String get() = recorder.root.absolutePath

    /** Recorded sessions for the sessions screen, newest first; null while listing. */
    var sessions by mutableStateOf<List<SessionSummary>?>(null)
        private set

    private val sessionsMutex = Mutex()
    private var liveFrameIndex = 0
    private var lastLiveResultAt = 0L
    private var lastBeepAt = 0L

    fun loadModel(openLive: Boolean = false) {
        if (loadState == LoadState.Loading) return
        if (loadState is LoadState.Loaded) {
            if (openLive) openLive()
            return
        }
        loadState = LoadState.Loading
        viewModelScope.launch {
            loadState = try {
                val start = SystemClock.elapsedRealtime()
                withContext(engineDispatcher) { engine.load() }
                LoadState.Loaded(SystemClock.elapsedRealtime() - start)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LoadState.Failed(e.message ?: e.toString())
            } catch (e: LinkageError) {
                // Native library missing or failed to initialise (e.g. a non-arm64 device).
                LoadState.Failed(e.message ?: e.toString())
            }
            if (openLive) openLive()
        }
    }

    fun openViewfinder() {
        if (loadState is LoadState.Loaded) screen = Screen.Viewfinder
    }

    /** Opens the live path check and starts a new session folder; earlier sessions are kept. */
    fun openLive() {
        if (loadState !is LoadState.Loaded) return
        liveFrame = null
        liveFps = null
        savedFrames = 0
        liveFrameIndex = 0
        lastLiveResultAt = 0L
        viewModelScope.launch(engineDispatcher) {
            decisionFilter.reset()
            voteTrigger.reset()
        }
        sessionFolder = recorder.start(sessionInfo())
        screen = Screen.Live
    }

    fun openSessions() {
        screen = Screen.Sessions
        refreshSessions()
    }

    fun deleteSession(session: SessionSummary) = updateSessions { recorder.delete(session) }

    fun deleteAllSessions() {
        val all = sessions.orEmpty()
        updateSessions { all.forEach { recorder.delete(it) } }
    }

    private fun refreshSessions() = updateSessions {}

    // The mutex keeps changes in tap order, so a slow listing can't overwrite a newer one.
    private fun updateSessions(change: () -> Unit) {
        viewModelScope.launch {
            sessionsMutex.withLock {
                sessions = withContext(Dispatchers.IO) {
                    change()
                    recorder.list()
                }
            }
        }
    }

    fun closeScreen() {
        screen = Screen.Load
    }

    /** Takes ownership of [frame] and recycles it. A null frame means the camera isn't streaming yet. */
    fun describe(frame: Bitmap?) {
        if (frame == null) {
            error = "Camera frame not available yet. Try again in a moment."
            return
        }
        if (isDescribing) {
            frame.recycle()
            return
        }
        isDescribing = true
        error = null
        viewModelScope.launch {
            try {
                result = withContext(engineDispatcher) {
                    val start = SystemClock.elapsedRealtime()
                    val json = engine.describe(frame)
                    val millis = SystemClock.elapsedRealtime() - start
                    Log.d(TAG, "describe took $millis ms: $json")
                    InferenceResult(formatDescription(json), millis)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                frame.recycle()
                isDescribing = false
            }
        }
    }

    /**
     * Runs one live frame through Mirage and the path check, records it, and returns when done so
     * the caller can grab the next frame. Takes ownership of [frame] and recycles it.
     */
    suspend fun analyzeLiveFrame(frame: Bitmap, tilt: Tilt?, optics: CameraOptics) {
        val settings = liveSettings
        val withVote = mirageVote
        val grabbedAt = SystemClock.elapsedRealtime()
        val index = ++liveFrameIndex
        val session = sessionFolder
        val analysed = try {
            withContext(engineDispatcher) {
                val input = engine.prepareInput(frame, LIVE_INPUT_SIDE)
                val brightness = input.meanBrightness()
                var objectsRaw: String? = null
                var voteRaw: String? = null
                var detectMillis = 0L
                var voteMillis: Long? = null
                // A black frame (camera still starting, lens covered) makes Mirage invent objects; skip it.
                var evaluation = if (brightness < DARK_BRIGHTNESS) {
                    FrameEvaluation(Decision.Unsure, "Camera image too dark")
                } else try {
                    var start = SystemClock.elapsedRealtime()
                    objectsRaw = engine.describeInput(input, LIVE_OBJECT_OPTIONS)
                    detectMillis = SystemClock.elapsedRealtime() - start
                    if (withVote) {
                        start = SystemClock.elapsedRealtime()
                        voteRaw = engine.describeInput(input, VOTE_OPTIONS)
                        voteMillis = SystemClock.elapsedRealtime() - start
                    }
                    evaluateFrame(objectsRaw, frame.width, frame.height, tilt, optics, settings)
                        .copy(vote = voteRaw?.let(::parseVote))
                } catch (e: Exception) {
                    val message = e.message ?: e.toString()
                    FrameEvaluation(Decision.Unsure, "Error: $message", error = message)
                }
                if (voteTrigger.update(evaluation.vote?.blocked) && evaluation.decision != Decision.Stop) {
                    evaluation = evaluation.copy(
                        decision = Decision.Stop,
                        reason = "Mirage: blocked for ${voteTrigger.frames} frames",
                        voteTriggered = true,
                    )
                }
                val live = LiveFrame(
                    decision = decisionFilter.update(evaluation.decision),
                    evaluation = evaluation,
                    detectMillis = detectMillis,
                    voteMillis = voteMillis,
                    latencyMillis = SystemClock.elapsedRealtime() - grabbedAt,
                    voteStreak = voteTrigger.streak,
                    brightness = brightness,
                )
                Log.d(TAG, "live #$index ${live.decision} (${evaluation.reason}): $objectsRaw $voteRaw")
                val record = frameRecord(
                    index, live, settings, tilt, optics, frame.width, frame.height, input, objectsRaw, voteRaw,
                )
                val image = if (input === frame) input.copy(Bitmap.Config.ARGB_8888, false) else input
                if (session != null) recorder.record(session, index, image, record) else image.recycle()
                live
            }
        } finally {
            frame.recycle()
        }

        val now = SystemClock.elapsedRealtime()
        if (lastLiveResultAt > 0) {
            val instant = 1000.0 / (now - lastLiveResultAt).coerceAtLeast(1)
            liveFps = liveFps?.let { it + 0.3 * (instant - it) } ?: instant
        }
        lastLiveResultAt = now
        savedFrames = index
        val previous = liveFrame?.decision
        liveFrame = analysed
        if (analysed.decision == Decision.Stop && (previous != Decision.Stop || now - lastBeepAt >= BEEP_REPEAT_MS)) {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
            lastBeepAt = now
        }
        // Don't spin on a persistent engine error.
        if (analysed.evaluation.error != null) delay(ERROR_BACKOFF_MS)
    }

    private fun sessionInfo(): JSONObject = JSONObject()
        .put("started", Instant.now().toString())
        .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        .put("android", Build.VERSION.RELEASE)
        .put("input_max_side", LIVE_INPUT_SIDE)
        .put("object_options", JSONObject(LIVE_OBJECT_OPTIONS))
        .put("vote_options", JSONObject(VOTE_OPTIONS))
        .put("vote_enabled", mirageVote)
        .put("settings", liveSettings.toJson())
        .put("min_zone_points", MIN_ZONE_POINTS)
        .put("dark_brightness", DARK_BRIGHTNESS)
        .put("surface_words", JSONArray(SURFACE_WORDS.sorted()))

    override fun onCleared() {
        engineExecutor.shutdown()
        recorder.close()
        toneGenerator?.release()
    }

    private companion object {
        const val TAG = "Mirage"

        // Mirage's own canvas is 512 px; the live check needs no OCR detail.
        const val LIVE_INPUT_SIDE = 512
        const val BEEP_VOLUME = 60
        const val BEEP_MS = 150
        const val BEEP_REPEAT_MS = 2_500L
        const val ERROR_BACKOFF_MS = 500L

        // Mean luma (0..255) below which a frame counts as black.
        const val DARK_BRIGHTNESS = 15.0
    }
}

/** Mean luma, 0..255, sampled over every 7th pixel. Needs a software (non-hardware) bitmap. */
private fun Bitmap.meanBrightness(): Double {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    var sum = 0L
    var count = 0
    for (i in pixels.indices step 7) {
        val p = pixels[i]
        sum += 299 * (p shr 16 and 0xFF) + 587 * (p shr 8 and 0xFF) + 114 * (p and 0xFF)
        count++
    }
    return if (count == 0) 0.0 else sum / 1000.0 / count
}
