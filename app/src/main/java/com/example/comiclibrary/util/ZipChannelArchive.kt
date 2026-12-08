package com.example.comiclibrary.util

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Random-access ZIP reader over an already-authorized SAF descriptor, without reopening its path. */
internal class ZipChannelArchive(private val channel: SeekableByteChannel) : Closeable {
    private data class Entry(val page: ZipPage, val method: Int, val compressedSize: Long, val localOffset: Long)
    private val entries = LinkedHashMap<String, Entry>()
    private val centralOffset: Long
    val pages: List<ZipPage>

    init {
        val length = channel.size()
        require(length >= 22) { "ZIP 文件不完整" }
        val tailSize = minOf(length, 65_557L).toInt()
        val tail = read(length - tailSize, tailSize)
        val end = (tailSize - 22 downTo 0).firstOrNull {
            tail.getInt(it) == 0x06054b50 && it + 22 + ushort(tail, it + 20) == tailSize
        } ?: throw IOException("ZIP 目录损坏或格式不受支持")
        require(ushort(tail, end + 4) == 0 && ushort(tail, end + 6) == 0) { "暂不支持分卷 ZIP" }
        val count = ushort(tail, end + 10)
        centralOffset = uint(tail, end + 16)
        require(count != 65535 && centralOffset != 0xffffffffL && uint(tail, end + 12) != 0xffffffffL) { "暂不支持 ZIP64，请拆分为普通 ZIP" }
        require(count <= ZipPageIndex.MAX_ENTRIES) { "ZIP 内项目过多" }
        require(centralOffset + uint(tail, end + 12) <= length - tailSize + end) { "ZIP 目录大小无效" }
        val centralSize = uint(tail, end + 12)
        require(centralSize <= 8L * 1024 * 1024) { "ZIP 目录过大" }
        val directory = read(centralOffset, centralSize.toInt())
        var offset = 0
        repeat(count) {
            require(offset + 46 <= directory.limit()) { "ZIP 目录不完整" }
            val header = directory.duplicate().apply { position(offset) }.slice().order(ByteOrder.LITTLE_ENDIAN)
            require(header.getInt(0) == 0x02014b50) { "ZIP 目录损坏" }
            val nameLength = ushort(header, 28)
            val extraLength = ushort(header, 30)
            val commentLength = ushort(header, 32)
            val flags = ushort(header, 8)
            require(offset + 46L + nameLength + extraLength + commentLength <= directory.limit()) { "ZIP 目录越界" }
            val nameBytes = ByteArray(nameLength)
            header.position(46); header.get(nameBytes)
            val name = decodeName(nameBytes, flags)
            if (ZipPageIndex.isImagePath(name)) addEntry(name, header, flags)
            offset += 46 + nameLength + extraLength + commentLength
        }
        pages = entries.values.map { it.page }.sortedWith(compareBy(NaturalSort.comparator()) { it.name })
    }

    private fun addEntry(name: String, header: ByteBuffer, flags: Int) {
        require(flags and 1 == 0) { "暂不支持加密 ZIP，请先解密" }
        val method = ushort(header, 10)
        require(method == 0 || method == 8) { "ZIP 压缩方式不受支持" }
        val size = uint(header, 24)
        val compressed = uint(header, 20)
        val local = uint(header, 42)
        require(size <= ZipPageIndex.MAX_PAGE_BYTES) { "ZIP 内单张图片超过 128 MB" }
        require(compressed != 0xffffffffL && local != 0xffffffffL) { "暂不支持 ZIP64" }
        require(local + 30 + compressed <= centralOffset) { "ZIP 图片数据越界" }
        require(!entries.containsKey(name)) { "ZIP 内存在重名图片" }
        entries[name] = Entry(ZipPage(name, size, uint(header, 16)), method, compressed, local)
    }

    fun page(name: String): ZipPage? = entries[name]?.page

    fun stream(name: String): InputStream {
        val entry = entries[name] ?: throw IOException("ZIP 图片不存在，请重新扫描")
        val local = read(entry.localOffset, 30)
        require(local.getInt(0) == 0x04034b50 && ushort(local, 8) == entry.method && ushort(local, 6) and 1 == 0) { "ZIP 图片头损坏或已加密" }
        val start = entry.localOffset + 30 + ushort(local, 26) + ushort(local, 28)
        require(start + entry.compressedSize <= centralOffset) { "ZIP 图片数据越界" }
        channel.position(start)
        val compressed = object : InputStream() {
            private var remaining = entry.compressedSize
            override fun read(): Int { val bytes = ByteArray(1); return if (read(bytes, 0, 1) < 0) -1 else bytes[0].toInt() and 255 }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                if (remaining == 0L) return -1
                val count = channel.read(ByteBuffer.wrap(bytes, offset, minOf(length.toLong(), remaining).toInt()))
                if (count < 0) throw IOException("ZIP 图片数据不完整")
                remaining -= count
                return count
            }
        }
        return if (entry.method == 0) compressed else object : InflaterInputStream(compressed, Inflater(true), 64 * 1024) {
            override fun close() { try { super.close() } finally { inf.end() } }
        }
    }

    private fun read(offset: Long, size: Int): ByteBuffer {
        require(offset >= 0 && offset + size <= channel.size()) { "ZIP 数据越界" }
        val result = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        channel.position(offset)
        while (result.hasRemaining()) if (channel.read(result) < 0) throw IOException("ZIP 数据不完整")
        result.flip()
        return result
    }

    private fun decodeName(bytes: ByteArray, flags: Int): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (error: CharacterCodingException) {
        require(flags and 2048 == 0) { "ZIP 文件名编码无效" }
        String(bytes, Charset.forName("GBK"))
    }

    override fun close() { channel.close() }
    private fun ushort(buffer: ByteBuffer, offset: Int) = buffer.getShort(offset).toInt() and 65535
    private fun uint(buffer: ByteBuffer, offset: Int) = buffer.getInt(offset).toLong() and 0xffffffffL
}
