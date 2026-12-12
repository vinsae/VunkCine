package com.lumora.pro.gallery

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import java.util.Locale

/** One file in DCIM/LUMORA. */
data class MediaFile(
    val id: Long,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val addedSeconds: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
) {
    val uri: Uri
        get() = ContentUris.withAppendedId(
            if (mimeType.startsWith("video")) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            },
            id,
        )
}

enum class EntryType { PHOTO, VIDEO, LIVE }

/**
 * One gallery tile.
 * @param primary the file that is shown: the still of a Live Photo, the JPEG of a RAW pair
 * @param motion the clip of a Live Photo
 * @param raw the DNG saved next to a JPEG
 */
data class GalleryEntry(
    val key: String,
    val type: EntryType,
    val primary: MediaFile,
    val motion: MediaFile? = null,
    val raw: MediaFile? = null,
) {
    val files: List<MediaFile> get() = listOfNotNull(primary, motion, raw)
}

/** Groups files that share a base name into entries, newest first. */
fun groupMedia(files: List<MediaFile>): List<GalleryEntry> =
    files.groupBy { it.name.substringBeforeLast('.') }
        .flatMap { (baseName, group) -> toEntries(baseName, group) }
        .sortedWith(compareByDescending<GalleryEntry> { it.primary.addedSeconds }.thenByDescending { it.primary.id })

private fun toEntries(baseName: String, group: List<MediaFile>): List<GalleryEntry> {
    val jpeg = group.firstOrNull { it.mimeType == "image/jpeg" }
    val clip = group.firstOrNull { it.mimeType.startsWith("video") }
    if (jpeg != null && clip != null && baseName.startsWith("LIVE_")) {
        return listOf(GalleryEntry(baseName, EntryType.LIVE, jpeg, motion = clip))
    }
    val dng = group.firstOrNull { it.mimeType == "image/x-adobe-dng" }
    if (jpeg != null && dng != null) {
        return listOf(GalleryEntry(baseName, EntryType.PHOTO, jpeg, raw = dng))
    }
    return group.map {
        val type = if (it.mimeType.startsWith("video")) EntryType.VIDEO else EntryType.PHOTO
        GalleryEntry(it.name, type, it)
    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format(Locale.US, "%d KB", bytes / 1024)
}

fun formatDuration(ms: Long): String {
    val seconds = (ms + 500) / 1000
    return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}
