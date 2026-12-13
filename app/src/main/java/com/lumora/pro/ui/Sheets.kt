package com.lumora.pro.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lumora.pro.BuildConfig
import com.lumora.pro.camera.CameraUiState
import com.lumora.pro.camera.CameraViewModel
import com.lumora.pro.camera.CaptureMode
import com.lumora.pro.camera.Enhance
import com.lumora.pro.camera.FocusKind
import com.lumora.pro.camera.StabilizationMode
import com.lumora.pro.camera.formatShutter
import com.lumora.pro.device.CompatibilityReport
import com.lumora.pro.stabilization.StabilizerStrength
import com.lumora.pro.ui.theme.Lumora
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val SHUTTER_DENOMINATORS = listOf(1, 2, 4, 8, 15, 30, 50, 60, 100, 125, 250, 500, 1000, 2000, 4000)
private val BITRATES = listOf(0, 8, 16, 32, 50)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // No scrim: the preview stays visible while adjusting.
    ModalBottomSheet(onDismissRequest = onDismiss, scrimColor = Color.Transparent) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}

@Composable
fun ColorSheet(state: CameraUiState, viewModel: CameraViewModel, onDismiss: () -> Unit) = Sheet(onDismiss) {
    val color = state.color
    SwitchRow("LUT aktif", color.enabled) { viewModel.changeColor(color.copy(enabled = it)) }
    if (!color.enabled) return@Sheet

    if (state.request.mode == CaptureMode.VIDEO) {
        SwitchRow("Rekam LUT ke file video", color.bake) { viewModel.changeColor(color.copy(bake = it)) }
    }
    val status = when {
        !state.ready -> "Menyiapkan…"
        state.capabilities.lutRecorded -> "LUT ikut terekam di file video."
        state.capabilities.lutShown -> "Hanya monitoring: file tetap warna asli."
        else -> "Monitoring LUT tidak bisa bersamaan dengan Gyro Assisted. Ganti stabilisasi atau rekam ke file."
    }
    Text(status, color = Lumora.TextSecondary)
    if (state.request.mode != CaptureMode.VIDEO) {
        Text("Untuk menyimpan warna ke foto: buka di Galeri lalu pilih Warna.", color = Lumora.TextSecondary)
    }
    ColorControls(color, state.importedLuts, viewModel::changeColor, viewModel::importLut, viewModel::deleteLut)
}

@Composable
fun ProSheet(state: CameraUiState, viewModel: CameraViewModel, onDismiss: () -> Unit) = Sheet(onDismiss) {
    val caps = state.capabilities
    val pro = state.pro
    val video = state.request.mode == CaptureMode.VIDEO

    if (state.request.mode == CaptureMode.PHOTO) {
        EnhanceOptions(state, viewModel)
        if (caps.activeEnhance != Enhance.OFF) {
            Text("Matikan olahan untuk memakai kontrol manual dan RAW.", color = Lumora.TextSecondary)
            if (caps.rawSupported) {
                SwitchRow("RAW (DNG) + JPEG", state.request.raw) { on -> viewModel.changeRequest { it.copy(raw = on) } }
            }
            return@Sheet
        }
    }

    Label("Exposure")
    val isoRange = caps.isoRange
    val exposureRange = caps.exposureRangeNs
    if (isoRange == null || exposureRange == null) {
        Unavailable("ISO dan shutter manual")
        if (caps.aeLockSupported) {
            SwitchRow("Kunci ISO/exposure", pro.aeLock) { viewModel.toggleIsoLock() }
        }
    } else {
        Chips {
            Chip("Auto", !pro.manualExposure) { if (pro.manualExposure) viewModel.toggleManualExposure() }
            Chip("Kunci / Manual", pro.manualExposure) { if (!pro.manualExposure) viewModel.toggleManualExposure() }
        }
        val iso = pro.iso
        if (iso != null) {
            Label("ISO $iso")
            // Logarithmic, so low ISO values are as easy to pick as high ones.
            Slider(
                value = ln(iso.toFloat()),
                onValueChange = { value -> viewModel.changePro { it.copy(iso = exp(value).roundToInt()) } },
                valueRange = ln(isoRange.first.toFloat())..ln(isoRange.last.toFloat()),
            )
            Label("Shutter ${pro.exposureNs?.let(::formatShutter)}")
            Chips {
                SHUTTER_DENOMINATORS
                    .filter { !video || it >= state.request.fps }
                    .map { 1_000_000_000.0 / it }
                    .map { it.roundToLong() }
                    .filter { it in exposureRange }
                    .forEach { time ->
                        Chip(formatShutter(time), pro.exposureNs == time) {
                            viewModel.changePro { it.copy(exposureNs = time) }
                        }
                    }
            }
        }
    }

    if (!pro.manualExposure) {
        if (caps.evRange.first < caps.evRange.last) {
            Label("Kompensasi %+.1f EV".format(state.exposureCompensation * caps.evStep))
            Slider(
                value = state.exposureCompensation.toFloat(),
                onValueChange = { viewModel.setExposureCompensation(it.roundToInt()) },
                valueRange = caps.evRange.first.toFloat()..caps.evRange.last.toFloat(),
            )
        } else {
            Unavailable("Kompensasi exposure")
        }
    }

    Label("White balance")
    Chips {
        caps.whiteBalances.forEach { wb ->
            Chip(wb.label, pro.whiteBalance == wb) { viewModel.changePro { it.copy(whiteBalance = wb) } }
        }
    }

    Label(
        when (caps.focusKind) {
            FocusKind.CONTINUOUS -> "Fokus: auto terus-menerus"
            FocusKind.SINGLE -> "Fokus: auto berkala (tiap 3 detik)"
            FocusKind.FIXED -> "Fokus: lensa tetap, tidak bisa auto fokus"
        },
    )
    if (caps.minFocusDistance <= 0f) {
        Unavailable("Fokus manual")
    } else {
        Chips {
            Chip("Auto", pro.focusDistance == null) { viewModel.changePro { it.copy(focusDistance = null) } }
            Chip("Manual", pro.focusDistance != null) { viewModel.changePro { it.copy(focusDistance = 0f) } }
        }
        pro.focusDistance?.let { distance ->
            Label("Jauh  ←  →  Dekat")
            Slider(
                value = distance,
                onValueChange = { value -> viewModel.changePro { it.copy(focusDistance = value) } },
                valueRange = 0f..caps.minFocusDistance,
            )
        }
    }

    if (video) {
        VideoOptions(state, viewModel)
    } else if (state.request.mode == CaptureMode.PHOTO) {
        Label("Format")
        if (caps.rawSupported) {
            SwitchRow("RAW (DNG) + JPEG", state.request.raw) { on -> viewModel.changeRequest { it.copy(raw = on) } }
        } else {
            Unavailable("RAW/DNG")
        }
    }
}

@Composable
private fun EnhanceOptions(state: CameraUiState, viewModel: CameraViewModel) {
    val caps = state.capabilities
    Label("Olahan foto (bawaan HP)")
    if (caps.enhancements.isEmpty()) {
        Unavailable("HDR/Malam bawaan untuk aplikasi pihak ketiga")
        return
    }
    Chips {
        (listOf(Enhance.OFF) + caps.enhancements).forEach { option ->
            Chip(option.label, caps.activeEnhance == option) {
                viewModel.changeRequest { it.copy(enhance = option) }
            }
        }
    }
    if (state.request.lut) Text("Olahan mati selama LUT aktif.", color = Lumora.TextSecondary)
}

@Composable
private fun StabilizationOptions(state: CameraUiState, viewModel: CameraViewModel) {
    val caps = state.capabilities
    Label("Stabilisasi: ${caps.activeStabilization.label}")
    if (!caps.hardwareStabilization && !caps.gyroStabilization) {
        Unavailable("Stabilisasi (tanpa EIS bawaan dan giroskop)")
        return
    }
    Chips {
        StabilizationMode.entries
            .filter { it != StabilizationMode.HARDWARE || caps.hardwareStabilization }
            .filter { it != StabilizationMode.GYRO || caps.gyroStabilization }
            .forEach { mode ->
                Chip(mode.label, state.request.stabilization == mode) {
                    viewModel.changeRequest { it.copy(stabilization = mode) }
                }
            }
    }
    if (caps.activeStabilization == StabilizationMode.GYRO) {
        Chips {
            StabilizerStrength.entries.forEach { strength ->
                val crop = ((strength.crop - 1) * 100).roundToInt()
                Chip("${strength.label} (crop $crop%)", state.strength == strength) {
                    viewModel.changeStrength(strength)
                }
            }
        }
        Text("Gyro Assisted masih eksperimental dan tidak menghilangkan motion blur.", color = Lumora.TextSecondary)
    }
    Text(
        if (caps.opticalStabilization) "OIS: ada di kamera ini" else "OIS: tidak ada",
        color = Lumora.TextSecondary,
    )
}

@Composable
private fun VideoOptions(state: CameraUiState, viewModel: CameraViewModel) {
    val caps = state.capabilities
    Label("Resolusi")
    Chips {
        caps.resolutions.forEach { resolution ->
            Chip(resolution.label, state.request.resolution == resolution) {
                viewModel.changeRequest { it.copy(resolution = resolution) }
            }
        }
    }
    Label("Frame rate")
    if (caps.frameRates.isEmpty()) {
        Unavailable("Pilihan frame rate tetap")
    } else {
        Chips {
            caps.frameRates.forEach { fps ->
                Chip("$fps", state.request.fps == fps) { viewModel.changeRequest { it.copy(fps = fps) } }
            }
        }
    }
    Label("Bitrate")
    Chips {
        BITRATES.forEach { rate ->
            Chip(if (rate == 0) "Auto (tinggi)" else "$rate Mbps", state.request.bitrateMbps == rate) {
                viewModel.changeRequest { it.copy(bitrateMbps = rate) }
            }
        }
    }
    StabilizationOptions(state, viewModel)
}

@Composable
fun SettingsSheet(
    state: CameraUiState,
    viewModel: CameraViewModel,
    onCompatibility: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(onDismiss) {
    val preferences = state.preferences
    Label("Umum")
    SwitchRow("Suara shutter", preferences.shutterSound) { on ->
        viewModel.changePreferences { it.copy(shutterSound = on) }
    }
    SwitchRow("Getaran", preferences.haptics) { on -> viewModel.changePreferences { it.copy(haptics = on) } }
    Label("Kamera")
    SwitchRow("Grid", preferences.grid) { on -> viewModel.changePreferences { it.copy(grid = on) } }
    SwitchRow("Horizon level", preferences.level) { on -> viewModel.changePreferences { it.copy(level = on) } }
    Text("Kamera, mode, resolusi, dan FPS terakhir diingat otomatis.", color = Lumora.TextSecondary)
    Label("Penyimpanan: DCIM/LUMORA")
    LaunchedEffect(Unit) { viewModel.refreshStorageInfo() }
    Text(state.storageInfo ?: "Menghitung…", color = Lumora.TextSecondary)
    Label("Tentang")
    Text("LUMORA PRO ${BuildConfig.VERSION_NAME}")
    Text("Semua data tetap di perangkat. Tanpa akun dan tanpa internet.", color = Lumora.TextSecondary)
    TextButton(onClick = onCompatibility) { Text("Kompatibilitas perangkat") }
}

@Composable
fun CompatibilitySheet(report: CompatibilityReport?, onDismiss: () -> Unit) = Sheet(onDismiss) {
    Text("Kompatibilitas perangkat", style = MaterialTheme.typography.titleMedium)
    if (report == null) {
        Label("Memeriksa…")
        return@Sheet
    }
    report.items.forEach { item ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(item.name)
            Text(item.detail, color = if (item.available) Lumora.TextPrimary else Lumora.TextSecondary)
        }
    }
    Label("Rekomendasi")
    Text(report.recommendation)
}

@Composable
private fun Label(text: String) =
    Text(text, color = Lumora.TextSecondary, style = MaterialTheme.typography.labelLarge)

@Composable
private fun Unavailable(feature: String) =
    Text("$feature tidak tersedia di kamera ini", color = Lumora.TextSecondary)

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
