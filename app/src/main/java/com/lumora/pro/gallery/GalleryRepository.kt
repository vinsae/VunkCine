package com.lumora.pro.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Size
import com.lumora.pro.camera.formatShutter
import com.lumora.pro.storage.MediaStorage
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

/** MediaStore access for the gallery. Every function blocks: call from a background thread. */
class GalleryRepository(private val context: Context) {
    private val resolver = context.contentResolver

    fun list(): List<GalleryEntry> {
        val columns = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION,
        )
        val files = mutableListOf<MediaFile>()
        resolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
            columns,
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("${MediaStorage.FOLDER}%"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: continue
                if (!mime.startsWith("video") && !mime.startsWith("image")) continue
                files += MediaFile(
                    id = id,
                    name = name,
                    mimeType = mime,
                    sizeBytes = cursor.getLong(3),
                    addedSeconds = cursor.getLong(4),
                    width = cursor.getInt(5),
                    height = cursor.getInt(6),
                    durationMs = cursor.getLong(7),
                )
            }
        }
        return groupMedia(files)
    }

    fun thumbnail(file: MediaFile): Bitmap? =
        runCatching { resolver.loadThumbnail(file.uri, Size(THUMBNAIL_PX, THUMBNAIL_PX), null) }.getOrNull()

    /** A screen-sized decode of a photo, with its EXIF orientation applied. */
    fun image(file: MediaFile): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, file.uri)) { decoder, info, _ ->
            val longSide = maxOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize(maxOf(1, longSide / PREVIEW_PX))
        }

    fun delete(entry: GalleryEntry) {
        entry.files.forEach { resolver.delete(it.uri, null, null) }
    }

    /** Copies every file of [entry] into the folder the user picked. */
    fun export(entry: GalleryEntry, tree: Uri) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        entry.files.forEach { file ->
            val target = DocumentsContract.createDocument(resolver, folder, file.mimeType, file.name)
                ?: throw IOException("Tidak bisa membuat ${file.name}")
            val input = resolver.openInputStream(file.uri) ?: throw IOException("Tidak bisa membaca ${file.name}")
            input.use { source ->
                val output = resolver.openOutputStream(target) ?: throw IOException("Tidak bisa menulis ${file.name}")
                output.use { source.copyTo(it) }
            }
        }
    }

    /** Label and value pairs read from the files themselves. */
    fun details(entry: GalleryEntry): List<Pair<String, String>> = buildList {
        val file = entry.primary
        add("Nama" to file.name)
        add("Ukuran" to formatSize(entry.files.sumOf { it.sizeBytes }))
        add("Tanggal" to DateFormat.getDateTimeInstance().format(Date(file.addedSeconds * 1000)))
        if (file.width > 0 && file.height > 0) add("Resolusi" to "${file.width} × ${file.height}")
        if (entry.raw != null) add("RAW" to "DNG tersimpan")
        if (entry.type == EntryType.VIDEO) addVideoDetails(file) else addPhotoDetails(file)
    }

    private fun MutableList<Pair<String, String>>.addPhotoDetails(file: MediaFile) {
        val exif = runCatching { resolver.openInputStream(file.uri)?.use { ExifInterface(it) } }.getOrNull()
        @Suppress("DEPRECATION")
        val iso = exif?.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
        val seconds = exif?.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()
        val whiteBalance = when (exif?.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)) {
            ExifInterface.WHITEBALANCE_AUTO -> "Auto"
            ExifInterface.WHITEBALANCE_MANUAL -> "Manual"
            else -> null
        }
        add("ISO" to (iso ?: UNKNOWN))
        add("Shutter" to (seconds?.let { formatShutter((it * 1e9).roundToLong()) } ?: UNKNOWN))
        add("White balance" to (whiteBalance ?: UNKNOWN))
    }

    private fun MutableList<Pair<String, String>>.addVideoDetails(file: MediaFile) {
        add("Durasi" to formatDuration(file.durationMs))
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, file.uri)
            val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.toLongOrNull()
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            if (frames != null && file.durationMs > 0) {
                add("FPS" to String.format(Locale.US, "%.1f", frames * 1000.0 / file.durationMs))
            }
            if (bitrate != null) add("Bitrate" to String.format(Locale.US, "%.1f Mbps", bitrate / 1e6))
        } catch (e: RuntimeException) {
            add("Info video" to "tidak terbaca")
        } finally {
            retriever.release()
        }
        add("ISO / shutter / WB" to "tidak disimpan di file video")
    }

    private companion object {
        const val THUMBNAIL_PX = 320
        const val PREVIEW_PX = 2048
        const val UNKNOWN = "tidak tercatat"
    }
}
