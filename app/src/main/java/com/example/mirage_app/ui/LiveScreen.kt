package com.example.mirage_app.ui

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.mirage_app.CameraOptics
import com.example.mirage_app.Decision
import com.example.mirage_app.LiveFrame
import com.example.mirage_app.LiveSettings
import com.example.mirage_app.Tilt
import com.example.mirage_app.meters
import com.example.mirage_app.rememberDeviceTilt
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LiveScreen(
    frame: LiveFrame?,
    fps: Double?,
    savedFrames: Int,
    sessionDirectory: String,
    settings: LiveSettings,
    onSettingsChange: (LiveSettings) -> Unit,
    mirageVote: Boolean,
    onMirageVoteChange: (Boolean) -> Unit,
    analyze: suspend (Bitmap, Tilt?, CameraOptics) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val permission = rememberCameraPermission()
    val previewView = remember { PreviewView(context) }
    val tilt by rememberDeviceTilt()
    var optics by remember { mutableStateOf(CameraOptics.Fallback) }
    val currentAnalyze by rememberUpdatedState(analyze)

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Grab the newest displayed frame as soon as the previous one is done, while the screen is in front.
    if (permission.granted) {
        LaunchedEffect(previewView, lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val bitmap = previewView.bitmap
                    if (bitmap == null) {
                        delay(100)
                        continue
                    }
                    currentAnalyze(bitmap, tilt, optics)
                }
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
        ) {
            if (permission.granted) {
                CameraPreview(previewView, Modifier.fillMaxSize(), onCameraBound = { optics = CameraOptics.of(it) })
                PathOverlay(tilt, optics, settings, frame?.evaluation?.assessments.orEmpty(), Modifier.fillMaxSize())
                DecisionBanner(frame, Modifier.align(Alignment.TopCenter).padding(12.dp))
            } else {
                CameraPermissionPrompt(onRequest = permission.request)
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            // What the distance maths assumes: the set height, the measured tilt, and where the
            // bottom edge of the screen meets the floor as a result.
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Stat("Height ${String.format(Locale.US, "%.2f m", settings.heightM)}", highlight = true)
                Stat("Tilt ${tilt?.pitchDeg?.roundToInt()?.let { "$it°" } ?: "—"}", highlight = true)
                Stat("Roll ${tilt?.rollDeg?.roundToInt()?.let { "$it°" } ?: "—"}")
                Stat("Near ${frame?.evaluation?.viewStartsM?.let(::meters) ?: "—"}")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Stat("Gen ${frame?.let { f -> "${f.detectMillis}${f.voteMillis?.let { "+$it" }.orEmpty()} ms" } ?: "—"}")
                Stat("Lat ${frame?.latencyMillis?.let { "$it ms" } ?: "—"}")
                Stat("${fps?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} fps")
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val vote = frame?.evaluation?.vote
                Text(
                    text = when {
                        !mirageVote -> "Mirage vote: off"
                        vote == null -> "Mirage vote: —"
                        else -> "Mirage blocked ${(vote.blocked * 100).roundToInt()}%" +
                            " · clear ${(vote.clear * 100).roundToInt()}% · streak ${frame.voteStreak}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = mirageVote, onCheckedChange = onMirageVoteChange)
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Stepper("Height", settings.heightM, 0.05, 0.5..2.2) { onSettingsChange(settings.copy(heightM = it)) }
                Stepper("Stop at", settings.stopDistanceM, 0.25, 0.5..5.0) { onSettingsChange(settings.copy(stopDistanceM = it)) }
                Stepper("Path", settings.pathWidthM, 0.1, 0.4..2.0) { onSettingsChange(settings.copy(pathWidthM = it)) }
            }
            Text(
                text = "Saved $savedFrames frames · $sessionDirectory",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun DecisionBanner(frame: LiveFrame?, modifier: Modifier = Modifier) {
    val (label, color) = when (frame?.decision) {
        Decision.Go -> "GO" to Color(0xE62E7D32)
        Decision.Stop -> "STOP" to Color(0xE6C62828)
        Decision.Unsure -> "UNSURE" to Color(0xE6616161)
        null -> "STARTING" to Color(0xE6616161)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .background(color, RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            frame?.evaluation?.reason ?: "Waiting for the first frame",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
private fun Stat(text: String, highlight: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        fontWeight = if (highlight) FontWeight.Bold else null,
        color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

@Composable
private fun Stepper(
    label: String,
    value: Double,
    step: Double,
    range: ClosedFloatingPointRange<Double>,
    onChange: (Double) -> Unit,
) {
    // Round to centimetres so repeated steps don't drift.
    fun stepped(delta: Double) = ((value + delta) * 100).roundToInt() / 100.0
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { onChange(stepped(-step)) },
                enabled = stepped(-step) >= range.start,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(36.dp),
            ) { Text("−") }
            Text(String.format(Locale.US, "%.2f m", value), fontFamily = FontFamily.Monospace)
            TextButton(
                onClick = { onChange(stepped(step)) },
                enabled = stepped(step) <= range.endInclusive,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(36.dp),
            ) { Text("+") }
        }
    }
}
