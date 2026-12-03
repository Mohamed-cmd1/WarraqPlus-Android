package com.warraq.scanner.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import com.warraq.scanner.core.EdgeDetector
import com.warraq.scanner.core.ImageFilters
import com.warraq.scanner.core.JpegPdfWriter
import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.core.Perspective
import com.warraq.scanner.core.Quad
import com.warraq.scanner.core.outputSize
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

const val SOURCE_MAX_SIDE = 2600
const val EXPORT_MAX_SIDE = 2200

fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

fun bitmapOf(pixels: IntArray, width: Int, height: Int): Bitmap =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, width, 0, 0, width, height)
    }

fun Bitmap.limited(maxSide: Int): Bitmap {
    val longest = maxOf(width, height)
    if (longest <= maxSide) return this
    val k = maxSide.toFloat() / longest
    return Bitmap.createScaledBitmap(this, maxOf(1, (width * k).toInt()), maxOf(1, (height * k).toInt()), true)
}

/** Decodes a file with its long side at most [maxSide]. */
fun decodeFile(file: File, maxSide: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = BitmapFactory.decodeFile(file.path, options) ?: throw IOException("Cannot decode image")
    return bitmap.limited(maxSide)
}

/** Draws on white, so transparent areas do not turn black in JPEG. */
fun Bitmap.onWhite(): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        drawColor(Color.WHITE)
        drawBitmap(this@onWhite, 0f, 0f, null)
    }
    return out
}

fun Bitmap.saveJpeg(file: File, quality: Int = 92) {
    file.outputStream().use { if (!compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("Cannot write image") }
}

fun Bitmap.savePng(file: File) {
    file.outputStream().use { if (!compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Cannot write image") }
}

private fun copyToTemp(resolver: ContentResolver, uri: Uri, near: File): File {
    val temp = File(near.parentFile, near.name + ".in")
    val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open file")
    input.use { i -> temp.outputStream().use { i.copyTo(it) } }
    return temp
}

/** Reads an image, applies its EXIF orientation and limits its size. */
fun loadUpright(resolver: ContentResolver, uri: Uri, scratch: File, maxSide: Int): Bitmap {
    val temp = copyToTemp(resolver, uri, scratch)
    try {
        val exif = ExifInterface(temp.path)
        val bitmap = decodeFile(temp, maxSide)
        val matrix = Matrix()
        if (exif.isFlipped) matrix.postScale(-1f, 1f)
        matrix.postRotate(exif.rotationDegrees.toFloat())
        return if (matrix.isIdentity) bitmap
        else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } finally {
        temp.delete()
    }
}

fun detectQuad(bitmap: Bitmap): Quad? {
    val small = bitmap.limited(420)
    val gray = small.pixels()
    for (i in gray.indices) gray[i] = ImageFilters.luminance(gray[i])
    return EdgeDetector.detect(gray, small.width, small.height)
}

object PageRenderer {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(page: DraftPage, maxSide: Int): Bitmap {
        val key = "$maxSide|$page"
        return cache.get(key) ?: render(page, maxSide).also { cache.put(key, it) }
    }

    fun render(page: DraftPage, maxSide: Int): Bitmap {
        val source = decodeFile(File(page.source), minOf(SOURCE_MAX_SIDE, maxSide * 3 / 2))
        var bitmap: Bitmap = if (page.quad == Quad.FULL) {
            source.limited(maxSide)
        } else {
            val quad = page.quad.scaled(source.width.toFloat(), source.height.toFloat())
            val (w, h) = outputSize(quad, maxSide)
            bitmapOf(Perspective.warp(source.pixels(), source.width, source.height, quad, w, h), w, h)
        }
        if (page.filter != PageFilter.ORIGINAL) {
            val w = bitmap.width
            val h = bitmap.height
            bitmap = bitmapOf(ImageFilters.apply(bitmap.pixels(), w, h, page.filter), w, h)
        }
        if (page.rotation % 360 != 0) {
            val matrix = Matrix().apply { postRotate(page.rotation.toFloat()) }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        if (page.stamps.isNotEmpty()) {
            bitmap = checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, true))
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (stamp in page.stamps) {
                val image = BitmapFactory.decodeFile(stamp.image) ?: continue
                val p = stamp.placement
                val w = p.width * bitmap.width
                val h = w * image.height / image.width
                val cx = p.cx * bitmap.width
                val cy = p.cy * bitmap.height
                canvas.save()
                canvas.rotate(p.angle, cx, cy)
                canvas.drawBitmap(image, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), paint)
                canvas.restore()
            }
        }
        if (page.textOverlays.isNotEmpty()) {
            if (bitmap.config != Bitmap.Config.ARGB_8888 || !bitmap.isMutable) bitmap = checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, true))
            val canvas = Canvas(bitmap)
            for (overlay in page.textOverlays) {
                val paint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = overlay.color
                    textSize = (overlay.size * bitmap.width).coerceIn(16f, 180f)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setShadowLayer(2f, 0f, 1f, android.graphics.Color.WHITE)
                }
                val x = (overlay.x * bitmap.width).coerceIn(0f, bitmap.width - 1f)
                val y = (overlay.y * bitmap.height).coerceIn(0f, bitmap.height - 1f)
                val layout = android.text.StaticLayout.Builder.obtain(
                    overlay.text, 0, overlay.text.length, paint, (bitmap.width - x.toInt()).coerceAtLeast(1),
                ).setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL).build()
                canvas.save()
                canvas.translate(x, y)
                layout.draw(canvas)
                canvas.restore()
            }
        }
        return bitmap
    }

    /** Writes the PDF to a temporary file first, so a failure never leaves a broken document. */
    fun writePdf(pages: List<DraftPage>, destination: File) {
        val temp = File(destination.parentFile, ".${newId()}.part")
        try {
            temp.outputStream().buffered().use { out ->
                val writer = JpegPdfWriter(out)
                for (page in pages) {
                    val bitmap = render(page, EXPORT_MAX_SIDE)
                    val bytes = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, bytes)
                    writer.addPage(bytes.toByteArray(), bitmap.width, bitmap.height)
                }
                writer.finish()
            }
            if (!temp.renameTo(destination)) throw IOException("Cannot save document")
        } finally {
            temp.delete()
        }
    }
}
