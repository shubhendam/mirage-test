package com.example.mirage_app.ui

import android.graphics.Bitmap
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.mirage_app.InferenceResult

@Composable
fun ViewfinderScreen(
    loadMillis: Long?,
    isDescribing: Boolean,
    result: InferenceResult?,
    error: String?,
    onDescribe: (Bitmap?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permission = rememberCameraPermission()
    val previewView = remember { PreviewView(context) }

    Column(modifier.fillMaxSize()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(2f)
                .fillMaxWidth()
                .background(Color.Black),
        ) {
            if (permission.granted) {
                CameraPreview(previewView, Modifier.fillMaxSize())
            } else {
                CameraPermissionPrompt(onRequest = permission.request)
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Button(
                // PreviewView.bitmap must be read on the main thread; it is null until frames arrive.
                onClick = { onDescribe(previewView.bitmap) },
                enabled = permission.granted && !isDescribing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isDescribing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text("What is this?")
            }

            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Metric("Generation", result?.millis)
                Metric("Load", loadMillis)
            }

            Text(
                text = when {
                    error != null -> error
                    isDescribing -> "Looking…"
                    result != null -> result.text
                    else -> "Point the camera at something and tap \"What is this?\""
                },
                color = when {
                    error != null -> MaterialTheme.colorScheme.error
                    result == null || isDescribing -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun Metric(label: String, millis: Long?) {
    Text(
        text = "$label ${millis?.let { "$it ms" } ?: "—"}",
        style = MaterialTheme.typography.labelLarge,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
