package com.example.comiclibrary.util

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipPageIndexTest {
    private fun open(file: File): ZipChannelArchive {
        val input = FileInputStream(file)
        try { return ZipChannelArchive(input.channel) }
        catch (error: Exception) { input.close(); throw error }
    }
    private fun archive(names: List<String>, encoding: Charset = Charsets.UTF_8): File {
        val file = File.createTempFile("zip-reader", ".zip")
        ZipOutputStream(file.outputStream(), encoding).use { output ->
            names.forEach { name ->
                output.putNextEntry(ZipEntry(name))
                output.write(byteArrayOf(1, 2, 3))
                output.closeEntry()
            }
        }
        return file
    }

    @Test fun nestedPagesUseNaturalOrderAndSkipNonImagesAndMetadata() {
        val file = archive(listOf("chapter/10.jpg", "chapter/2.jpg", "chapter/1.png", "__MACOSX/cover.jpg", "x/.hidden.png", "readme.txt"))
        try {
            open(file).use { zip ->
                assertEquals(listOf("chapter/1.png", "chapter/2.jpg", "chapter/10.jpg"), zip.pages.map { it.name })
                assertTrue(zip.pages.all { it.size == 3L && it.crc >= 0 })
                assertArrayEquals(byteArrayOf(1, 2, 3), zip.stream(zip.pages.first().name).use { it.readBytes() })
            }
        } finally { file.delete() }
    }

    @Test fun gbkNamesCanBeReadWithoutChangingOriginal() {
        val file = archive(listOf("漫画/2.jpg", "漫画/10.jpg"), Charset.forName("GBK"))
        val bytes = file.readBytes()
        try {
            open(file).use { assertEquals("漫画/2.jpg", it.pages.first().name) }
            assertArrayEquals(bytes, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun unsafeAndHiddenPathsAreNeverExposedAsPages() {
        for (name in listOf("../1.jpg", "/1.jpg", "folder/../1.png", "__MACOSX/1.jpg", ".DS_Store", "folder/.thumb.jpg")) {
            assertFalse(name, ZipPageIndex.isImagePath(name))
        }
        assertTrue(ZipPageIndex.isImagePath("漫画\\001.JPG"))
    }

    @Test fun corruptArchiveReportsReadableError() {
        val file = File.createTempFile("corrupt-zip", ".zip").apply { writeText("not a zip") }
        try {
            val error = runCatching { open(file) }.exceptionOrNull()
            assertNotNull(error)
            assertTrue(error!!.message!!.contains("ZIP"))
        } finally { file.delete() }
    }

    @Test fun oversizedAndEncryptedPagesAreRejectedBeforeDecoding() {
        for (encrypted in listOf(false, true)) {
            val file = archive(listOf("1.jpg"))
            try {
                val bytes = file.readBytes()
                val central = (0..bytes.size - 46).first { bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() && bytes[it + 2] == 1.toByte() && bytes[it + 3] == 2.toByte() }
                if (encrypted) bytes[central + 8] = (bytes[central + 8].toInt() or 1).toByte()
                else java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(central + 24, (ZipPageIndex.MAX_PAGE_BYTES + 1).toInt())
                file.writeBytes(bytes)
                assertNotNull(runCatching { open(file) }.exceptionOrNull())
            } finally { file.delete() }
        }
    }
}
