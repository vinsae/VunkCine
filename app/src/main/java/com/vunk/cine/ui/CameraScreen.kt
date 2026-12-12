package com.vunk.cine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vunk.cine.camera.StabilizationMode
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun CameraScreen(viewModel: CameraViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleStartEffect(viewModel) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            delay(3_500)
            viewModel.dismissMessage()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(
            size = state.settings.resolution,
            onSurface = viewModel::onPreviewSurface,
            modifier = Modifier.align(Alignment.Center),
        )
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Text(
                text = statusText(state),
                color = if (state.isRecording) Color.Red else Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            )
            state.message?.let {
                Text(
                    text = it,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp)
                        .background(Color.DarkGray, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                )
            }
            state.capabilities?.let { caps ->
                ControlPanel(
                    settings = state.settings,
                    caps = caps,
                    hasGyroscope = state.hasGyroscope,
                    onChange = viewModel::change,
                    modifier = Modifier.align(Alignment.BottomStart).padding(end = 96.dp),
                )
            }
            RecordButton(
                recording = state.isRecording,
                enabled = state.isRunning,
                onClick = viewModel::toggleRecording,
                modifier = Modifier.align(Alignment.CenterEnd).padding(12.dp),
            )
        }
    }
}

@Composable
private fun RecordButton(recording: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = if (recording) RoundedCornerShape(16.dp) else CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Red),
        modifier = modifier.size(72.dp),
    ) {}
}

private fun statusText(state: CameraUiState): String {
    val s = state.settings
    val time = state.recordingSeconds?.let { String.format(Locale.US, "● %02d:%02d", it / 60, it % 60) } ?: "STBY"
    val exposure = if (s.autoExposure) "AE auto" else "ISO ${s.iso} · 1/${s.shutter}"
    val stab = if (s.stabilization == StabilizationMode.OFF) "Stab mati" else s.stabilization.label
    return "$time   ${s.resolution.height}p${s.fps} · $exposure · $stab"
}
