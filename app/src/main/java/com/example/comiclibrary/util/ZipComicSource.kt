package com.example.comiclibrary.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.FileInputStream
import android.os.ParcelFileDescriptor
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ZipComicSource @Inject constructor(@ApplicationContext private val context: Context) {
    private val cacheFolder get() = File(context.cacheDir, "zip_sources").apply { mkdirs() }
    private val cacheLock = Any()
    private val leases = mutableMapOf<String, Int>()

    fun invalidate() = synchronized(cacheLock) {
        cacheFolder.listFiles().orEmpty().filter { it.extension == "part" || !leases.containsKey(it.nameWithoutExtension) }.forEach {
            if (!it.delete()) android.util.Log.w("ZipComicSource", "无法清理过期 ZIP 缓存")
        }
    }

    internal class Handle(val archive: ZipChannelArchive, private val release: () -> Unit) : Closeable {
        override fun close() { try { archive.close() } finally { release() } }
    }

    fun isZip(uri: Uri): Boolean {
        if (uri.scheme == PAGE_SCHEME) return false
        if (android.provider.DocumentsContract.isTreeUri(uri) && !android.provider.DocumentsContract.isDocumentUri(context, uri)) return false
        if (uri.scheme == "file") return File(requireNotNull(uri.path)).let { it.isFile && it.name.endsWith(".zip", true) }
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, "mime_type"), null, null, null)?.use {
            val mime = it.getColumnIndex("mime_type")
            it.moveToFirst() && (mime < 0 || it.getString(mime) != android.provider.DocumentsContract.Document.MIME_TYPE_DIR) &&
                it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))?.endsWith(".zip", true) == true
        } ?: false
    }

    fun pages(uri: Uri): List<DirectoryEntry> = open(uri).use { handle ->
        handle.archive.pages.map { page ->
            val pageUri = Uri.Builder().scheme(PAGE_SCHEME).authority("page")
                .appendQueryParameter("archive", uri.toString()).appendQueryParameter("entry", page.name)
                .appendQueryParameter("crc", page.crc.toString()).appendQueryParameter("size", page.size.toString()).build()
            DirectoryEntry(pageUri, page.name, "image/" + page.name.substringAfterLast('.').lowercase())
        }
    }

    internal fun open(uri: Uri, checkCancelled: () -> Unit = {}): Handle {
        checkCancelled()
        if (uri.scheme == "file") return handleForFile(File(requireNotNull(uri.path)))
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("无法读取 ZIP，请检查文件权限")
        val input = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
        val channel = input.channel
        try {
            channel.position(0)
            check(channel.size() > 0) { "ZIP 为空或来源不支持随机读取" }
        } catch (error: IOException) {
            input.close()
            return openCached(uri, checkCancelled)
        } catch (error: IllegalStateException) {
            input.close()
            return openCached(uri, checkCancelled)
        }
        try {
            return Handle(ZipChannelArchive(channel)) { input.close() }
        } catch (error: Exception) {
            input.close()
            throw error
        }
    }

    private fun handleForFile(file: File): Handle {
        val input = FileInputStream(file)
        try { return Handle(ZipChannelArchive(input.channel)) { input.close() } }
        catch (error: Exception) { input.close(); throw error }
    }

    private fun openCached(uri: Uri, checkCancelled: () -> Unit): Handle = synchronized(cacheLock) {
        cacheFolder.listFiles().orEmpty().filter { it.extension == "part" }.forEach {
            if (!it.delete()) throw IOException("无法清理上次中断的 ZIP 临时缓存")
        }
        val key = cacheKey(uri)
        val file = File(cacheFolder, "$key.zip")
        if (!file.exists()) copyArchive(uri, file, checkCancelled)
        file.setLastModified(System.currentTimeMillis())
        val local = handleForFile(file)
        leases[key] = (leases[key] ?: 0) + 1
        Handle(local.archive) { try { local.close() } finally { synchronized(cacheLock) {
            val count = (leases[key] ?: 1) - 1
            if (count == 0) leases.remove(key) else leases[key] = count
            trimCache(0)
        } } }
    }

    private fun copyArchive(uri: Uri, file: File, checkCancelled: () -> Unit) {
        val expected = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0).takeIf { size -> size >= 0 } else null
        } ?: MAX_CACHE_BYTES
        require(expected <= MAX_CACHE_BYTES) { "此来源无法直接读取，ZIP 超过 512 MB 临时缓存上限，请复制到手机本地后重试" }
        trimCache(expected)
        val temporary = File(cacheFolder, file.name + ".part")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        checkCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_CACHE_BYTES) { "此来源无法直接读取，ZIP 超过 512 MB 临时缓存上限，请复制到手机本地后重试" }
                        if (total > expected) trimCache(total)
                        output.write(buffer, 0, read)
                    }
                }
            } ?: throw IOException("无法读取 ZIP")
            trimCache(temporary.length())
            check(temporary.renameTo(file)) { "无法保存 ZIP 临时缓存，请检查剩余空间" }
        } finally {
            if (temporary.exists() && !temporary.delete()) android.util.Log.w("ZipComicSource", "无法清理 ZIP 临时文件")
        }
    }

    private fun cacheKey(uri: Uri): String {
        val stamp = context.contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val size = it.getColumnIndex(OpenableColumns.SIZE).takeIf { index -> index >= 0 }?.let(it::getLong) ?: 0
                val modified = it.getColumnIndex("last_modified").takeIf { index -> index >= 0 }?.let(it::getLong) ?: 0
                "$size:$modified"
            } else ""
        }.orEmpty()
        return MessageDigest.getInstance("SHA-256").digest((uri.toString() + stamp).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun trimCache(incoming: Long) {
        val files = cacheFolder.listFiles().orEmpty().filter { it.extension == "zip" }.sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total + incoming <= MAX_CACHE_BYTES) break
            if (leases.containsKey(file.nameWithoutExtension)) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
        check(total + incoming <= MAX_CACHE_BYTES) { "ZIP 临时缓存正在使用，请关闭其他漫画后重试" }
    }

    internal fun imageStream(pageUri: Uri, checkCancelled: () -> Unit): InputStream {
        val archive = Uri.parse(requireNotNull(pageUri.getQueryParameter("archive")))
        val name = requireNotNull(pageUri.getQueryParameter("entry"))
        require(ZipPageIndex.isImagePath(name)) { "ZIP 图片路径无效" }
        val handle = open(archive, checkCancelled)
        try {
            val entry = handle.archive.page(name) ?: throw IOException("ZIP 图片已变化，请重新扫描")
            require(entry.size in 0..ZipPageIndex.MAX_PAGE_BYTES) { "ZIP 图片过大" }
            require(entry.crc.toString() == pageUri.getQueryParameter("crc") && entry.size.toString() == pageUri.getQueryParameter("size")) {
                "ZIP 已变化，请重新扫描后阅读"
            }
            return CheckedZipStream(handle.archive.stream(name), handle, checkCancelled, entry.size, entry.crc)
        } catch (error: Exception) { handle.close(); throw error }
    }

    companion object {
        const val PAGE_SCHEME = "zipcomic"
        internal const val MAX_CACHE_BYTES = 512L * 1024 * 1024
    }
}

private class CheckedZipStream(
    source: InputStream, private val handle: Closeable, private val checkCancelled: () -> Unit,
    private val expectedSize: Long, private val expectedCrc: Long
) : FilterInputStream(source) {
    private var count = 0L
    private var finished = false
    private val crc = CRC32()
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        checkCancelled()
        if (finished) return -1
        val read = `in`.read(buffer, offset, length)
        if (read >= 0) {
            count += read
            if (count > ZipPageIndex.MAX_PAGE_BYTES) throw IOException("ZIP 图片解压后过大")
            crc.update(buffer, offset, read)
        }
        if (count == expectedSize || read < 0) {
            try {
                if (count != expectedSize || crc.value != expectedCrc) throw IOException("ZIP 图片校验失败，文件可能损坏")
            } finally { close() }
        }
        return read
    }
    override fun close() {
        if (finished) return
        finished = true
        try { super.close() } finally { handle.close() }
    }
}
