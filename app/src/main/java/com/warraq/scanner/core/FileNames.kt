package com.warraq.scanner.core

import java.io.File

object FileNames {
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /** Cleans a user-typed name (Arabic and other scripts are kept). Returns "" if nothing is left. */
    fun sanitize(name: String): String {
        var s = name.replace(forbidden, " ").trim().trimStart('.').trim()
        // File systems limit names in bytes; Arabic letters take two bytes each.
        while (s.toByteArray(Charsets.UTF_8).size > 200) s = s.dropLast(1)
        return s.trim()
    }

    /** A file in [dir] that does not exist yet: "name.ext", "name (2).ext", ... */
    fun unique(dir: File, base: String, extension: String): File {
        val suffix = if (extension.isEmpty()) "" else ".$extension"
        var file = File(dir, base + suffix)
        var n = 2
        while (file.exists()) file = File(dir, "$base (${n++})$suffix")
        return file
    }
}
