@file:androidx.annotation.OptIn(markerClass = [androidx.camera.camera2.interop.ExperimentalCamera2Interop::class])

package com.lumora.pro.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import kotlin.math.roundToInt

/**
 * Finds ultra-wide and telephoto cameras that are exposed as separate rear cameras.
 * Many phones keep them hidden from third-party apps, in which case the list is empty.
 */
object LensFinder {

    fun find(cameras: List<CameraInfo>, main: CameraInfo): List<AuxLens> {
        val mainView = viewRatio(main) ?: return emptyList()
        val mainId = Camera2CameraInfo.from(main).cameraId
        return cameras
            .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            .mapNotNull { info ->
                val camera2 = Camera2CameraInfo.from(info)
                // Depth and similar helper sensors cannot take normal pictures.
                val usable = camera2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true
                val view = viewRatio(info)
                if (camera2.cameraId == mainId || !usable || view == null) return@mapNotNull null
                val factor = (view / mainView * 10).roundToInt() / 10f
                // Similar fields of view are usually low quality macro or depth cameras.
                if (factor < 0.8f || factor > 1.6f) AuxLens(camera2.cameraId, factor) else null
            }
            .distinctBy { it.factor }
            .sortedBy { it.factor }
    }

    fun selectorFor(cameraId: String): CameraSelector = CameraSelector.Builder()
        .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == cameraId } }
        .build()

    /** Focal length relative to sensor width: larger means a narrower view. */
    private fun viewRatio(info: CameraInfo): Float? {
        val camera2 = Camera2CameraInfo.from(info)
        val focal = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.firstOrNull() ?: return null
        val width = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            ?.width?.takeIf { it > 0f } ?: return null
        return focal / width
    }
}
