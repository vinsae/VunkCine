package com.lumora.pro.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaModelsTest {
    @Test
    fun formatsSizes() {
        assertEquals("512 KB", formatSize(512L * 1024))
        assertEquals("1.5 MB", formatSize(1_572_864))
        assertEquals("2.00 GB", formatSize(2L shl 30))
    }

    @Test
    fun formatsDurations() {
        assertEquals("0:03", formatDuration(2_500))
        assertEquals("1:05", formatDuration(65_000))
    }

    @Test
    fun pairsLivePhotoStillWithItsClip() {
        val entries = groupMedia(listOf(file(1, "LIVE_a.jpg", "image/jpeg"), file(2, "LIVE_a.mp4", "video/mp4")))
        assertEquals(1, entries.size)
        assertEquals(EntryType.LIVE, entries[0].type)
        assertEquals("LIVE_a.mp4", entries[0].motion?.name)
    }

    @Test
    fun pairsRawWithJpegAndSortsNewestFirst() {
        val entries = groupMedia(
            listOf(
                file(1, "IMG_a.jpg", "image/jpeg"),
                file(2, "IMG_a.dng", "image/x-adobe-dng"),
                file(3, "VID_b.mp4", "video/mp4"),
            ),
        )
        assertEquals(listOf("VID_b.mp4", "IMG_a"), entries.map { it.key })
        assertEquals("IMG_a.dng", entries[1].raw?.name)
    }

    @Test
    fun aClipWithoutItsStillStaysAVideo() {
        val entries = groupMedia(listOf(file(1, "LIVE_c.mp4", "video/mp4")))
        assertEquals(EntryType.VIDEO, entries.single().type)
    }

    private fun file(id: Long, name: String, mimeType: String) =
        MediaFile(id, name, mimeType, sizeBytes = 1, addedSeconds = id, width = 0, height = 0, durationMs = 0)
}
