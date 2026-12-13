package com.lumora.pro.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumora.pro.camera.CameraUiState
import com.lumora.pro.camera.CameraViewModel
import com.lumora.pro.camera.CaptureMode
import com.lumora.pro.camera.Enhance
import com.lumora.pro.camera.ZoomChoice
import com.lumora.pro.camera.zoomChoices
import com.lumora.pro.camera.FlashMode
import com.lumora.pro.camera.FocusKind
import com.lumora.pro.camera.Lens
import com.lumora.pro.camera.LiveExposure
import com.lumora.pro.camera.formatShutter
import com.lumora.pro.storage.MediaItem
import com.lumora.pro.ui.theme.Lumora
import kotlinx.coroutines.delay
import java.util.Locale

private enum class OpenSheet { NONE, PRO, COLOR, SETTINGS, COMPATIBILITY }

@Composable
fun CameraScreen(viewModel: CameraViewModel, onOpenGallery: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val level by viewModel.level.collectAsStateWithLifecycle()
    val exposure by viewModel.exposure.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(OpenSheet.NONE) }

    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val previewView = remember {
        PreviewView(context).apply {
            // TextureView composes correctly underneath Compose overlays and sheets.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val transition = rememberPreviewTransition()
    LaunchedEffect(state.request, owner) {
        transition.cover(previewView)
        viewModel.bind(owner, previewView.surfaceProvider, state.request)
        transition.reveal(previewView)
    }
    DisposableEffect(owner) { onDispose { viewModel.unbind() } }
    LaunchedEffect(Unit) {
        if (viewModel.consumeFirstLaunch()) {
            viewModel.scanDevice()
            sheet = OpenSheet.COMPATIBILITY
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { viewModel.onPause() }
    }

    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onShutter() // Records without sound when denied.
    }
    val shutter = {
        if (state.preferences.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val needsMicrophone = state.request.mode != CaptureMode.PHOTO && !state.isRecording &&
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        if (needsMicrophone) microphone.launch(Manifest.permission.RECORD_AUDIO) else viewModel.onShutter()
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            delay(2_500)
            viewModel.dismissMessage()
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(
            state,
            viewModel,
            onColor = { sheet = OpenSheet.COLOR },
            onSettings = { sheet = OpenSheet.SETTINGS },
        )

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = if (state.request.mode == CaptureMode.VIDEO) 9f / 16f else 3f / 4f
            Viewfinder(
                previewView = previewView,
                showGrid = state.preferences.grid,
                levelDegrees = level.takeIf { state.preferences.level },
                onZoom = viewModel::zoomBy,
                onFocus = viewModel::focusAt,
                modifier = Modifier.aspectRatio(ratio),
            )
            TransitionCover(transition, Modifier.aspectRatio(ratio))
            state.recordingSeconds?.let {
                Pill(
                    String.format(Locale.US, "● %02d:%02d", it / 60, it % 60),
                    Lumora.Record,
                    Modifier.align(Alignment.TopCenter),
                )
            }
            if (state.capturing && state.request.mode == CaptureMode.LIVE) {
                Pill("● LIVE", Lumora.TextPrimary, Modifier.align(Alignment.TopCenter))
            }
            state.message?.let { Pill(it, Lumora.TextPrimary, Modifier.align(Alignment.Center)) }
            ZoomBar(state, viewModel::selectZoom, Modifier.align(Alignment.BottomCenter))
        }

        QuickSettings(
            state,
            exposure,
            onIsoLock = viewModel::toggleIsoLock,
            onClick = { sheet = OpenSheet.PRO },
        )
        ModeSelector(state.request.mode) { mode -> viewModel.changeRequest { it.copy(mode = mode) } }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GalleryButton(state.lastMedia, onOpenGallery)
            CaptureButton(
                mode = state.request.mode,
                recording = state.isRecording,
                enabled = state.ready && !state.capturing,
                onClick = shutter,
            )
            IconButton(onClick = { sheet = OpenSheet.PRO }, Modifier.size(56.dp)) {
                Icon(Icons.Rounded.Tune, "Kontrol pro", tint = Lumora.TextPrimary)
            }
        }
    }

    when (sheet) {
        OpenSheet.PRO -> ProSheet(state, viewModel) { sheet = OpenSheet.NONE }
        OpenSheet.COLOR -> ColorSheet(state, viewModel) { sheet = OpenSheet.NONE }
        OpenSheet.SETTINGS -> SettingsSheet(
            state,
            viewModel,
            onCompatibility = {
                viewModel.scanDevice()
                sheet = OpenSheet.COMPATIBILITY
            },
        ) { sheet = OpenSheet.NONE }
        OpenSheet.COMPATIBILITY -> CompatibilitySheet(state.report) { sheet = OpenSheet.NONE }
        OpenSheet.NONE -> Unit
    }
}

@Composable
private fun TopBar(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onColor: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "LUMORA",
            color = Lumora.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 4.sp,
            modifier = Modifier.weight(1f),
        )
        if (state.capabilities.hasFlash) {
            IconButton(onClick = viewModel::cycleFlash) {
                val icon = when (state.flash) {
                    FlashMode.OFF -> Icons.Rounded.FlashOff
                    FlashMode.AUTO -> Icons.Rounded.FlashAuto
                    FlashMode.ON -> Icons.Rounded.FlashOn
                }
                Icon(icon, "Flash", tint = Lumora.TextPrimary)
            }
        }
        if (state.hasFrontCamera) {
            IconButton(onClick = {
                viewModel.changeRequest { it.copy(lens = if (it.lens == Lens.BACK) Lens.FRONT else Lens.BACK) }
            }) { Icon(Icons.Rounded.Cameraswitch, "Ganti kamera", tint = Lumora.TextPrimary) }
        }
        IconButton(onClick = onColor) {
            Icon(Icons.Rounded.Palette, "Warna", tint = Lumora.TextPrimary)
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Rounded.Settings, "Pengaturan", tint = Lumora.TextPrimary)
        }
    }
}

/** Compact readout of the real camera values. Tapping opens the pro controls. */
@Composable
private fun QuickSettings(
    state: CameraUiState,
    exposure: LiveExposure,
    onIsoLock: () -> Unit,
    onClick: () -> Unit,
) {
    val values = buildList {
        add("SHUTTER" to ((state.pro.exposureNs ?: exposure.exposureNs)?.let(::formatShutter) ?: "—"))
        add("WB" to state.pro.whiteBalance.label)
        val focus = when {
            state.capabilities.focusKind == FocusKind.FIXED -> "Tetap"
            state.pro.focusDistance == null -> "AF"
            else -> "MF"
        }
        add("FOKUS" to focus)
        if (state.request.mode == CaptureMode.VIDEO) {
            add("RES" to state.request.resolution.label)
            add("FPS" to state.request.fps.toString())
            add("STAB" to state.capabilities.activeStabilization.label)
        } else if (state.request.mode == CaptureMode.PHOTO && state.request.raw && state.capabilities.rawSupported) {
            add("FORMAT" to "RAW+JPG")
        }
        if (state.capabilities.activeEnhance != Enhance.OFF) {
            add("OLAHAN" to state.capabilities.activeEnhance.label)
        }
        if (state.capabilities.lutRecorded) add("LUT" to "REKAM")
        else if (state.capabilities.lutShown) add("LUT" to "MONITOR")
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        IsoLock(state.pro.isoLocked, (state.pro.iso ?: exposure.iso)?.toString() ?: "—", onIsoLock)
        values.forEach { (label, value) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = Lumora.TextSecondary, fontSize = 10.sp)
                Text(value, color = Lumora.TextPrimary, fontSize = 13.sp)
            }
        }
    }
}

/** Tap to lock ISO where it is; tap again for automatic. */
@Composable
private fun IsoLock(locked: Boolean, value: String, onToggle: () -> Unit) {
    val color = if (locked) Lumora.TextPrimary else Lumora.TextSecondary
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (locked) Lumora.Surface else Color.Transparent)
            .clickable(onClickLabel = if (locked) "Buka kunci ISO" else "Kunci ISO", onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, Modifier.size(14.dp), color)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ISO", color = Lumora.TextSecondary, fontSize = 10.sp)
            Text(value, color = Lumora.TextPrimary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ModeSelector(selected: CaptureMode, onSelect: (CaptureMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        CaptureMode.entries.forEach { mode ->
            val color by animateColorAsState(
                if (mode == selected) Lumora.TextPrimary else Lumora.TextSecondary,
                label = "mode",
            )
            Text(
                mode.label,
                color = color,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable { onSelect(mode) }.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun CaptureButton(mode: CaptureMode, recording: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val innerSize by animateDpAsState(if (recording) 28.dp else 58.dp, label = "shutter")
    val color = if (mode == CaptureMode.VIDEO) Lumora.Record else Lumora.TextPrimary
    Box(
        Modifier
            .size(72.dp)
            .border(3.dp, Lumora.TextPrimary, CircleShape)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = "Ambil gambar", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(innerSize)
                .clip(if (recording) RoundedCornerShape(6.dp) else CircleShape)
                .background(if (enabled) color else color.copy(alpha = 0.3f)),
        )
    }
}

@Composable
private fun GalleryButton(item: MediaItem?, onOpen: () -> Unit) {
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Lumora.Surface)
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        val thumbnail = item?.thumbnail
        if (thumbnail != null) {
            Image(
                thumbnail.asImageBitmap(),
                contentDescription = "Galeri",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Rounded.PhotoLibrary, "Galeri", tint = Lumora.TextSecondary)
        }
    }
}

/** Zoom steps and extra lenses. The active button shows the live value. */
@Composable
private fun ZoomBar(state: CameraUiState, onSelect: (ZoomChoice) -> Unit, modifier: Modifier = Modifier) {
    val caps = state.capabilities
    val activeAux = state.request.auxCameraId
    val choices = zoomChoices(caps.minZoom, state.maxUsableZoom, caps.auxLenses, activeAux)
    val active = choices.lastOrNull { it.cameraId == activeAux && it.zoom <= state.zoom + 0.01f }
        ?: choices.firstOrNull { it.cameraId == activeAux }
    val lensFactor = caps.auxLenses.firstOrNull { it.cameraId == activeAux }?.factor ?: 1f

    Row(
        modifier.padding(8.dp).background(Lumora.Background.copy(alpha = 0.6f), RoundedCornerShape(24.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        choices.forEach { choice ->
            val selected = choice == active
            val value = if (selected) lensFactor * state.zoom else choice.factor
            val label = String.format(Locale.US, "%.1f", value).removeSuffix(".0") + "×"
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (selected) Lumora.Surface else Color.Transparent)
                    .clickable(onClickLabel = "Zoom $label") { onSelect(choice) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (selected) Lumora.TextPrimary else Lumora.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        fontSize = 13.sp,
        modifier = modifier
            .padding(8.dp)
            .background(Lumora.Background.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}
