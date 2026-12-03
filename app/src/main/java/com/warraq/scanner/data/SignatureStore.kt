package com.warraq.scanner.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.warraq.scanner.core.ImageFilters
import java.io.File

/** Reusable signatures stored as transparent PNG files. */
class SignatureStore(private val context: Context) {
    private val dir = File(context.filesDir, "signatures").apply { mkdirs() }

    fun list(): List<File> =
        dir.listFiles().orEmpty().filter { it.extension == "png" }.sortedByDescending { it.lastModified() }

    /** Saves the visible part of [bitmap]. Returns null if it contains no ink. */
    fun save(bitmap: Bitmap): File? {
        val bounds = ImageFilters.inkBounds(bitmap.pixels(), bitmap.width, bitmap.height) ?: return null
        val (l, t, r, b) = bounds.toList()
        val file = File(dir, "${newId()}.png")
        Bitmap.createBitmap(bitmap, l, t, r - l, b - t).savePng(file)
        return file
    }

    fun import(uri: Uri): File? {
        val photo = loadUpright(context.contentResolver, uri, File(context.cacheDir, newId()), 1000)
        val ink = ImageFilters.extractInk(photo.pixels(), photo.width, photo.height)
        return save(bitmapOf(ink, photo.width, photo.height))
    }
}
