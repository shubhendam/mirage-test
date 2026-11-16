package com.example.mirage_app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.mirage_app.MemoryStats
import com.example.mirage_app.ui.theme.MirageappTheme
import java.util.Locale

private const val GB = 1024.0 * 1024.0 * 1024.0

@Composable
fun RamMeter(stats: MemoryStats?, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth(),
            ) {
                MeterReading(
                    label = "System RAM",
                    value = stats?.let {
                        String.format(Locale.US, "%.2f / %.2f GB", it.systemUsedBytes / GB, it.systemTotalBytes / GB)
                    },
                )
                MeterReading(
                    label = "App PSS",
                    value = stats?.let { String.format(Locale.US, "%.1f MB", it.appPssKb / 1024.0) },
                    alignEnd = true,
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = {
                    stats?.let { (it.systemUsedBytes.toDouble() / it.systemTotalBytes).toFloat() } ?: 0f
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MeterReading(label: String, value: String?, alignEnd: Boolean = false) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value ?: "—",
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Preview
@Composable
private fun RamMeterPreview() {
    MirageappTheme {
        RamMeter(MemoryStats(systemUsedBytes = 5_400_000_000, systemTotalBytes = 7_800_000_000, appPssKb = 145_000))
    }
}
