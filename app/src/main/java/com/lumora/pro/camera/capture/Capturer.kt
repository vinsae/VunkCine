package com.lumora.pro.camera.capture

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

sealed interface RecordingEvent {
    data class Progress(val seconds: Int) : RecordingEvent
    data class Finished(val saved: Boolean, val message: String) : RecordingEvent
}

/** Takes photos, video and Live Photos into DCIM/LUMORA. Call from the main thread. */
class Capturer(private val context: Context, private val storage: MediaStorage) {
    private val executor = ContextCompat.getMainExecutor(context)
    private var recording: Recording? = null

    val isRecording: Boolean get() = recording != null

    /** @param raw true when [imageCapture] was built for RAW + JPEG output. */
    fun takePhoto(
        imageCapture: ImageCapture,
        raw: Boolean,
        baseName: String = storage.newName("IMG"),
        onResult: (error: String?) -> Unit,
    ) {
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
        val jpeg = photoOptions(baseName, "jpg", "image/jpeg")
        if (raw) {
            val dng = photoOptions(baseName, "dng", "image/x-adobe-dng")
            imageCapture.takePicture(dng, jpeg, executor, callback)
        } else {
            imageCapture.takePicture(jpeg, executor, callback)
        }
    }

    private fun photoOptions(baseName: String, extension: String, mimeType: String) =
        ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            storage.values(baseName, extension, mimeType),
        ).build()

    fun startRecording(
        videoCapture: VideoCapture<Recorder>,
        withAudio: Boolean,
        onEvent: (RecordingEvent) -> Unit,
    ) {
        if (recording != null) return
        record(videoCapture, storage.newName("VID"), withAudio) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    onEvent(RecordingEvent.Progress(seconds.toInt()))
                }
                is VideoRecordEvent.Finalize -> {
                    val saved = event.isUsable()
                    val message = if (saved) "Video tersimpan" else "Rekaman gagal (kode ${event.error})"
                    onEvent(RecordingEvent.Finished(saved, message))
                }
                else -> Unit
            }
        }
    }

    /**
     * Records a short motion clip around a still. Both files share one base name so the gallery
     * can pair them. The clip starts at the shutter press; there is no pre-shutter buffer.
     * @return the message to show
     */
    suspend fun takeLivePhoto(
        imageCapture: ImageCapture,
        videoCapture: VideoCapture<Recorder>,
        withAudio: Boolean,
    ): String {
        check(recording == null) { "Masih merekam" }
        val baseName = storage.newName("LIVE")
        val started = CompletableDeferred<Unit>()
        val clip = CompletableDeferred<Uri?>()
        record(videoCapture, baseName, withAudio) { event ->
            when (event) {
                is VideoRecordEvent.Start -> started.complete(Unit)
                is VideoRecordEvent.Finalize -> {
                    started.complete(Unit)
                    clip.complete(event.outputResults.outputUri.takeIf { event.isUsable() })
                }
                else -> Unit
            }
        }
        try {
            checkNotNull(withTimeoutOrNull(TIMEOUT_MS) { started.await() }) { "Perekam tidak merespons" }
            val photo = CompletableDeferred<String?>()
            takePhoto(imageCapture, raw = false, baseName = baseName) { photo.complete(it) }
            delay(CLIP_MS)
            stopRecording()
            val photoError = photo.await()
            val clipUri = withTimeoutOrNull(TIMEOUT_MS) { clip.await() }
            if (photoError != null) {
                // A clip without its still is useless.
                clipUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                return photoError
            }
            return if (clipUri != null) "Live Photo tersimpan" else "Foto tersimpan, klip gerak gagal"
        } finally {
            stopRecording()
        }
    }

    @SuppressLint("MissingPermission") // withAudio is only true when the permission is granted.
    private fun record(
        videoCapture: VideoCapture<Recorder>,
        baseName: String,
        withAudio: Boolean,
        listener: (VideoRecordEvent) -> Unit,
    ) {
        check(storage.freeBytes() > MIN_FREE_BYTES) { "Penyimpanan hampir penuh" }
        val output = MediaStoreOutputOptions
            .Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(storage.values(baseName, "mp4", "video/mp4"))
            .build()
        val pending = videoCapture.output.prepareRecording(context, output)
        if (withAudio) pending.withAudioEnabled()

        recording = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) recording = null
            listener(event)
        }
    }

    /** Some errors (camera closed, disk full) still leave a playable file. */
    private fun VideoRecordEvent.Finalize.isUsable() =
        recordingStats.numBytesRecorded > 0 && error != VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA

    fun stopRecording() {
        recording?.stop()
    }

    private companion object {
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
        const val CLIP_MS = 2_500L
        const val TIMEOUT_MS = 5_000L
    }
}
