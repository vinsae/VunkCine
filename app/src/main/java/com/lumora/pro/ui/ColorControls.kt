package com.lumora.pro.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumora.pro.color.Adjustments
import com.lumora.pro.color.ColorSettings
import com.lumora.pro.color.Preset
import com.lumora.pro.ui.theme.Lumora
import java.util.Locale

/** Look selection and grade sliders, shared by the camera and the photo editor. */
@Composable
fun ColorControls(
    settings: ColorSettings,
    imported: List<String>,
    onChange: (ColorSettings) -> Unit,
    onImport: (android.net.Uri) -> Unit,
    onDelete: ((String) -> Unit)?,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImport)
    }

    ChipRow {
        Preset.entries.forEach { preset ->
            val selected = settings.importedLut == null && settings.preset == preset
            FilterChip(selected, { onChange(settings.copy(preset = preset, importedLut = null)) }, { Text(preset.label) })
        }
        imported.forEach { name ->
            FilterChip(
                settings.importedLut == name,
                { onChange(settings.copy(importedLut = name)) },
                { Text(name.substringBeforeLast('.')) },
            )
        }
    }
    Row {
        TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import .cube", color = Lumora.TextPrimary) }
        settings.importedLut?.takeIf { onDelete != null }?.let { name ->
            TextButton(onClick = { onDelete?.invoke(name) }) { Text("Hapus LUT ini", color = Lumora.Record) }
        }
    }

    val a = settings.adjustments
    fun update(value: Adjustments) = onChange(settings.copy(adjustments = value))
    Grade("Exposure", a.exposure, 2f) { update(a.copy(exposure = it)) }
    Grade("Kontras", a.contrast) { update(a.copy(contrast = it)) }
    Grade("Saturasi", a.saturation) { update(a.copy(saturation = it)) }
    Grade("Temperatur", a.temperature) { update(a.copy(temperature = it)) }
    Grade("Tint", a.tint) { update(a.copy(tint = it)) }
    Grade("Highlights", a.highlights) { update(a.copy(highlights = it)) }
    Grade("Shadows", a.shadows) { update(a.copy(shadows = it)) }
    TextButton(onClick = { update(Adjustments()) }) { Text("Reset slider", color = Lumora.TextSecondary) }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Grade(label: String, value: Float, range: Float = 1f, onChange: (Float) -> Unit) {
    Text(String.format(Locale.US, "%s %+.2f", label, value), color = Lumora.TextSecondary, fontSize = 12.sp)
    Slider(value = value, onValueChange = onChange, valueRange = -range..range)
}
