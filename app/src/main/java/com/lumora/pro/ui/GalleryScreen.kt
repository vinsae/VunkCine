package com.lumora.pro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumora.pro.gallery.EntryType
import com.lumora.pro.gallery.GalleryEntry
import com.lumora.pro.gallery.GalleryViewModel
import com.lumora.pro.gallery.formatDuration
import com.lumora.pro.ui.theme.Lumora
import kotlinx.coroutines.delay

@Composable
fun GalleryScreen(onClose: () -> Unit, viewModel: GalleryViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }
    state.message?.let { message ->
        LaunchedEffect(message) {
            delay(2_500)
            viewModel.dismissMessage()
        }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val open = state.open
        var editing by rememberSaveable(state.openKey) { mutableStateOf(false) }
        if (open != null && editing) {
            PhotoEditorScreen(open.primary, onClose = { saved ->
                editing = false
                if (saved) {
                    viewModel.open(null)
                    viewModel.load()
                    viewModel.showMessage("Salinan berwarna tersimpan")
                }
            })
        } else if (open != null) {
            MediaViewer(open, state.details, viewModel, onEdit = { editing = true })
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = Lumora.TextPrimary)
                    }
                    Text("Galeri", color = Lumora.TextPrimary, fontSize = 18.sp)
                }
                when {
                    state.loading -> Hint("Memuat…")
                    state.entries.isEmpty() -> Hint("Belum ada foto atau video")
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(state.entries, key = { it.key }) { Tile(it, viewModel) }
                    }
                }
            }
        }
        state.message?.let {
            Text(
                it,
                color = Lumora.TextPrimary,
                modifier = Modifier.align(Alignment.Center).background(Lumora.Surface).padding(12.dp),
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, color = Lumora.TextSecondary) }
}

@Composable
private fun Tile(entry: GalleryEntry, viewModel: GalleryViewModel) {
    val thumbnail by produceState<Bitmap?>(null, entry.primary.uri) { value = viewModel.thumbnail(entry.primary) }
    Box(Modifier.aspectRatio(1f).background(Lumora.Surface).clickable { viewModel.open(entry) }) {
        thumbnail?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = entry.primary.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val corner = Modifier.align(Alignment.BottomStart).padding(6.dp)
        when {
            entry.type == EntryType.LIVE -> Icon(Icons.Rounded.MotionPhotosOn, "Live Photo", corner, Lumora.TextPrimary)
            entry.type == EntryType.VIDEO -> Row(corner, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayCircle, "Video", tint = Lumora.TextPrimary)
                Text(formatDuration(entry.primary.durationMs), color = Lumora.TextPrimary, fontSize = 12.sp)
            }
            entry.raw != null -> Text("RAW", corner.fillMaxWidth(), Lumora.TextPrimary, fontSize = 11.sp)
        }
    }
}
