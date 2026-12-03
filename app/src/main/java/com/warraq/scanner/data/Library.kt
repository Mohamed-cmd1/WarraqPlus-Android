package com.warraq.scanner.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.warraq.scanner.core.FileNames
import java.io.File
import java.io.IOException

data class Entry(val file: File, val isFolder: Boolean, val size: Long, val modified: Long, val items: Int)

/** Documents live in the app's private storage; folders are real directories. */
class Library(private val context: Context) {
    val root: File = File(context.filesDir, "library").apply { mkdirs() }.canonicalFile
    private val opened = File(context.cacheDir, "opened")

    fun folder(relative: String): File {
        val dir = File(root, relative).canonicalFile
        return if (isInside(dir) && dir.isDirectory) dir else root
    }

    fun relative(dir: File): String = dir.canonicalFile.toRelativeString(root).replace(File.separatorChar, '/')

    fun isInside(file: File): Boolean {
        val path = file.canonicalPath
        return path == root.path || path.startsWith(root.path + File.separator)
    }

    private fun entry(file: File) = Entry(
        file, file.isDirectory, file.length(), file.lastModified(),
        if (file.isDirectory) file.listFiles()?.count(::visible) ?: 0 else 0,
    )

    private fun visible(file: File) =
        !file.name.startsWith(".") && (file.isDirectory || file.extension.equals("pdf", true))

    fun list(relative: String): List<Entry> =
        folder(relative).listFiles().orEmpty().filter(::visible).map(::entry)
            .sortedWith(
                compareByDescending<Entry> { it.isFolder }
                    .thenBy { if (it.isFolder) it.file.name.lowercase() else "" }
                    .thenByDescending { it.modified },
            )

    fun recent(limit: Int): List<Entry> =
        root.walkTopDown().filter { it.isFile && visible(it) }.map(::entry)
            .sortedByDescending { it.modified }.take(limit).toList()

    /** All folders as relative paths; "" is the library itself. */
    fun allFolders(): List<String> =
        root.walkTopDown().filter { it.isDirectory && (it == root || !it.name.startsWith(".")) }
            .map(::relative).sorted().toList()

    fun createFolder(parent: String, name: String): Boolean {
        val clean = FileNames.sanitize(name)
        return clean.isNotEmpty() && FileNames.unique(folder(parent), clean, "").mkdir()
    }

    fun newDocument(folder: String, name: String, fallback: String): File =
        FileNames.unique(folder(folder), FileNames.sanitize(name).ifEmpty { fallback }, "pdf")

    fun rename(file: File, name: String): Boolean {
        var clean = FileNames.sanitize(name)
        if (!file.isDirectory && clean.endsWith(".pdf", true)) clean = clean.dropLast(4).trim()
        if (clean.isEmpty() || !isInside(file)) return false
        val extension = if (file.isDirectory) "" else "pdf"
        val wanted = if (extension.isEmpty()) clean else "$clean.$extension"
        if (wanted == file.name) return true
        return file.renameTo(FileNames.unique(file.parentFile!!, clean, extension))
    }

    fun move(file: File, targetFolder: String): Boolean {
        val target = folder(targetFolder)
        if (!isInside(file) || file.parentFile?.canonicalFile == target) return false
        if (file.isDirectory && (target.path + File.separator).startsWith(file.canonicalPath + File.separator)) return false
        val extension = if (file.isDirectory) "" else "pdf"
        val base = if (file.isDirectory) file.name else file.nameWithoutExtension
        return file.renameTo(FileNames.unique(target, base, extension))
    }

    fun delete(file: File): Boolean = isInside(file) && file.canonicalFile != root && file.deleteRecursively()

    fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    /** Copies a PDF picked by the user into a temporary folder for viewing. */
    fun copyForViewing(uri: Uri): File {
        // Keep the cache from growing without bound.
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        opened.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.deleteRecursively() }
        val dir = File(opened, newId()).apply { mkdirs() }
        val name = FileNames.sanitize(displayName(uri).orEmpty().removeSuffix(".pdf").removeSuffix(".PDF"))
        val file = File(dir, "${name.ifEmpty { "document" }}.pdf")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open file")
        input.use { i -> file.outputStream().use { i.copyTo(it) } }
        return file
    }

    fun copyInto(file: File, folder: String): File {
        val target = newDocument(folder, file.nameWithoutExtension, "document")
        file.copyTo(target)
        return target
    }

    fun export(file: File, destination: Uri) {
        val output = context.contentResolver.openOutputStream(destination, "wt") ?: throw IOException("Cannot write file")
        output.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    fun shareIntent(file: File, chooserTitle: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(file.name, uri)
        return Intent.createChooser(send, chooserTitle)
    }
}
