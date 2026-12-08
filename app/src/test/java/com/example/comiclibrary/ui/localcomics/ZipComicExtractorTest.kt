package com.example.comiclibrary.ui.localcomics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipComicExtractorTest {
    @Test
    fun nestedImagesAreFlattenedInNaturalOrder() = runBlocking {
        val workspace = Files.createTempDirectory("zip-test-").toFile()
        try {
            val archive = makeArchive(workspace, listOf(
                "book/10.png" to "tenth", "book/2.png" to "second",
                "book/readme.txt" to "ignored", "__MACOSX/._2.png" to "ignored"
            ))
            val pages = ZipComicExtractor().extract(archive, workspace)
            assertEquals(listOf("000001.png", "000002.png"), pages.map { it.name })
            assertEquals(listOf("second", "tenth"), pages.map { it.readText() })
            assertTrue(archive.isFile)
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun unsafePathsAreRejectedBeforeExtractingAnyImages() = runBlocking {
        val workspace = Files.createTempDirectory("zip-test-").toFile()
        try {
            val archive = makeArchive(workspace, listOf("01.png" to "image", "../escape.png" to "bad"))
            val result = runCatching { ZipComicExtractor().extract(archive, workspace) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf("test.zip"), workspace.listFiles()!!.map { it.name })
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun archivesWithoutImagesAreRejected() = runBlocking {
        val workspace = Files.createTempDirectory("zip-test-").toFile()
        try {
            val archive = makeArchive(workspace, listOf("readme.txt" to "text"))
            assertTrue(runCatching { ZipComicExtractor().extract(archive, workspace) }.isFailure)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun makeArchive(directory: File, entries: List<Pair<String, String>>): File {
        val archive = File(directory, "test.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return archive
    }
}
