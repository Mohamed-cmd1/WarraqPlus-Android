package com.warraq.scanner.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import kotlin.math.sqrt

/**
 * Thread-safe wrapper around the platform PdfRenderer.
 * Throws SecurityException for password-protected files and IOException for damaged ones.
 */
class PdfSource(file: File) : Closeable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }
    private var closed = false

    val pageCount: Int = renderer.pageCount

    /** Renders page [index] with its long side near [maxSide] pixels, or null after close. */
    @Synchronized
    fun render(index: Int, maxSide: Int): Bitmap? {
        if (closed) return null
        renderer.openPage(index).use { page ->
            var scale = maxSide.toFloat() / maxOf(page.width, page.height)
            val pixels = page.width * scale * page.height * scale
            if (pixels > 6_000_000f) scale *= sqrt(6_000_000f / pixels)
            val bitmap = Bitmap.createBitmap(
                maxOf(1, (page.width * scale).toInt()),
                maxOf(1, (page.height * scale).toInt()),
                Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        renderer.close()
        descriptor.close()
    }
}
