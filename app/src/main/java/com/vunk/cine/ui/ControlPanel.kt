package com.vunk.cine.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vunk.cine.camera.CameraCapabilities
import com.vunk.cine.camera.CameraSettings
import com.vunk.cine.camera.StabilizationMode
import com.vunk.cine.core.StabilizerStrength
import kotlin.math.roundToInt

private enum class Panel(val title: String) {
    ISO("ISO"), SHUTTER("SHUTTER"), FOCUS("FOKUS"), WB("WB"), STAB("STAB"), FORMAT("FORMAT"), ASSIST("ASSIST"),
}

private val SHUTTER_SPEEDS = listOf(25, 30, 50, 60, 100, 120, 250, 500, 1000, 2000)

@Composable
fun ControlPanel(
    settings: CameraSettings,
    caps: CameraCapabilities,
    hasGyroscope: Boolean,
    onChange: ((CameraSettings) -> CameraSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf<Panel?>(null) }

    Column(modifier.padding(8.dp)) {
        when (open) {
            Panel.ISO -> IsoControl(settings, caps, onChange)
            Panel.SHUTTER -> ShutterControl(settings, caps, onChange)
            Panel.FOCUS -> FocusControl(settings, caps, onChange)
            Panel.WB -> Options {
                caps.whiteBalances.forEach { wb ->
                    Chip(wb.label, settings.whiteBalance == wb) { onChange { it.copy(whiteBalance = wb) } }
                }
            }
            Panel.STAB -> StabilizationControl(settings, caps, hasGyroscope, onChange)
            Panel.FORMAT -> Options {
                caps.resolutions.forEach { size ->
                    Chip("${size.height}p", settings.resolution == size) { onChange { it.copy(resolution = size) } }
                }
                caps.fpsOptions.forEach { fps ->
                    Chip("$fps fps", settings.fps == fps) { onChange { it.copy(fps = fps) } }
                }
                if (caps.supportsFlatProfile) {
                    Chip("Flat", settings.flatProfile) { onChange { it.copy(flatProfile = !it.flatProfile) } }
                }
            }
            Panel.ASSIST -> Options {
                Chip("Focus peaking", settings.peaking) { onChange { it.copy(peaking = !it.peaking) } }
                Chip("Zebra", settings.zebra) { onChange { it.copy(zebra = !it.zebra) } }
            }
            null -> Unit
        }
        Options {
            Panel.entries.forEach { panel ->
                Chip(panel.title, open == panel) { open = if (open == panel) null else panel }
            }
        }
    }
}

@Composable
private fun IsoControl(
    settings: CameraSettings,
    caps: CameraCapabilities,
    onChange: ((CameraSettings) -> CameraSettings) -> Unit,
) {
    val range = caps.isoRange
    if (!caps.manualSensor || range == null) return Hint("HP ini tidak mendukung exposure manual")
    AutoChip(settings.autoExposure) { onChange { it.copy(autoExposure = !it.autoExposure) } }
    if (!settings.autoExposure) {
        Hint("ISO ${settings.iso}")
        Slider(
            value = settings.iso.toFloat(),
            onValueChange = { value -> onChange { it.copy(iso = value.roundToInt()) } },
            valueRange = range.lower.toFloat()..range.upper.toFloat(),
        )
    }
}

@Composable
private fun ShutterControl(
    settings: CameraSettings,
    caps: CameraCapabilities,
    onChange: ((CameraSettings) -> CameraSettings) -> Unit,
) {
    if (!caps.manualSensor) return Hint("HP ini tidak mendukung exposure manual")
    Options {
        AutoChip(settings.autoExposure) { onChange { it.copy(autoExposure = !it.autoExposure) } }
        SHUTTER_SPEEDS.filter { it >= settings.fps }.forEach { speed ->
            Chip("1/$speed", !settings.autoExposure && settings.shutter == speed) {
                onChange { it.copy(autoExposure = false, shutter = speed) }
            }
        }
    }
}

@Composable
private fun FocusControl(
    settings: CameraSettings,
    caps: CameraCapabilities,
    onChange: ((CameraSettings) -> CameraSettings) -> Unit,
) {
    if (caps.minFocusDistance <= 0f) return Hint("Lensa ini fixed focus")
    AutoChip(settings.autoFocus) { onChange { it.copy(autoFocus = !it.autoFocus) } }
    if (!settings.autoFocus) {
        Hint("Jauh  ←  fokus  →  Dekat")
        Slider(
            value = settings.focusDistance,
            onValueChange = { value -> onChange { it.copy(focusDistance = value) } },
            valueRange = 0f..caps.minFocusDistance,
        )
    }
}

@Composable
private fun StabilizationControl(
    settings: CameraSettings,
    caps: CameraCapabilities,
    hasGyroscope: Boolean,
    onChange: ((CameraSettings) -> CameraSettings) -> Unit,
) {
    val modes = StabilizationMode.entries.filter {
        when (it) {
            StabilizationMode.OFF -> true
            StabilizationMode.GYRO -> hasGyroscope
            StabilizationMode.SYSTEM -> caps.systemStabilization
        }
    }
    Options {
        modes.forEach { mode ->
            Chip(mode.label, settings.stabilization == mode) { onChange { it.copy(stabilization = mode) } }
        }
    }
    if (settings.stabilization == StabilizationMode.GYRO) {
        Options {
            StabilizerStrength.entries.forEach { strength ->
                val percent = ((strength.crop - 1) * 100).roundToInt()
                Chip("${strength.name} (zoom $percent%)", settings.strength == strength) {
                    onChange { it.copy(strength = strength) }
                }
            }
        }
    }
    if (!hasGyroscope) Hint("HP ini tidak punya giroskop, Gyro EIS tidak tersedia")
}

@Composable
private fun Options(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun AutoChip(auto: Boolean, onClick: () -> Unit) = Chip("Auto", auto, onClick)

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun Hint(text: String) = Text(text, color = Color.White)
