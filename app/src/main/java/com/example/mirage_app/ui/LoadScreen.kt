package com.example.mirage_app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.mirage_app.LoadState
import com.example.mirage_app.ui.theme.MirageappTheme

@Composable
fun LoadScreen(
    state: LoadState,
    onLoad: (openLive: Boolean) -> Unit,
    onOpenViewfinder: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenSessions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Mirage", style = MaterialTheme.typography.headlineMedium)
        Text(
            "On-device scene description",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))

        when (state) {
            LoadState.Idle -> {
                Button(onClick = { onLoad(false) }) { Text("Load model") }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { onLoad(true) }) { Text("Load model + live path check") }
            }

            LoadState.Loading -> {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Loading model…")
            }

            is LoadState.Loaded -> {
                Text("Model loaded in ${state.millis} ms", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenViewfinder) { Text("Open viewfinder") }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onOpenLive) { Text("Live path check") }
            }

            is LoadState.Failed -> {
                Text(
                    "Failed to load model: ${state.message}",
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { onLoad(false) }) { Text("Retry") }
            }
        }

        // Hidden while loading: a finished "load + live" would jump away from the sessions screen.
        if (state != LoadState.Loading) {
            Spacer(Modifier.height(24.dp))
            TextButton(onClick = onOpenSessions) { Text("Recorded sessions") }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LoadScreenPreview() {
    MirageappTheme {
        LoadScreen(
            state = LoadState.Loaded(millis = 42),
            onLoad = {},
            onOpenViewfinder = {},
            onOpenLive = {},
            onOpenSessions = {},
        )
    }
}
