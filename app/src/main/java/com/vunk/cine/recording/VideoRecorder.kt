package com.vunk.cine.recording

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records one clip into Movies/VunkCine. Create a new instance per clip. */
class VideoRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null

    fun start(size: Size, fps: Int, withAudio: Boolean, onLimitReached: () -> Unit): Surface {
        val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
        if (free < MIN_FREE_BYTES) throw IOException("Penyimpanan hampir penuh")
        try {
            val resolver = context.contentResolver
            val name = "CINE_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/VunkCine")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val target = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Tidak bisa membuat file video")
            uri = target
            val descriptor = resolver.openFileDescriptor(target, "rw")
                ?: throw IOException("Tidak bisa membuka file video")
            file = descriptor

            val media = newRecorder()
            recorder = media
            if (withAudio) media.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            media.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            media.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            media.setOutputFile(descriptor.fileDescriptor)
            media.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            media.setVideoSize(size.width, size.height)
            media.setVideoFrameRate(fps)
            media.setVideoEncodingBitRate(bitrateFor(size, fps))
            if (withAudio) {
                media.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                media.setAudioSamplingRate(48_000)
                media.setAudioEncodingBitRate(192_000)
            }
            media.setMaxFileSize(free - RESERVED_BYTES)
            media.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) onLimitReached()
            }
            media.setOnErrorListener { _, _, _ -> onLimitReached() }
            media.prepare()
            media.start()
            return media.surface
        } catch (e: Exception) {
            discard()
            throw IOException("Gagal mulai merekam: ${e.message}", e)
        }
    }

    /** Finalizes the clip. Returns false when nothing usable was recorded. */
    fun stop(): Boolean {
        val media = recorder ?: return false
        // stop() throws if no frame reached the encoder.
        val saved = runCatching { media.stop() }.isSuccess
        if (!saved) {
            discard()
            return false
        }
        closeResources()
        uri?.let {
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(it, done, null, null)
        }
        uri = null
        return true
    }

    private fun discard() {
        closeResources()
        uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        uri = null
    }

    private fun closeResources() {
        recorder?.release()
        recorder = null
        runCatching { file?.close() }
        file = null
    }

    @Suppress("DEPRECATION")
    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    /** About 0.25 bits per pixel: ~16 Mbps at 1080p30. */
    private fun bitrateFor(size: Size, fps: Int): Int =
        (size.width.toLong() * size.height * fps / 4).coerceAtMost(80_000_000L).toInt()

    private companion object {
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
        const val RESERVED_BYTES = 200L * 1024 * 1024
    }
}
