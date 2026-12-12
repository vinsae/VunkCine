@file:androidx.annotation.OptIn(markerClass = [androidx.camera.camera2.interop.ExperimentalCamera2Interop::class])

package com.lumora.pro.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.ImageCapture

/** Asks the image processor for its best (slower) algorithms on still photos, where offered. */
object PhotoTuning {

    fun apply(builder: ImageCapture.Builder, info: CameraInfo) {
        val camera2 = Camera2CameraInfo.from(info)
        val extender = Camera2Interop.Extender(builder)

        fun request(available: CameraCharacteristics.Key<IntArray>, key: CaptureRequest.Key<Int>, mode: Int) {
            if (camera2.getCameraCharacteristic(available)?.contains(mode) == true) {
                extender.setCaptureRequestOption(key, mode)
            }
        }

        request(
            CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
            CaptureRequest.NOISE_REDUCTION_MODE,
            CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY,
        )
        request(
            CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
            CaptureRequest.EDGE_MODE,
            CameraMetadata.EDGE_MODE_HIGH_QUALITY,
        )
        request(
            CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
            CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
            CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY,
        )
    }
}
