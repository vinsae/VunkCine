package com.lumora.pro.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lumora.pro.gallery.EntryType
import com.lumora.pro.gallery.GalleryEntry
import com.lumora.pro.gallery.GalleryViewModel
import com.lumora.pro.ui.theme.Lumora

@Composable
fun MediaViewer(
    entry: GalleryEntry,
    details: List<Pair<String, String>>?,
    viewModel: GalleryViewModel,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    var playing by remember(entry.key) { mutableStateOf(false) }
    var confirmDelete by remember(entry.key) { mutableStateOf(false) }
    val exportFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree?.let { viewModel.export(entry, it) }
    }
    BackHandler { viewModel.open(null) }

    Column(Modifier.fillMaxSize()) {
        IconButton(onClick = { viewModel.open(null) }) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = Lumora.TextPrimary)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val motion = entry.motion
            when {
                entry.type == EntryType.VIDEO -> Video(entry.primary.uri, onFinished = {})
                motion != null && playing -> Video(motion.uri, onFinished = { playing = false })
                else -> Photo(entry, viewModel)
            }
        }
        if (entry.motion != null) {
            TextButton(onClick = { playing = !playing }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (playing) "Lihat foto" else "Putar Live", color = Lumora.TextPrimary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (entry.type != EntryType.VIDEO) Action(Icons.Rounded.Palette, "Warna", onEdit)
            Action(Icons.Rounded.Info, "Info") { viewModel.showDetails(entry) }
            Action(Icons.Rounded.Share, "Bagikan") {
                if (!share(context, entry)) viewModel.showMessage("Tidak ada aplikasi untuk berbagi")
            }
            Action(Icons.Rounded.SaveAlt, "Ekspor") {
                try {
                    exportFolder.launch(null)
                } catch (e: ActivityNotFoundException) {
                    viewModel.showMessage("Pemilih folder tidak tersedia")
                }
            }
            Action(Icons.Rounded.Delete, "Hapus") { confirmDelete = true }
        }
    }

    if (details != null) {
        AlertDialog(
            onDismissRequest = viewModel::hideDetails,
            confirmButton = { TextButton(onClick = viewModel::hideDetails) { Text("Tutup") } },
            title = { Text("Info") },
            text = { Column { details.forEach { (label, value) -> Text("$label: $value") } } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(entry)
                }) { Text("Hapus", color = Lumora.Record) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Batal") } },
            title = { Text("Hapus ${entry.files.size} file?") },
            text = { Text("File dihapus permanen dari HP.") },
        )
    }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, label, tint = Lumora.TextPrimary) }
}

@Composable
private fun Photo(entry: GalleryEntry, viewModel: GalleryViewModel) {
    val bitmap by produceState<Bitmap?>(null, entry.primary.uri) { value = viewModel.image(entry.primary) }
    val current = bitmap
    if (current == null) {
        Text("Memuat…", color = Lumora.TextSecondary)
    } else {
        Image(
            current.asImageBitmap(),
            contentDescription = entry.primary.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun Video(uri: Uri, onFinished: () -> Unit) {
    key(uri) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    val controls = MediaController(context)
                    controls.setAnchorView(this)
                    setMediaController(controls)
                    setVideoURI(uri)
                    setOnCompletionListener { onFinished() }
                    start()
                }
            },
            onRelease = { it.stopPlayback() },
        )
    }
}

/** @return false when no app can receive the files. */
private fun share(context: Context, entry: GalleryEntry): Boolean {
    val uris = ArrayList(entry.files.map { it.uri })
    val types = entry.files.map { it.mimeType.substringBefore('/') }.distinct()
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(entry.primary.mimeType).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(if (types.size == 1) "${types.first()}/*" else "*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(Intent.createChooser(intent, "Bagikan"))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
