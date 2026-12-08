package com.example.comiclibrary.util

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.comiclibrary.data.local.AppDatabase
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import com.example.comiclibrary.data.repository.LocalComicRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryFileOperationsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val authority = "com.example.comiclibrary.test.zipfiles"
    private val provider = Uri.parse("content://$authority")
    private val tree = DocumentsContract.buildTreeDocumentUri(authority, "root")
    private val reader = DirectoryReader(context)
    private val enumerator = ImageEnumerator(context, reader, ZipComicSource(context))
    private val mover = FolderMover(context, reader, enumerator)
    private val settings = SettingsManager(context)
    private lateinit var db: AppDatabase
    private lateinit var scanner: RootFolderScanner
    private lateinit var repository: LocalComicRepositoryImpl
    private var previousRoot: String? = null
    private var previousName: String? = null

    @Before
    fun prepare() = runBlocking {
        context.contentResolver.call(provider, "reset", null, null)
        previousRoot = settings.rootFolderUri.first()
        previousName = settings.rootFolderName.first()
        settings.setRootFolder(tree.toString(), "旧漫画库")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = LocalComicRepositoryImpl(db.localComicDao(), db.subfolderDao(), db, SubfolderScanner(enumerator))
        scanner = RootFolderScanner(context, enumerator, mover, db.localComicDao(), db.subfolderDao(), settings, db)
    }

    @After
    fun cleanup(): Unit = runBlocking {
        db.close()
        if (previousRoot == null) settings.clearRootFolder()
        else settings.setRootFolder(previousRoot!!, previousName ?: "漫画库")
        context.contentResolver.call(provider, "reset", null, null)
    }

    @Test
    fun incompleteNestedDirectoryNeverDeletesTheSource() {
        val source = seed("source")
        val nested = seed("nested", parent = source)
        seed("1.png", parent = nested, bytes = byteArrayOf(1, 2, 3))
        val target = seed("target")
        context.contentResolver.call(provider, "loading", DocumentsContract.getDocumentId(nested), null)
        try {
            mover.moveFolderDetailed(source, target)
            fail("不完整的目录不能按复制成功处理")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("源文件已保留"))
        }
        assertNotNull(reader.describe(source))
        assertNotNull(reader.describe(document("root/source/nested/1.png")))
        assertTrue(reader.list(target, requireComplete = true).isEmpty())
    }

    @Test
    fun completeCopyKeepsEveryNestedFile() {
        val source = seed("source")
        val nested = seed("nested", parent = source)
        seed("1.png", parent = nested, bytes = byteArrayOf(1, 2, 3))
        val target = seed("target")
        val result = mover.moveFolderDetailed(source, target)!!
        assertTrue(result.sourceDeleted)
        assertNull(reader.describe(source))
        val copied = document("root/target/source/nested/1.png")
        val bytes = context.contentResolver.openInputStream(copied)!!.use { it.readBytes() }
        assertArrayEquals(byteArrayOf(1, 2, 3), bytes)
    }

    @Test
    fun failedLibrarySwitchRestoresRatingsTagsAndRoot() = runBlocking {
        val old = seed("old-author")
        val comic = seed("book", parent = old)
        val id = indexAuthor(old, comic)
        val new = seed("new-library")
        val unreadable = seed("bad-author", parent = new)
        context.contentResolver.call(provider, "loading", DocumentsContract.getDocumentId(unreadable), null)
        val newTree = DocumentsContract.buildTreeDocumentUri(authority, "root/new-library")
        try {
            withTimeout(10_000) { scanner.switchRoot(newTree, "新漫画库") {} }
            fail("读取失败的漫画库不能替换旧库")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("无法读取"))
        }
        assertEquals(tree.toString(), settings.rootFolderUri.first())
        assertNotNull(db.localComicDao().observeById(id).first())
        assertEquals(9, db.subfolderDao().findByUri(comic.toString())!!.rating)
        assertEquals(1, db.tagDao().observeTagsForSubfolder(comic.toString()).first().size)
    }

    @Test
    fun selectingTheSameLibraryDoesNotRebuildItsRecords() = runBlocking {
        val author = seed("author")
        val comic = seed("book", parent = author)
        val id = indexAuthor(author, comic)
        scanner.switchRoot(tree, "同一漫画库") {}
        assertNotNull(db.localComicDao().observeById(id).first())
        assertEquals(9, db.subfolderDao().findByUri(comic.toString())!!.rating)
        assertEquals(1, db.tagDao().observeTagsForSubfolder(comic.toString()).first().size)
    }

    @Test
    fun completeLibrarySwitchPublishesTheNewRootAndIndex() = runBlocking {
        val old = seed("old-author")
        val oldComic = seed("old-book", parent = old)
        indexAuthor(old, oldComic)
        val new = seed("new-library")
        val author = seed("new-author", parent = new)
        val comic = seed("new-book", parent = author)
        val newTree = DocumentsContract.buildTreeDocumentUri(authority, "root/new-library")
        withTimeout(10_000) { scanner.switchRoot(newTree, "新漫画库") {} }
        assertEquals(newTree.toString(), settings.rootFolderUri.first())
        assertEquals("新漫画库", settings.rootFolderName.first())
        assertNull(db.subfolderDao().findByUri(oldComic.toString()))
        val newComic = db.subfolderDao().findByUri(
            DocumentsContract.buildDocumentUriUsingTree(newTree, DocumentsContract.getDocumentId(comic)).toString())
        assertNotNull(newComic)
        assertEquals("new-author", db.localComicDao().observeManaged().first().single().name)
    }

    @Test
    fun failedRenameRestoresTheFolderAndKeepsItsRecords() = runBlocking {
        val author = seed("old-author")
        val comic = seed("book", parent = author)
        val id = indexAuthor(author, comic)
        context.contentResolver.call(provider, "loading", "root/new-author", null)
        try {
            AuthorFolderManager(context, repository, reader, enumerator, scanner).rename(id, "new-author", "")
            fail("无法确认新位置时必须恢复原目录")
        } catch (expected: java.io.IOException) {
            assertNotNull(expected.message)
        }
        assertNotNull(reader.describe(author))
        assertNull(reader.describe(document("root/new-author")))
        assertEquals(author.toString(), db.localComicDao().observeById(id).first()!!.folderUri)
        assertEquals(9, db.subfolderDao().findByUri(comic.toString())!!.rating)
        assertEquals(1, db.tagDao().observeTagsForSubfolder(comic.toString()).first().size)
    }

    @Test
    fun renamingAnAuthorPreservesComicIdentityRatingAndTags() = runBlocking {
        val author = seed("old-author")
        val comic = seed("book", parent = author)
        val id = indexAuthor(author, comic)
        val oldId = db.subfolderDao().findByUri(comic.toString())!!.id
        AuthorFolderManager(context, repository, reader, enumerator, scanner).rename(id, "new-author", "新描述")
        val movedUri = document("root/new-author/book").toString()
        val moved = db.subfolderDao().findByUri(movedUri)!!
        assertEquals(oldId, moved.id)
        assertEquals(9, moved.rating)
        assertTrue(moved.manuallyAssigned)
        assertEquals(42, moved.pageCount)
        assertNull(moved.coverUri)
        assertNull(db.subfolderDao().findByUri(comic.toString()))
        assertNotNull(reader.describe(Uri.parse(movedUri)))
        assertEquals(1, db.tagDao().observeTagsForSubfolder(movedUri).first().size)
        assertTrue(db.tagDao().observeTagsForSubfolder(comic.toString()).first().isEmpty())
        assertEquals("新描述", db.localComicDao().observeById(id).first()!!.description)
    }

    private suspend fun indexAuthor(author: Uri, comic: Uri): Long {
        val id = db.localComicDao().insert(LocalComicEntity(name = "old-author", folderUri = author.toString(), sourceType = "COLLECTION"))
        db.subfolderDao().insertAll(listOf(SubfolderEntity(localComicId = id, name = "book",
            folderUri = comic.toString(), coverUri = "old-cover", pageCount = 42, rating = 9, manuallyAssigned = true)))
        val tag = db.tagDao().getOrCreateTag("保留标签")
        db.tagDao().addTagToSubfolder(SubfolderTagCrossRef(comic.toString(), tag))
        return id
    }

    private fun seed(name: String, parent: Uri? = null, bytes: ByteArray? = null): Uri {
        val extras = Bundle().apply {
            putString("parent", parent?.let(DocumentsContract::getDocumentId) ?: "root")
            if (bytes != null) putByteArray("bytes", bytes)
        }
        val result = context.contentResolver.call(provider, "seed", name, extras)!!
        return document(result.getString("id")!!)
    }

    private fun document(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
}
