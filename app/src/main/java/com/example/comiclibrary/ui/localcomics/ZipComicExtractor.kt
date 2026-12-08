package com.example.comiclibrary.ui.localcomics

import com.example.comiclibrary.util.Constants
import com.example.comiclibrary.util.NaturalSort
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import javax.inject.Inject

internal fun validateZipEntryName(name: String) {
    val path = name.replace('\\', '/')
    require(path.isNotBlank() && !path.startsWith('/') && ':' !in path && '\u0000' !in path &&
        path.split('/').none { it == ".." }) { "ZIP 包含不安全的路径" }
}

class ZipComicExtractor @Inject constructor() {
    internal suspend fun extract(archive: File, destination: File): List<File> {
        openZip(archive).use { zip ->
            val entries = zip.entries().asSequence().take(MAX_ENTRIES + 1).toList()
            require(entries.size <= MAX_ENTRIES) { "ZIP 内文件过多" }
            entries.forEach { validateZipEntryName(it.name) }
            val images = entries.filter { entry ->
                !entry.isDirectory && !entry.name.replace('\\', '/').split('/').contains("__MACOSX") &&
                    !entry.name.substringAfterLast('/').startsWith("._") &&
                    extension(entry.name) in Constants.SUPPORTED_IMAGE_EXTENSIONS
            }.sortedWith(compareBy(NaturalSort.comparator()) { it.name })
            require(images.isNotEmpty()) { "ZIP 中没有支持的漫画图片" }
            var totalBytes = 0L
            return images.mapIndexed { index, entry ->
                currentCoroutineContext().ensureActive()
                val output = File(destination, (index + 1).toString().padStart(6, '0') + extension(entry.name))
                totalBytes += extractImage(zip, entry, output, MAX_EXPANDED_BYTES - totalBytes)
                output
            }
        }
    }

    private suspend fun extractImage(zip: ZipFile, entry: ZipEntry, output: File, remaining: Long): Long {
        require(entry.size <= remaining) { "ZIP 解压后的图片总大小超过 8 GB" }
        val checksum = CRC32()
        var bytes = 0L
        zip.getInputStream(entry).use { input ->
            output.outputStream().buffered().use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    bytes += count
                    require(bytes <= remaining) { "ZIP 解压后的图片总大小超过 8 GB" }
                    checksum.update(buffer, 0, count)
                    stream.write(buffer, 0, count)
                }
            }
        }
        require(bytes > 0 && (entry.size < 0 || entry.size == bytes) &&
            (entry.crc < 0 || entry.crc == checksum.value)) { "ZIP 图片损坏或不完整" }
        return bytes
    }

    private fun openZip(file: File): ZipFile = try {
        ZipFile(file, Charsets.UTF_8)
    } catch (error: ZipException) {
        try {
            ZipFile(file, Charset.forName("GBK"))
        } catch (fallback: Exception) {
            fallback.addSuppressed(error)
            throw fallback
        }
    }

    private fun extension(name: String): String = "." + name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    private companion object {
        const val MAX_ENTRIES = 50_000
        const val MAX_EXPANDED_BYTES = 8L * 1024 * 1024 * 1024
    }
}
