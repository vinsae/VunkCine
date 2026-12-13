package com.lumora.pro.camera

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.lumora.pro.camera.capture.Capturer
import com.lumora.pro.camera.capture.RecordingEvent
import com.lumora.pro.camera.controls.ManualControls
import com.lumora.pro.color.ColorRepository
import com.lumora.pro.color.ColorSettings
import com.lumora.pro.device.CompatibilityReport
import com.lumora.pro.device.DeviceScanner
import com.lumora.pro.effects.LutImage
import com.lumora.pro.gallery.GalleryRepository
import com.lumora.pro.gallery.formatSize
import com.lumora.pro.sensors.TiltSensor
import com.lumora.pro.settings.Preferences
import com.lumora.pro.settings.SettingsRepository
import com.lumora.pro.stabilization.StabilizerStrength
import com.lumora.pro.storage.MediaItem
import com.lumora.pro.storage.MediaStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.pow

data class CameraUiState(
    val request: BindRequest,
    val preferences: Preferences,
    val capabilities: CameraCapabilities = CameraCapabilities(),
    val pro: ProSettings = ProSettings(),
    val strength: StabilizerStrength = StabilizerStrength.LOW,
    val color: ColorSettings = ColorSettings(),
    val importedLuts: List<String> = emptyList(),
    val flash: FlashMode = FlashMode.OFF,
    val zoom: Float = 1f,
    val exposureCompensation: Int = 0,
    val ready: Boolean = false,
    val capturing: Boolean = false,
    val recordingSeconds: Int? = null,
    val hasFrontCamera: Boolean = false,
    val lastMedia: MediaItem? = null,
    val report: CompatibilityReport? = null,
    val storageInfo: String? = null,
    val message: String? = null,
) {
    val isRecording: Boolean get() = recordingSeconds != null

    /** Digital zoom is held back for video, where it visibly breaks up the picture. */
    val maxUsableZoom: Float
        get() = if (request.mode == CaptureMode.VIDEO) {
            capabilities.maxZoom.coerceAtMost(VIDEO_MAX_ZOOM)
        } else {
            capabilities.maxZoom
        }

    private companion object {
        const val VIDEO_MAX_ZOOM = 3f
    }
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsRepository(application)
    private val storage = MediaStorage(application)
    private val capturer = Capturer(application, storage)
    private val scanner = DeviceScanner(application)
    private val sound = MediaActionSound()

    private val colors = ColorRepository(application)
    private var lutJob: Job? = null

    private val _state = MutableStateFlow(initialState())
    val state = _state.asStateFlow()

    /** Separate flows: these change often and should not redraw the whole screen. */
    private val _exposure = MutableStateFlow(LiveExposure())
    val exposure = _exposure.asStateFlow()
    private val _level = MutableStateFlow<Float?>(null)
    val level = _level.asStateFlow()

    private val session: CameraSession =
        CameraSession(application, { _exposure.value = it }, ::showMessage, ::onZoomRange)
    private var pendingZoom: Float? = null
    private var zoomJob: Job? = null
    private var focusJob: Job? = null
    private var lastTapMs = 0L
    private var bound: BoundCamera? = null
    private val bindMutex = Mutex()
    private var rotation = Surface.ROTATION_0

    private val tilt = TiltSensor(application) { newRotation, degrees ->
        _level.value = degrees
        if (newRotation != null && newRotation != rotation) {
            rotation = newRotation
            bound?.imageCapture?.targetRotation = newRotation
            // The orientation of a video is fixed once recording starts.
            if (!capturer.isRecording) bound?.videoCapture?.targetRotation = newRotation
        }
    }

    private val power = application.getSystemService(PowerManager::class.java)
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        if (status >= PowerManager.THERMAL_STATUS_SEVERE) showMessage("HP terlalu panas, hentikan sementara")
    }

    private fun initialState(): CameraUiState {
        val color = colors.load()
        return CameraUiState(
            request = settings.loadCamera().copy(lut = color.enabled, bakeLut = color.bake),
            preferences = settings.loadPreferences(),
            pro = settings.loadPro(),
            strength = settings.loadStrength(),
            color = color,
            importedLuts = colors.importedNames(),
        )
    }

    fun changeColor(value: ColorSettings) {
        val old = _state.value.color
        val rebind = value.enabled != old.enabled || value.bake != old.bake
        if (rebind && (_state.value.isRecording || _state.value.capturing)) {
            return showMessage("Hentikan rekaman dulu")
        }
        colors.save(value)
        _state.update { it.copy(color = value) }
        if (rebind) changeRequest { it.copy(lut = value.enabled, bakeLut = value.bake) }
        rebuildLut()
    }

    fun importLut(uri: Uri) {
        viewModelScope.launch {
            try {
                val name = withContext(Dispatchers.IO) { colors.import(uri) }
                _state.update { it.copy(importedLuts = colors.importedNames()) }
                changeColor(_state.value.color.copy(importedLut = name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("Import LUT gagal: ${e.message}")
            }
        }
    }

    fun deleteLut(name: String) {
        colors.delete(name)
        _state.update { it.copy(importedLuts = colors.importedNames()) }
        changeColor(_state.value.color.copy(importedLut = null))
    }

    /** Builds off the main thread; a newer change cancels the previous build. */
    private fun rebuildLut() {
        val wanted = _state.value.color
        lutJob?.cancel()
        if (!wanted.enabled) {
            session.processor.lut = null
            return
        }
        lutJob = viewModelScope.launch {
            try {
                val image = withContext(Dispatchers.Default) {
                    colors.build(wanted).let { LutImage(it.toAtlas(), it.size) }
                }
                session.processor.lut = image
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.processor.lut = null
                showMessage("LUT gagal dibuat: ${e.message}")
            }
        }
    }

    init {
        rebuildLut()
        session.processor.strength = _state.value.strength
        power.addThermalStatusListener(ContextCompat.getMainExecutor(application), thermalListener)
        refreshGallery()
    }

    suspend fun bind(owner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider, request: BindRequest) {
        bindMutex.withLock {
            _state.update { it.copy(ready = false) }
            bound = null
            try {
                val result = session.bind(owner, surfaceProvider, request, rotation)
                bound = result
                val caps = result.capabilities
                _state.update {
                    it.copy(
                        request = result.request,
                        capabilities = caps,
                        hasFrontCamera = result.hasFrontCamera,
                        ready = true,
                        zoom = 1f.coerceIn(caps.minZoom, caps.maxZoom),
                        exposureCompensation = 0,
                    )
                }
                settings.saveCamera(result.request)
                session.processor.zoom = _state.value.zoom
                applyControls()
                pendingZoom?.let(::setZoom)
                pendingZoom = null
                startRefocusLoop(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(
                    if (request.mode == CaptureMode.LIVE) "Live Photo tidak didukung kamera ini: ${e.message}"
                    else "Kamera gagal dibuka: ${e.message}. Coba turunkan resolusi atau FPS.",
                )
            }
        }
    }

    fun unbind() {
        capturer.stopRecording()
        focusJob?.cancel()
        zoomJob?.cancel()
        bound = null
        session.unbind()
        _state.update { it.copy(ready = false) }
    }

    fun onResume() {
        tilt.start()
        session.processor.resume()
    }

    fun onPause() {
        tilt.stop()
        capturer.stopRecording()
        session.processor.pause()
    }

    fun changeRequest(transform: (BindRequest) -> BindRequest) {
        if (_state.value.isRecording) return showMessage("Hentikan rekaman dulu")
        if (_state.value.capturing) return showMessage("Tunggu pengambilan selesai")
        val old = _state.value.request
        val new = transform(old)
        // Manual values from one lens are meaningless on another.
        val lensChanged = new.lens != old.lens || new.auxCameraId != old.auxCameraId
        // A locked ISO and shutter carry over; lens-specific values and the AE lock do not.
        val vendorChosen = new.enhance != Enhance.OFF && new.enhance != old.enhance
        val pro = when {
            vendorChosen -> ProSettings()
            lensChanged -> ProSettings(iso = _state.value.pro.iso, exposureNs = _state.value.pro.exposureNs)
            new != old -> _state.value.pro.copy(aeLock = false)
            else -> _state.value.pro
        }
        // Flash modes differ between photo (auto/on/off) and video (torch).
        val flash = if (new.mode != old.mode || new.lens != old.lens) FlashMode.OFF else _state.value.flash
        _state.update { it.copy(request = new, pro = pro, flash = flash) }
        settings.savePro(pro)
        settings.saveCamera(new)
    }

    fun changePro(transform: (ProSettings) -> ProSettings) {
        _state.update { it.copy(pro = transform(it.pro)) }
        settings.savePro(_state.value.pro)
        applyControls()
    }

    /** Freezes ISO (and shutter) where they are now, or returns them to automatic. */
    fun toggleIsoLock() {
        val current = _state.value
        val caps = current.capabilities
        when {
            caps.activeEnhance != Enhance.OFF -> {
                changeRequest { it.copy(enhance = Enhance.OFF) }
                showMessage("Olahan dimatikan. Ketuk ISO lagi untuk mengunci")
            }
            current.pro.aeLock -> changePro { it.copy(aeLock = false) }
            current.pro.manualExposure || (caps.isoRange != null && caps.exposureRangeNs != null) ->
                toggleManualExposure()
            caps.aeLockSupported -> changePro { it.copy(aeLock = true) }
            else -> showMessage("Kamera ini tidak bisa mengunci ISO")
        }
    }

    /** Switches between automatic exposure and manual, starting from the current sensor values. */
    fun toggleManualExposure() {
        val caps = _state.value.capabilities
        val isoRange = caps.isoRange ?: return
        val exposureRange = caps.exposureRangeNs ?: return
        val live = _exposure.value
        changePro {
            if (it.manualExposure) {
                it.copy(iso = null, exposureNs = null)
            } else {
                it.copy(
                    iso = (live.iso ?: DEFAULT_ISO).coerceIn(isoRange.first, isoRange.last),
                    exposureNs = (live.exposureNs ?: DEFAULT_EXPOSURE_NS)
                        .coerceIn(exposureRange.first, exposureRange.last),
                )
            }
        }
    }

    fun changePreferences(transform: (Preferences) -> Preferences) {
        val new = transform(_state.value.preferences)
        settings.savePreferences(new)
        _state.update { it.copy(preferences = new) }
    }

    fun cycleFlash() {
        val current = _state.value
        val next = if (current.request.mode == CaptureMode.VIDEO) {
            if (current.flash == FlashMode.ON) FlashMode.OFF else FlashMode.ON
        } else {
            FlashMode.entries[(current.flash.ordinal + 1) % FlashMode.entries.size]
        }
        _state.update { it.copy(flash = next) }
        applyControls()
    }

    fun zoomBy(factor: Float) {
        zoomJob?.cancel()
        setZoom(_state.value.zoom * factor)
    }

    fun selectZoom(choice: ZoomChoice) {
        if (choice.cameraId == _state.value.request.auxCameraId) return animateZoom(choice.zoom)
        if (_state.value.isRecording) return showMessage("Ganti lensa tidak bisa saat merekam")
        if (_state.value.capturing) return
        zoomJob?.cancel()
        pendingZoom = choice.zoom
        changeRequest { it.copy(auxCameraId = choice.cameraId) }
    }

    /** Glides to [target] instead of jumping. Equal steps in ratio look like constant speed. */
    private fun animateZoom(target: Float) {
        zoomJob?.cancel()
        val from = _state.value.zoom
        val to = target.coerceIn(_state.value.capabilities.minZoom, _state.value.maxUsableZoom)
        if (from <= 0f || to == from) return
        zoomJob = viewModelScope.launch {
            for (step in 1..ZOOM_STEPS) {
                val t = step.toFloat() / ZOOM_STEPS
                val eased = t * t * (3 - 2 * t)
                setZoom(from * (to / from).pow(eased))
                delay(ZOOM_STEP_MS)
            }
        }
    }

    private fun setZoom(ratio: Float) {
        val camera = bound?.camera ?: return
        val state = _state.value
        val zoom = ratio.coerceIn(state.capabilities.minZoom, state.maxUsableZoom)
        camera.cameraControl.setZoomRatio(zoom)
        session.processor.zoom = zoom
        _state.update { it.copy(zoom = zoom) }
    }

    private fun onZoomRange(min: Float, max: Float) {
        _state.update { it.copy(capabilities = it.capabilities.copy(minZoom = min, maxZoom = max)) }
    }

    /** Keeps lenses without continuous autofocus focusing, until the next binding. */
    private fun startRefocusLoop(camera: BoundCamera) {
        focusJob?.cancel()
        if (camera.capabilities.focusKind != FocusKind.SINGLE) return
        focusJob = viewModelScope.launch {
            while (isActive && bound === camera) {
                val current = _state.value
                val tappedRecently = SystemClock.elapsedRealtime() - lastTapMs < TAP_HOLD_MS
                if (current.pro.focusDistance == null && !current.capturing && !tappedRecently) {
                    runCatching { session.refocusCentre(camera.camera) }
                }
                delay(REFOCUS_MS)
            }
        }
    }

    fun focusAt(point: MeteringPoint) {
        lastTapMs = SystemClock.elapsedRealtime()
        val camera = bound?.camera ?: return
        if (_state.value.pro.focusDistance == null) session.focus(camera, point)
    }

    fun setExposureCompensation(index: Int) {
        val camera = bound?.camera ?: return
        camera.cameraControl.setExposureCompensationIndex(index)
        _state.update { it.copy(exposureCompensation = index) }
    }

    fun onShutter() {
        val current = _state.value
        val camera = bound ?: return
        if (!current.ready) return
        when (current.request.mode) {
            CaptureMode.PHOTO -> takePhoto(camera, current)
            CaptureMode.VIDEO -> toggleRecording(camera, current)
            CaptureMode.LIVE -> takeLivePhoto(camera, current)
        }
    }

    fun scanDevice() {
        viewModelScope.launch {
            try {
                val report = withContext(Dispatchers.IO) { scanner.scan() }
                _state.update { it.copy(report = report) }
            } catch (e: Exception) {
                showMessage("Pemeriksaan perangkat gagal: ${e.message}")
            }
        }
    }

    fun consumeFirstLaunch() = settings.consumeFirstLaunch()

    fun refreshStorageInfo() {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val entries = GalleryRepository(getApplication()).list()
                    val used = entries.sumOf { entry -> entry.files.sumOf { it.sizeBytes } }
                    "${entries.size} item, ${formatSize(used)} · sisa ${formatSize(storage.freeBytes())}"
                }.getOrNull()
            }
            _state.update { it.copy(storageInfo = info ?: "Tidak bisa dihitung") }
        }
    }

    /** Picks up LUTs imported or removed outside this screen. */
    fun refreshLuts() {
        val names = colors.importedNames()
        _state.update { it.copy(importedLuts = names) }
    }

    fun showMessage(message: String): Unit = _state.update { it.copy(message = message) }

    fun changeStrength(value: StabilizerStrength) {
        settings.saveStrength(value)
        session.processor.strength = value
        _state.update { it.copy(strength = value) }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun takePhoto(camera: BoundCamera, current: CameraUiState) {
        val imageCapture = camera.imageCapture ?: return
        if (current.capturing) return
        _state.update { it.copy(capturing = true) }
        if (current.preferences.shutterSound) sound.play(MediaActionSound.SHUTTER_CLICK)
        try {
            val raw = current.request.raw && current.capabilities.rawSupported
            capturer.takePhoto(imageCapture, raw) { error ->
                _state.update { it.copy(capturing = false, message = error ?: "Foto tersimpan") }
                if (error == null) refreshGallery()
            }
        } catch (e: Exception) {
            _state.update { it.copy(capturing = false, message = "Foto gagal: ${e.message}") }
        }
    }

    private fun toggleRecording(camera: BoundCamera, current: CameraUiState) {
        if (capturer.isRecording) {
            capturer.stopRecording()
            return
        }
        val videoCapture = camera.videoCapture ?: return
        val audio = hasMicrophone()
        try {
            capturer.startRecording(videoCapture, audio) { event ->
                when (event) {
                    is RecordingEvent.Progress -> _state.update { it.copy(recordingSeconds = event.seconds) }
                    is RecordingEvent.Finished -> {
                        _state.update { it.copy(recordingSeconds = null, message = event.message) }
                        if (event.saved) refreshGallery()
                    }
                }
            }
            _state.update {
                it.copy(recordingSeconds = 0, message = if (audio) null else "Merekam tanpa suara")
            }
        } catch (e: Exception) {
            showMessage("Gagal mulai merekam: ${e.message}")
        }
    }

    private fun takeLivePhoto(camera: BoundCamera, current: CameraUiState) {
        val imageCapture = camera.imageCapture ?: return
        val videoCapture = camera.videoCapture ?: return
        if (current.capturing) return
        _state.update { it.copy(capturing = true) }
        viewModelScope.launch {
            val message = try {
                capturer.takeLivePhoto(imageCapture, videoCapture, hasMicrophone())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Live Photo gagal: ${e.message}"
            }
            // Played after the clip so the click is not in its sound track.
            if (current.preferences.shutterSound) sound.play(MediaActionSound.SHUTTER_CLICK)
            _state.update { it.copy(capturing = false, message = message) }
            refreshGallery()
        }
    }

    private fun hasMicrophone() = getApplication<Application>()
        .checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun applyControls() {
        val camera = bound ?: return
        val current = _state.value
        try {
            val videoFps = current.request.fps.takeIf { current.request.mode == CaptureMode.VIDEO }
            // Vendor processing controls the sensor itself.
            if (current.capabilities.activeEnhance == Enhance.OFF) {
                ManualControls.apply(camera.camera, current.pro, current.capabilities, videoFps)
            }
            camera.imageCapture?.flashMode = current.flash.imageCaptureMode
            if (current.capabilities.hasFlash) {
                camera.camera.cameraControl.enableTorch(
                    current.request.mode == CaptureMode.VIDEO && current.flash == FlashMode.ON,
                )
            }
        } catch (e: Exception) {
            showMessage("Pengaturan kamera gagal: ${e.message}")
        }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            val latest = withContext(Dispatchers.IO) { runCatching { storage.latest() }.getOrNull() }
            _state.update { it.copy(lastMedia = latest) }
        }
    }

    override fun onCleared() {
        power.removeThermalStatusListener(thermalListener)
        tilt.stop()
        capturer.stopRecording()
        session.release()
        sound.release()
    }

    private companion object {
        const val ZOOM_STEPS = 20
        const val ZOOM_STEP_MS = 16L
        const val REFOCUS_MS = 3_000L
        const val TAP_HOLD_MS = 5_000L
        const val DEFAULT_ISO = 200
        const val DEFAULT_EXPOSURE_NS = 16_666_667L
    }
}
