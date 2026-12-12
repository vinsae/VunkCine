package com.lumora.pro.camera.capture

import android.annotation.SuppressLint
import android.content.Context
import android.provider.MediaStore
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import com.lumora.pro.storage.MediaStorage

sealed interface RecordingEvent {
    data class Progress(val seconds: Int) : RecordingEvent
    data class Finished(val saved: Boolean, val message: String) : RecordingEvent
}

/** Takes photos and records video into DCIM/LUMORA. Call from the main thread. */
class Capturer(private val context: Context, private val storage: MediaStorage) {
    private val executor = ContextCompat.getMainExecutor(context)
    private var recording: Recording? = null

    val isRecording: Boolean get() = recording != null

    /** @param raw true when [imageCapture] was built for RAW + JPEG output. */
    fun takePhoto(imageCapture: ImageCapture, raw: Boolean, onResult: (error: String?) -> Unit) {
        var remaining = if (raw) 2 else 1
        var reported = false
        val callback = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                remaining--
                if (remaining == 0 && !reported) {
                    reported = true
                    onResult(null)
                }
            }

            override fun onError(exception: ImageCaptureException) {
                if (reported) return
                reported = true
                onResult("Foto gagal disimpan: ${exception.message}")
            }
        }
        val jpeg = photoOptions("jpg", "image/jpeg")
        if (raw) {
            imageCapture.takePicture(photoOptions("dng", "image/x-adobe-dng"), jpeg, executor, callback)
        } else {
            imageCapture.takePicture(jpeg, executor, callback)
        }
    }

    private fun photoOptions(extension: String, mimeType: String) = ImageCapture.OutputFileOptions.Builder(
        context.contentResolver,
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        storage.newValues("IMG", extension, mimeType),
    ).build()

    @SuppressLint("MissingPermission") // withAudio is only true when the permission is granted.
    fun startRecording(
        videoCapture: VideoCapture<Recorder>,
        withAudio: Boolean,
        onEvent: (RecordingEvent) -> Unit,
    ) {
        if (recording != null) return
        check(storage.freeBytes() > MIN_FREE_BYTES) { "Penyimpanan hampir penuh" }
        val output = MediaStoreOutputOptions
            .Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(storage.newValues("VID", "mp4", "video/mp4"))
            .build()
        val pending = videoCapture.output.prepareRecording(context, output)
        if (withAudio) pending.withAudioEnabled()

        recording = pending.start(executor) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    onEvent(RecordingEvent.Progress(seconds.toInt()))
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    // Some errors (camera closed, disk full) still leave a playable file.
                    val saved = event.recordingStats.numBytesRecorded > 0 &&
                        event.error != VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA
                    val message = if (saved) "Video tersimpan" else "Rekaman gagal (kode ${event.error})"
                    onEvent(RecordingEvent.Finished(saved, message))
                }
                else -> Unit
            }
        }
    }

    fun stopRecording() {
        recording?.stop()
    }

    private companion object {
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
    }
}
