package com.lumora.pro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lumora.pro.camera.CameraViewModel

/** Switches between the camera and the gallery. Leaving the camera screen releases the camera. */
@Composable
fun LumoraApp(camera: CameraViewModel = viewModel()) {
    var showGallery by rememberSaveable { mutableStateOf(false) }

    if (showGallery) {
        val close = {
            showGallery = false
            camera.refreshGallery()
            camera.refreshLuts()
        }
        BackHandler(onBack = close)
        GalleryScreen(onClose = close)
    } else {
        CameraScreen(camera, onOpenGallery = { showGallery = true })
    }
}
