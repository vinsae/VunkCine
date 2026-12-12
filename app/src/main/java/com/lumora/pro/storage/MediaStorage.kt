package com.lumora.pro.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Size
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MediaItem(val uri: Uri, val mimeType: String, val thumbnail: Bitmap?)

/** MediaStore access for DCIM/LUMORA. The app only reads files it created, so no storage permission is needed. */
class MediaStorage(private val context: Context) {

    fun newValues(prefix: String, extension: String, mimeType: String): ContentValues {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${prefix}_$stamp.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
        }
    }

    fun freeBytes(): Long = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    /** Newest photo or video made by the app. Blocking: call from a background thread. */
    fun latest(): MediaItem? {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE)
        context.contentResolver.query(
            collection,
            columns,
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("$FOLDER%"),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.MediaColumns._ID} DESC",
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val id = cursor.getLong(0)
            val mime = cursor.getString(1) ?: return null
            val base = if (mime.startsWith("video")) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val uri = ContentUris.withAppendedId(base, id)
            val thumbnail = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(THUMBNAIL_PX, THUMBNAIL_PX), null)
            }.getOrNull()
            return MediaItem(uri, mime, thumbnail)
        }
        return null
    }

    private companion object {
        val FOLDER = "${Environment.DIRECTORY_DCIM}/LUMORA"
        const val THUMBNAIL_PX = 160
    }
}
