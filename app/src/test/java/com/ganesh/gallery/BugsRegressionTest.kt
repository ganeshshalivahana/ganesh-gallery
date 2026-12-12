package com.ganesh.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for pure logic fixed in the bugs.md B17+ pass. */
class BugsRegressionTest {

    @Test
    fun collageCells_emptyAndSingle() {
        assertTrue(collageCells(0, 0).isEmpty())
        val single = collageCells(3, 1)
        assertEquals(1, single.size)
        assertEquals(0f, single[0].left, 0.001f)
        assertEquals(1f, single[0].width, 0.001f)
        assertEquals(1f, single[0].height, 0.001f)
    }

    @Test
    fun collageCells_allTemplatesStayInBoundsAndDoNotOverlap() {
        for (template in 0..3) {
            for (count in 2..9) {
                val cells = collageCells(template, count)
                assertEquals("template=$template count=$count", count, cells.size)
                for (c in cells) {
                    assertTrue(c.left >= 0f && c.top >= 0f)
                    assertTrue(c.width > 0f && c.height > 0f)
                    assertTrue("right=${c.left + c.width}", c.left + c.width <= 1.001f)
                    assertTrue("bottom=${c.top + c.height}", c.top + c.height <= 1.001f)
                }
                for (i in cells.indices) {
                    for (j in i + 1 until cells.size) {
                        val a = cells[i]; val b = cells[j]
                        val overlapX = minOf(a.left + a.width, b.left + b.width) - maxOf(a.left, b.left)
                        val overlapY = minOf(a.top + a.height, b.top + b.height) - maxOf(a.top, b.top)
                        assertTrue(
                            "overlap template=$template count=$count i=$i j=$j",
                            overlapX <= 0.001f || overlapY <= 0.001f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun aspectRatioOf_knownAndUnknown() {
        assertEquals(1f, aspectRatioOf("Square"), 0.001f)
        assertEquals(0.8f, aspectRatioOf("4:5"), 0.001f)
        assertEquals(16f / 9f, aspectRatioOf("16:9"), 0.001f)
        assertEquals(0f, aspectRatioOf("Free"), 0.001f)
        assertEquals(0f, aspectRatioOf("nonsense"), 0.001f)
    }

    @Test
    fun webDavTargetUrl_joinsAndEncodes() {
        assertEquals(
            "https://nas.local/dav/GaneshGallery/my%20photo.jpg",
            WebDavBackup.targetUrl("https://nas.local/dav/", "my photo.jpg")
        )
        assertEquals(
            "https://nas.local/dav/GaneshGallery/a.jpg",
            WebDavBackup.targetUrl("https://nas.local/dav", "a.jpg")
        )
        assertEquals("https://nas.local/dav/GaneshGallery", WebDavBackup.folderUrl("https://nas.local/dav///"))
    }

    @Test
    fun warpRamp_endpointsAndMonotonic() {
        assertEquals(0f, VideoRender.warpRamp(0f), 0.001f)
        assertEquals(1f, VideoRender.warpRamp(1f), 0.001f)
        var prev = -1f
        for (i in 0..20) {
            val v = VideoRender.warpRamp(i / 20f)
            assertTrue("not monotonic at $i", v >= prev)
            prev = v
        }
        // slow start: halfway through time, less than halfway through the clip
        assertTrue(VideoRender.warpRamp(0.5f) < 0.5f)
    }

    @Test
    fun blendMatrixWithIdentity_amounts() {
        // literal matrix (android.graphics.ColorMatrix is not available in unit tests)
        val m = floatArrayOf(1.2f, 0.1f, 0f, 0f, 10f, 0f, 0.9f, 0f, 0f, 5f, 0f, 0f, 1.1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
        val full = blendMatrixWithIdentity(m, 1f)
        assertEquals(m[0], full[0], 0.0001f)
        val none = blendMatrixWithIdentity(m, 0f)
        assertEquals(1f, none[0], 0.0001f)
        assertEquals(0f, none[1], 0.0001f)
        val half = blendMatrixWithIdentity(m, 0.5f)
        assertEquals((m[0] + 1f) / 2f, half[0], 0.0001f)
    }

    @Test
    fun parseExifDate_validAndInvalid() {
        assertTrue(PhotoRepository.parseExifDate("2026:01:02 03:04:05") > 0L)
        assertEquals(0L, PhotoRepository.parseExifDate("not a date"))
        assertEquals(0L, PhotoRepository.parseExifDate(""))
    }
}
