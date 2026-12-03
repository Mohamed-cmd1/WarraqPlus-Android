package com.warraq.scanner.core

import java.io.OutputStream
import java.util.Locale

/**
 * Minimal PDF writer with one full-page JPEG per page. JPEG bytes are embedded as is,
 * which keeps files far smaller than lossless bitmap embedding. Pages are streamed,
 * so only one page is held in memory at a time.
 */
class JpegPdfWriter(private val out: OutputStream) {
    private var position = 0L
    private val offsets = HashMap<Int, Long>()
    private val pageIds = ArrayList<Int>()
    private var nextId = 3 // 1 = catalog, 2 = page tree

    init {
        write("%PDF-1.4\n")
        write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))
    }

    /** [jpeg] must be a 3-component (RGB/YCbCr) JPEG of the given pixel size. */
    fun addPage(jpeg: ByteArray, pixelWidth: Int, pixelHeight: Int) {
        require(pixelWidth > 0 && pixelHeight > 0)
        val scale = 595f / minOf(pixelWidth, pixelHeight) // short side = A4 width in points
        val limited = minOf(scale, 2000f / maxOf(pixelWidth, pixelHeight))
        val w = num(pixelWidth * limited)
        val h = num(pixelHeight * limited)
        val image = nextId++
        val content = nextId++
        val page = nextId++

        begin(image)
        write(
            "<< /Type /XObject /Subtype /Image /Width $pixelWidth /Height $pixelHeight " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n",
        )
        write(jpeg)
        write("\nendstream\nendobj\n")

        val ops = "q $w 0 0 $h 0 0 cm /Im0 Do Q"
        begin(content)
        write("<< /Length ${ops.length} >>\nstream\n$ops\nendstream\nendobj\n")

        begin(page)
        write(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                "/Resources << /XObject << /Im0 $image 0 R >> >> /Contents $content 0 R >>\nendobj\n",
        )
        pageIds.add(page)
    }

    fun finish() {
        check(pageIds.isNotEmpty()) { "A PDF needs at least one page" }
        begin(1)
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        write("<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>\nendobj\n")
        val xref = position
        write("xref\n0 $nextId\n0000000000 65535 f \n")
        for (id in 1 until nextId) {
            write(String.format(Locale.US, "%010d 00000 n \n", offsets.getValue(id)))
        }
        write("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private fun num(v: Float) = String.format(Locale.US, "%.2f", v)

    private fun begin(id: Int) {
        offsets[id] = position
        write("$id 0 obj\n")
    }

    private fun write(s: String) = write(s.toByteArray(Charsets.US_ASCII))

    private fun write(bytes: ByteArray) {
        out.write(bytes)
        position += bytes.size
    }
}
