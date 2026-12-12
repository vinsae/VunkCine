package com.lumora.pro.gallery

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumora.pro.color.ColorRepository
import com.lumora.pro.color.ColorSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EditorUiState(
    val settings: ColorSettings = ColorSettings(),
    val imported: List<String> = emptyList(),
    val preview: Bitmap? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val message: String? = null,
)

/** Color editing of one photo. Its choices are not written back to the camera settings. */
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val colors = ColorRepository(application)
    private val editor = PhotoEditor(application)
    private val _state = MutableStateFlow(EditorUiState())
    val state = _state.asStateFlow()

    private var file: MediaFile? = null
    private var source: Bitmap? = null
    private var renderJob: Job? = null

    fun start(photo: MediaFile) {
        renderJob?.cancel()
        file = photo
        source = null
        _state.value = EditorUiState(colors.load(), colors.importedNames())
        launchSafely("Foto gagal dibuka") {
            source = withContext(Dispatchers.IO) { editor.load(photo, PhotoEditor.PREVIEW_SIDE) }
            render()
        }
    }

    fun consumeSaved() = _state.update { it.copy(saved = false) }

    fun change(settings: ColorSettings) {
        _state.update { it.copy(settings = settings) }
        render()
    }

    fun import(uri: Uri) {
        launchSafely("Import LUT gagal") {
            val name = withContext(Dispatchers.IO) { colors.import(uri) }
            _state.update { it.copy(imported = colors.importedNames()) }
            change(_state.value.settings.copy(importedLut = name))
        }
    }

    fun save() {
        val photo = file ?: return
        if (_state.value.saving) return
        val settings = _state.value.settings
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) { editor.saveCopy(photo, colors.build(settings)) }
                _state.update { it.copy(saving = false, saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, message = "Gagal menyimpan: ${e.message}") }
            } catch (e: OutOfMemoryError) {
                _state.update { it.copy(saving = false, message = "Memori tidak cukup untuk foto ini") }
            }
        }
    }

    private fun render() {
        val original = source ?: return
        val settings = _state.value.settings
        renderJob?.cancel()
        renderJob = launchSafely("Pratinjau gagal") {
            val result = withContext(Dispatchers.Default) {
                val lut = colors.build(settings)
                ensureActive()
                original.copy(Bitmap.Config.ARGB_8888, true).also { editor.apply(it, lut) }
            }
            _state.update { it.copy(preview = result) }
        }
    }

    private fun launchSafely(failure: String, block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(message = "$failure: ${e.message}") }
        }
    }
}
