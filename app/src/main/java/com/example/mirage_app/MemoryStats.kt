package com.example.mirage_app

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class MemoryStats(
    val systemUsedBytes: Long,
    val systemTotalBytes: Long,
    val appPssKb: Long,
)

/** Debug.getPss() walks /proc/self/smaps, so keep this off the main thread. */
fun readMemoryStats(context: Context): MemoryStats {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return MemoryStats(
        systemUsedBytes = info.totalMem - info.availMem,
        systemTotalBytes = info.totalMem,
        appPssKb = Debug.getPss(),
    )
}

/** Samples memory every [intervalMillis] while the UI is at least STARTED. */
@Composable
fun rememberMemoryStats(intervalMillis: Long = 1_000): MemoryStats? {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    return produceState<MemoryStats?>(initialValue = null, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = withContext(Dispatchers.Default) { readMemoryStats(context) }
                delay(intervalMillis)
            }
        }
    }.value
}
