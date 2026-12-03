package com.warraq.scanner

import com.warraq.scanner.core.EdgeDetector
import com.warraq.scanner.core.FileNames
import com.warraq.scanner.core.ImageFilters
import com.warraq.scanner.core.JpegPdfWriter
import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.core.Perspective
import com.warraq.scanner.core.Pt
import com.warraq.scanner.core.Quad
import com.warraq.scanner.core.distance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class CoreTest {
    private val w = 300
    private val h = 400

    private fun sheet() = IntArray(w * h) { i ->
        if (i % w in 45..254 && i / w in 50..349) 225 else 55
    }

    private fun argb(v: Int) = (255 shl 24) or (v shl 16) or (v shl 8) or v

    @Test
    fun findsSheetOnDarkTable() {
        val found = EdgeDetector.detect(sheet(), w, h)
        assertNotNull(found)
        val expected = Quad(Pt(.15f, .125f), Pt(.85f, .125f), Pt(.85f, .875f), Pt(.15f, .875f))
        found!!.points().zip(expected.points()).forEach { (a, b) -> assertTrue(distance(a, b) < 0.025f) }
    }

    @Test
    fun blankImageHasNoSheet() {
        assertNull(EdgeDetector.detect(IntArray(w * h) { 128 }, w, h))
    }

    @Test
    fun warpExtractsTheSheet() {
        val pixels = sheet().map(::argb).toIntArray()
        val quad = Quad(Pt(45f, 50f), Pt(255f, 50f), Pt(255f, 350f), Pt(45f, 350f))
        val out = Perspective.warp(pixels, w, h, quad, 210, 300)
        assertTrue(out.all { ImageFilters.luminance(it) > 200 })
    }

    @Test
    fun shadowIsRemoved() {
        val pixels = IntArray(w * h) { argb((230 - 120 * (it % w) / w)) }
        val out = ImageFilters.apply(pixels, w, h, PageFilter.NATURAL)
        val left = ImageFilters.luminance(out[200 * w + 20])
        val right = ImageFilters.luminance(out[200 * w + 280])
        assertTrue(kotlin.math.abs(left - right) < 12)
    }

    @Test
    fun pdfHasHeaderAndPageCount() {
        val bytes = ByteArrayOutputStream()
        JpegPdfWriter(bytes).apply {
            addPage(byteArrayOf(1, 2, 3), 100, 200)
            addPage(byteArrayOf(4, 5, 6), 200, 100)
            finish()
        }
        val text = bytes.toString("ISO-8859-1")
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("/Count 2"))
    }

    @Test
    fun namesAreSanitized() {
        assertEquals("عقد 2026", FileNames.sanitize(" ../عقد/2026 ").replace("  ", " "))
        assertEquals("", FileNames.sanitize("???"))
    }
}
