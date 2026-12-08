package com.example.comiclibrary.util

import java.util.Locale

internal data class ZipPage(val name: String, val size: Long, val crc: Long)

/** Only metadata is indexed. Image bytes are read separately when a page becomes visible. */
internal object ZipPageIndex {
    const val MAX_ENTRIES = 50_000
    const val MAX_PAGE_BYTES = 128L * 1024 * 1024

    fun isImagePath(name: String): Boolean {
        val parts = name.replace('\\', '/').split('/')
        if (parts.any { it.isBlank() || it == ".." || it.startsWith('.') || it == "__MACOSX" }) return false
        return Constants.SUPPORTED_IMAGE_EXTENSIONS.contains("." + name.substringAfterLast('.', "").lowercase(Locale.ROOT))
    }
}
