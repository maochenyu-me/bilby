package dev.bilby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeekPreviewRepositoryTest {
    @Test
    fun previewFrameUsesTimelineBinarySearchOrRatioFallback() {
        val data = VideoshotData(
            imgXLen = 2,
            imgYLen = 2,
            imgXSize = 160,
            imgYSize = 90,
            image = listOf("https://i0.hdslb.com/a.jpg"),
            index = listOf(0L, 10_000L, 20_000L, 30_000L),
        )
        assertEquals(2, data.resolvePreviewFrameIndex(25_000L, 60_000L))
        assertEquals(Triple("https://i0.hdslb.com/a.jpg", 0, 90), data.getPreviewInfo(25_000L, 60_000L))

        val noIndex = data.copy(index = emptyList())
        assertEquals(3, noIndex.resolvePreviewFrameIndex(55_000L, 60_000L))
        assertNull(noIndex.getPreviewInfo(1L, null))
    }

    @Test
    fun timelineConvertsSecondsWhenIndexLooksLikeSeconds() {
        val data = VideoshotData(
            image = listOf("https://i0.hdslb.com/a.jpg"),
            index = listOf(0L, 10L, 20L),
        )
        assertEquals(listOf(0L, 10_000L, 20_000L), data.resolveTimelineMs(100_000L))
        val msIndex = VideoshotData(image = listOf("https://i0.hdslb.com/a.jpg"), index = listOf(0L, 60_000L, 120_000L))
        assertEquals(listOf(0L, 60_000L, 120_000L), msIndex.resolveTimelineMs(200_000L))
    }
}
