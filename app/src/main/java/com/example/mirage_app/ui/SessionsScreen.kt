package com.example.mirage_app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.mirage_app.SessionSummary
import com.example.mirage_app.ui.theme.MirageappTheme
import java.io.File
import java.util.Locale

/** What the confirmation dialog is about to delete. */
private sealed interface PendingDelete {
    data object All : PendingDelete
    data class One(val session: SessionSummary) : PendingDelete
}

/** Lists the recorded live sessions (newest first) and deletes them after a confirmation. */
@Composable
fun SessionsScreen(
    sessions: List<SessionSummary>?,
    rootPath: String,
    onDelete: (SessionSummary) -> Unit,
    onDeleteAll: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pending by remember { mutableStateOf<PendingDelete?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(
                "Recorded sessions",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { pending = PendingDelete.All }, enabled = !sessions.isNullOrEmpty()) {
                Text("Delete all", color = if (sessions.isNullOrEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
        }
        if (!sessions.isNullOrEmpty()) {
            Text(
                "${sessions.size} session${if (sessions.size == 1) "" else "s"} · ${formatBytes(sessions.sumOf { it.bytes })}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            rootPath,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        when {
            sessions == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            sessions.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No sessions yet. Each live path check run records one.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(sessions, key = { it.name }) { session ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(displayName(session.name), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${session.frames} frames · ${formatBytes(session.bytes)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    session.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { pending = PendingDelete.One(session) }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.let { request ->
        val (title, body) = when (request) {
            PendingDelete.All -> "Delete all sessions?" to
                "This removes all ${sessions.orEmpty().size} recorded sessions and their frames from the phone."
            is PendingDelete.One -> "Delete this session?" to
                "${displayName(request.session.name)}: ${request.session.frames} frames will be removed from the phone."
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = {
                    when (request) {
                        PendingDelete.All -> onDeleteAll()
                        is PendingDelete.One -> onDelete(request.session)
                    }
                    pending = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

private val FOLDER_TIME = Regex("""(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})-(\d{2})(.*)""")

// "2026-12-19_16-49-15" -> "2026-12-19 16:49:15"; other names are shown as they are.
private fun displayName(folder: String): String =
    FOLDER_TIME.matchEntire(folder)?.destructured?.let { (date, h, m, s, rest) -> "$date $h:$m:$s$rest" } ?: folder

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
}

@Preview(showBackground = true)
@Composable
private fun SessionsScreenPreview() {
    MirageappTheme {
        SessionsScreen(
            sessions = listOf(
                SessionSummary("2026-12-19_16-49-15", File("a"), frames = 15, bytes = 790_000),
                SessionSummary("2026-12-18_11-02-40", File("b"), frames = 242, bytes = 12_400_000),
            ),
            rootPath = "/sdcard/Android/data/com.example.mirage_app/files/sessions",
            onDelete = {},
            onDeleteAll = {},
            onBack = {},
        )
    }
}
