package com.example.mirage_app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mirage_app.ui.LiveScreen
import com.example.mirage_app.ui.LoadScreen
import com.example.mirage_app.ui.RamMeter
import com.example.mirage_app.ui.SessionsScreen
import com.example.mirage_app.ui.ViewfinderScreen
import com.example.mirage_app.ui.theme.MirageappTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MirageViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MirageappTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    MirageApp(
                        viewModel = viewModel,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

@Composable
fun MirageApp(viewModel: MirageViewModel, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        RamMeter(rememberMemoryStats())

        if (viewModel.screen != Screen.Load) {
            BackHandler(onBack = viewModel::closeScreen)
        }
        when (viewModel.screen) {
            Screen.Load -> LoadScreen(
                state = viewModel.loadState,
                onLoad = viewModel::loadModel,
                onOpenViewfinder = viewModel::openViewfinder,
                onOpenLive = viewModel::openLive,
                onOpenSessions = viewModel::openSessions,
            )
            Screen.Viewfinder -> ViewfinderScreen(
                loadMillis = (viewModel.loadState as? LoadState.Loaded)?.millis,
                isDescribing = viewModel.isDescribing,
                result = viewModel.result,
                error = viewModel.error,
                onDescribe = viewModel::describe,
            )
            Screen.Live -> LiveScreen(
                frame = viewModel.liveFrame,
                fps = viewModel.liveFps,
                savedFrames = viewModel.savedFrames,
                sessionDirectory = viewModel.sessionDirectory,
                settings = viewModel.liveSettings,
                onSettingsChange = { viewModel.liveSettings = it },
                mirageVote = viewModel.mirageVote,
                onMirageVoteChange = { viewModel.mirageVote = it },
                analyze = viewModel::analyzeLiveFrame,
            )
            Screen.Sessions -> SessionsScreen(
                sessions = viewModel.sessions,
                rootPath = viewModel.sessionsRoot,
                onDelete = viewModel::deleteSession,
                onDeleteAll = viewModel::deleteAllSessions,
                onBack = viewModel::closeScreen,
            )
        }
    }
}
