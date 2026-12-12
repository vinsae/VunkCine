package com.lumora.pro.gallery

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GalleryUiState(
    val entries: List<GalleryEntry> = emptyList(),
    val loading: Boolean = true,
    /** Key of the entry open in the viewer. */
    val openKey: String? = null,
    val details: List<Pair<String, String>>? = null,
    val message: String? = null,
) {
    val open: GalleryEntry? get() = entries.firstOrNull { it.key == openKey }
}

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GalleryRepository(application)
    private val _state = MutableStateFlow(GalleryUiState())
    val state = _state.asStateFlow()

    fun load() = runIo("Galeri gagal dimuat") {
        val entries = repository.list()
        _state.update { it.copy(entries = entries, loading = false) }
    }

    fun open(entry: GalleryEntry?) = _state.update { it.copy(openKey = entry?.key, details = null) }

    fun delete(entry: GalleryEntry) = runIo("Gagal menghapus") {
        repository.delete(entry)
        val entries = repository.list()
        _state.update { it.copy(entries = entries, openKey = null, message = "Dihapus") }
    }

    fun export(entry: GalleryEntry, tree: Uri) = runIo("Gagal mengekspor") {
        repository.export(entry, tree)
        showMessage("Diekspor")
    }

    fun showDetails(entry: GalleryEntry) = runIo("Info gagal dibaca") {
        val details = repository.details(entry)
        _state.update { it.copy(details = details) }
    }

    fun hideDetails() = _state.update { it.copy(details = null) }

    fun showMessage(message: String) = _state.update { it.copy(message = message) }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    suspend fun thumbnail(file: MediaFile): Bitmap? = withContext(Dispatchers.IO) { repository.thumbnail(file) }

    suspend fun image(file: MediaFile): Bitmap? =
        withContext(Dispatchers.IO) { runCatching { repository.image(file) }.getOrNull() }

    private fun runIo(failure: String, block: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, message = "$failure: ${e.message}") }
            }
        }
    }
}
