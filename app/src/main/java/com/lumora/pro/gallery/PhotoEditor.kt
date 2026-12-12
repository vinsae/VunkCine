package com.lumora.pro.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import com.lumora.pro.color.Lut3D
import com.lumora.pro.storage.MediaStorage
import java.io.IOException

/** Applies a LUT to photos. Never touches the original. Every function blocks. */
class PhotoEditor(private val context: Context, private val storage: MediaStorage = MediaStorage(context)) {
    private val resolver = context.contentResolver

    /** Decodes [file] into a mutable bitmap whose long side is at most [maxSide]. */
    fun load(file: MediaFile, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, file.uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            val longSide = maxOf(info.size.width, info.size.height)
            if (longSide > maxSide) {
                val scale = maxSide.toFloat() / longSide
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }

    /** Grades [bitmap] in place, one row at a time to keep memory low. */
    fun apply(bitmap: Bitmap, lut: Lut3D) {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            lut.apply(row)
            bitmap.setPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
        }
    }

    /** Saves a graded JPEG next to the original, capped at [MAX_SAVE_SIDE] to avoid running out of memory. */
    fun saveCopy(file: MediaFile, lut: Lut3D) {
        val bitmap = load(file, MAX_SAVE_SIDE)
        try {
            apply(bitmap, lut)
            val name = file.name.substringBeforeLast('.') + "_COLOR_" + storage.newName("IMG").takeLast(10)
            val values = storage.values(name, "jpg", "image/jpeg").apply {
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Tidak bisa membuat file baru")
            try {
                val output = resolver.openOutputStream(target) ?: throw IOException("Tidak bisa menulis file")
                output.use {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) {
                        throw IOException("Gagal mengompres foto")
                    }
                }
                copyExif(file.uri, target)
                resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(target, null, null)
                throw e
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Keeps the capture settings. Orientation is not copied: the pixels are already upright. */
    private fun copyExif(from: Uri, to: Uri) {
        runCatching {
            val source = resolver.openInputStream(from)?.use { ExifInterface(it) } ?: return
            resolver.openFileDescriptor(to, "rw")?.use { descriptor ->
                val target = ExifInterface(descriptor.fileDescriptor)
                EXIF_TAGS.forEach { tag -> source.getAttribute(tag)?.let { target.setAttribute(tag, it) } }
                target.saveAttributes()
            }
        }
    }

    companion object {
        const val PREVIEW_SIDE = 1024
        private const val MAX_SAVE_SIDE = 4096
        private const val JPEG_QUALITY = 95

        @Suppress("DEPRECATION")
        private val EXIF_TAGS = listOf(
            ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_DATETIME,
        )
    }
}
