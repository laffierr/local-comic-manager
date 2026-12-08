package com.example.comiclibrary.util

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import androidx.room.Room
import com.example.comiclibrary.data.local.AppDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ZipReadingTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val authority = "com.example.comiclibrary.test.zipfiles"
    private val prefix = UUID.randomUUID().toString().take(8)
    private fun png(): ByteArray = ByteArrayOutputStream().use { output ->
        val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
        try { bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); output.toByteArray() }
        finally { bitmap.recycle() }
    }
    private fun zip(): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip -> listOf("pages/10.png", "pages/2.png", "pages/1.png").forEach {
            zip.putNextEntry(ZipEntry(it)); zip.write(png()); zip.closeEntry()
        } }
        output.toByteArray()
    }
    private fun seed(name: String, bytes: ByteArray? = null): Uri {
        val id = context.contentResolver.call(authority, "seed", name, Bundle().apply { if (bytes != null) putByteArray("bytes", bytes) })!!.getString("id")!!
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
        return DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }
    private fun archives() = ZipComicSource(context)

    @Test fun safZipPagesDecodeAndCloseWithoutArchiveCopyOrDescriptorLeak() = runBlocking {
        val uri = seed("$prefix-comic.zip", zip())
        val source = archives()
        source.invalidate()
        val before = File("/proc/self/fd").list()!!.size
        val beforePaths = descriptorTargets()
        val pages = source.pages(uri)
        assertEquals(listOf("pages/1.png", "pages/2.png", "pages/10.png"), pages.map { it.name })
        val loader = ImageLoader.Builder(context).components { add(ZipPageFetcher.Factory(source)) }.build()
        try {
            repeat(30) { index ->
                val request = ImageRequest.Builder(context).data(pages[index % 3].uri).size(32, 48)
                    .memoryCachePolicy(coil3.request.CachePolicy.DISABLED).diskCachePolicy(coil3.request.CachePolicy.DISABLED).build()
                val result = loader.execute(request)
                assertTrue("ZIP page failed: $result", result is SuccessResult)
                assertTrue((result as SuccessResult).image.width <= 64)
            }
        } finally { loader.shutdown() }
        assertTrue("No full-archive copy needed for local SAF", File(context.cacheDir, "zip_sources").listFiles().orEmpty().none { it.extension == "zip" })
        val afterPaths = descriptorTargets()
        assertTrue("ZIP descriptors leaked: ${afterPaths.filter { it.contains("zip-fixtures") }}", afterPaths.none { it.contains("$prefix-comic.zip") })
        android.util.Log.i("ZipReadingTest", "Descriptors before=$before after=${afterPaths.size}; added=${afterPaths - beforePaths.toSet()}")
        Unit
    }

    private fun descriptorTargets(): List<String> = File("/proc/self/fd").listFiles().orEmpty().mapNotNull {
        try { android.system.Os.readlink(it.path) } catch (_: android.system.ErrnoException) { null }
    }

    @Test fun pipeSourceUsesBoundedReusableCacheAndReleasesHandles() {
        val uri = seed("pipe-$prefix.zip", zip())
        val source = archives()
        source.invalidate()
        File(context.cacheDir, "zip_sources/orphan.zip.part").writeText("interrupted copy")
        repeat(10) {
            val page = source.pages(uri).first()
            source.imageStream(page.uri) {}.use { assertArrayEquals(png(), it.readBytes()) }
        }
        val cached = File(context.cacheDir, "zip_sources").listFiles().orEmpty().filter { it.extension == "zip" }
        assertEquals(1, cached.size)
        assertTrue(cached.sumOf { it.length() } <= ZipComicSource.MAX_CACHE_BYTES)
        source.invalidate()
        assertTrue(File(context.cacheDir, "zip_sources").listFiles().orEmpty().isEmpty())
    }

    @Test fun foldersAndZipsAppearTogetherAndZipMoveKeepsArchive() {
        val folder = seed("$prefix-collection")
        val directory = DirectoryReader(context)
        val folderDoc = directory.resolveDirectory(folder)!!
        val book = folderDoc.createDirectory("normal")!!
        val image = book.createFile("image/png", "1.png")!!
        context.contentResolver.openOutputStream(image.uri)!!.use { it.write(png()) }
        val archive = folderDoc.createFile("application/zip", "compressed.zip")!!
        val original = zip()
        context.contentResolver.openOutputStream(archive.uri)!!.use { it.write(original) }
        val enumerator = ImageEnumerator(context, directory, archives())
        val scanner = SubfolderScanner(enumerator)
        val books = scanner.scan(folder)
        assertEquals(setOf("normal", "compressed"), books.map { it.name }.toSet())
        assertEquals(3, books.single { it.name == "compressed" }.pageCount)
        val target = seed("$prefix-target")
        val mover = FolderMover(context, directory, enumerator)
        val moved = mover.moveFolderDetailed(archive.uri, target)!!
        assertFalse(moved.sourceDeleted)
        assertArrayEquals(original, context.contentResolver.openInputStream(moved.uri)!!.use { it.readBytes() })
        assertTrue(mover.finishCopy(archive.uri))
        assertEquals(setOf("normal"), scanner.scan(folder).map { it.name }.toSet())
        val broken = folderDoc.createFile("application/zip", "broken.zip")!!
        context.contentResolver.openOutputStream(broken.uri)!!.use { it.write("broken".toByteArray()) }
        assertEquals(setOf("normal", "broken"), scanner.scan(folder).map { it.name }.toSet())
        val copied = mover.copyZip(moved.uri, folder)
        assertEquals("compressed.zip", copied.name)
        assertTrue(directory.list(target).any { it.uri == moved.uri })
    }

    @Test fun changedArchiveInvalidatesPreviouslyIndexedPage() {
        val uri = seed("$prefix-changed.zip", zip())
        val source = archives()
        val page = source.pages(uri).first()
        val changed = ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip -> zip.putNextEntry(ZipEntry("pages/1.png")); zip.write(byteArrayOf(1)); zip.closeEntry() }
            output.toByteArray()
        }
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(changed) }
        assertNotNull(runCatching { source.imageStream(page.uri) {}.close() }.exceptionOrNull())
        val old = com.example.comiclibrary.data.local.entity.SubfolderEntity(localComicId = 1, name = "$prefix-changed", folderUri = uri.toString(), coverUri = page.uri.toString(), pageCount = 3)
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
        val refreshed = SubfolderScanner(ImageEnumerator(context, DirectoryReader(context), source)).scan(tree, listOf(old))
            .single { it.uri == uri }
        assertEquals(1, refreshed.pageCount)
        assertNotEquals(page.uri.toString(), refreshed.coverUri)
    }

    @Test fun rootScanRegistersMixedCollectionsAndCategorizesLooseZip() = runBlocking {
        val rootDocument = seed("$prefix-library")
        val root = DocumentsContract.buildTreeDocumentUri(authority, DocumentsContract.getDocumentId(rootDocument))
        val directory = DirectoryReader(context)
        val rootDoc = directory.resolveDirectory(root)!!
        val collection = rootDoc.createDirectory("mixed")!!
        val comic = collection.createDirectory("images")!!
        val image = comic.createFile("image/png", "1.png")!!
        context.contentResolver.openOutputStream(image.uri)!!.use { it.write(png()) }
        for ((parent, name) in listOf(collection to "compressed.zip", rootDoc to "loose.zip")) {
            val archive = parent.createFile("application/zip", name)!!
            context.contentResolver.openOutputStream(archive.uri)!!.use { it.write(zip()) }
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val enumerator = ImageEnumerator(context, directory, archives())
            val scanner = RootFolderScanner(context, enumerator, FolderMover(context, directory, enumerator), db.localComicDao(), db.subfolderDao(), SettingsManager(context), db)
            val result = scanner.scanAndSync(root, quick = false)
            assertTrue(result.errors.toString(), result.errors.isEmpty())
            assertEquals(1, result.uncategorizedMoved)
            val collections = db.localComicDao().observeManaged().first()
            val mixed = collections.single { it.name == "mixed" }
            val books = db.subfolderDao().getByLocalComicIdSnapshot(mixed.id)
            assertEquals(setOf("images", "compressed"), books.map { it.name }.toSet())
            assertEquals(3, books.single { it.name == "compressed" }.pageCount)
            assertTrue(directory.list(root).none { it.name == "loose.zip" })
            assertEquals(3, result.comicsSynced)
        } finally { db.close() }
    }
}
