package com.lumora.pro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumora.pro.gallery.EditorViewModel
import com.lumora.pro.gallery.MediaFile
import com.lumora.pro.ui.theme.Lumora

@Composable
fun PhotoEditorScreen(photo: MediaFile, onClose: (saved: Boolean) -> Unit, viewModel: EditorViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(photo.id) { viewModel.start(photo) }
    LaunchedEffect(state.saved) {
        // Read the source of truth: the collected state can still hold the previous photo's result.
        if (viewModel.state.value.saved) {
            viewModel.consumeSaved()
            onClose(true)
        }
    }
    BackHandler { onClose(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onClose(false) }) { Text("Batal", color = Lumora.TextSecondary) }
            TextButton(onClick = viewModel::save, enabled = !state.saving && state.preview != null) {
                Text(if (state.saving) "Menyimpan…" else "Simpan salinan", color = Lumora.TextPrimary)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val preview = state.preview
            if (preview == null) {
                Text("Memuat…", color = Lumora.TextSecondary)
            } else {
                Image(preview.asImageBitmap(), "Pratinjau", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        state.message?.let { Text(it, color = Lumora.Record, modifier = Modifier.padding(horizontal = 16.dp)) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            ColorControls(state.settings, state.imported, viewModel::change, viewModel::import, onDelete = null)
        }
    }
}
