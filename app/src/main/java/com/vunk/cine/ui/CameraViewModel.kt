package com.vunk.cine.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vunk.cine.camera.CameraCapabilities
import com.vunk.cine.camera.CameraEngine
import com.vunk.cine.camera.CameraSettings
import com.vunk.cine.camera.StabilizationMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CameraUiState(
    val capabilities: CameraCapabilities? = null,
    val settings: CameraSettings = CameraSettings(),
    val hasGyroscope: Boolean = false,
    val isRunning: Boolean = false,
    val recordingSeconds: Int? = null,
    val message: String? = null,
) {
    val isRecording: Boolean get() = recordingSeconds != null
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val engine: CameraEngine = CameraEngine(application, ::showMessage)
    private val _state = MutableStateFlow(CameraUiState(hasGyroscope = engine.hasGyroscope))
    val state = _state.asStateFlow()

    /** Engine calls are serialized and kept off the main thread. */
    private val mutex = Mutex()
    private var wantsCamera = false
    private var timer: Job? = null

    fun onStart() {
        wantsCamera = true
        runEngine { startCamera() }
    }

    fun onStop() {
        wantsCamera = false
        runEngine {
            finishRecording()
            engine.stop()
            _state.update { it.copy(isRunning = false) }
        }
    }

    fun onPreviewSurface(surface: Surface?) = engine.setPreviewSurface(surface)

    fun change(transform: (CameraSettings) -> CameraSettings) = runEngine {
        val old = _state.value.settings
        val new = transform(old)
        val needsRestart = new.resolution != old.resolution
        val changesClip = needsRestart || new.fps != old.fps ||
            new.stabilization != old.stabilization || new.strength != old.strength
        if (_state.value.isRecording && changesClip) {
            showMessage("Hentikan rekaman dulu untuk mengubah ini")
            return@runEngine
        }
        _state.update { it.copy(settings = new) }
        if (needsRestart) startCamera() else engine.apply(new)
    }

    fun toggleRecording() = runEngine {
        val current = _state.value
        if (current.isRecording) {
            finishRecording()
        } else if (current.isRunning) {
            val audio = getApplication<Application>().checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            engine.startRecording(current.settings, audio) { runEngine { finishRecording() } }
            if (!audio) showMessage("Merekam tanpa suara: izin mikrofon ditolak")
            _state.update { it.copy(recordingSeconds = 0) }
            timer = viewModelScope.launch {
                while (true) {
                    delay(1_000)
                    _state.update { s -> s.copy(recordingSeconds = s.recordingSeconds?.plus(1)) }
                }
            }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private suspend fun startCamera() {
        if (!wantsCamera) return
        _state.update { it.copy(isRunning = false) }
        val caps = _state.value.capabilities ?: engine.readCapabilities()
        var settings = _state.value.settings
        if (settings.resolution !in caps.resolutions) {
            settings = settings.copy(resolution = caps.resolutions.first())
        }
        // First launch: turn on gyro stabilization when the phone can do it.
        if (_state.value.capabilities == null && engine.hasGyroscope) {
            settings = settings.copy(stabilization = StabilizationMode.GYRO)
        }
        _state.update { it.copy(capabilities = caps, settings = settings) }
        engine.start(settings, caps)
        _state.update { it.copy(isRunning = true) }
    }

    private fun finishRecording() {
        if (!_state.value.isRecording) return
        timer?.cancel()
        val saved = engine.stopRecording()
        _state.update { it.copy(recordingSeconds = null) }
        showMessage(if (saved) "Video tersimpan di Movies/VunkCine" else "Rekaman gagal disimpan")
    }

    private fun showMessage(message: String): Unit = _state.update { it.copy(message = message) }

    private fun runEngine(
        scope: CoroutineScope = viewModelScope,
        block: suspend () -> Unit,
    ) {
        scope.launch(Dispatchers.Default) {
            mutex.withLock {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showMessage(e.message ?: "Terjadi kesalahan")
                }
            }
        }
    }

    override fun onCleared() {
        // viewModelScope is already cancelled here; stop() is idempotent and quick.
        engine.stop()
    }
}
