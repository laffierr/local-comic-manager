package com.example.comiclibrary.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.comiclibrary.data.local.entity.LocalComicEntity
import com.example.comiclibrary.data.local.entity.LocalComicTagCrossRef
import com.example.comiclibrary.data.local.entity.SubfolderEntity
import com.example.comiclibrary.data.local.entity.SubfolderTagCrossRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TagDaoTest {
    private lateinit var db: AppDatabase

    @Before fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java
        ).build()
    }

    @After fun closeDatabase() = db.close()

    @Test fun repeatedCreationReusesTrimmedName() = runBlocking {
        val ids = (1..10).map {
            async(Dispatchers.IO) { db.tagDao().getOrCreateTag("  bug  ") }
        }.awaitAll()
        assertEquals(1, ids.toSet().size)
        assertEquals("bug", db.tagDao().observeAllTags().first().single().name)
    }

    @Test fun blankNameIsRejected() = runBlocking {
        try {
            db.tagDao().getOrCreateTag("   ")
            fail("Blank tags must be rejected")
        } catch (_: IllegalArgumentException) {
            assertTrue(db.tagDao().observeAllTags().first().isEmpty())
        }
    }

    @Test fun duplicateAssignmentAndRapidToggleDoNotLoseUpdates() = runBlocking {
        val dao = db.tagDao()
        val tag = dao.getOrCreateTag("bug")
        repeat(2) { dao.addTagToSubfolder(SubfolderTagCrossRef("comic", tag)) }
        assertEquals(1, dao.observeTagsForSubfolder("comic").first().size)
        (1..10).map {
            async(Dispatchers.IO) { dao.toggleSubfolderTag("comic", tag) }
        }.awaitAll()
        assertTrue(dao.hasSubfolderTag("comic", tag))
    }

    @Test fun collectionFilterIncludesChildTagsAndExcludesMissingComics() = runBlocking {
        val dao = db.tagDao()
        val tag = dao.getOrCreateTag("bug")
        val collection = db.localComicDao().insert(LocalComicEntity(name = "合集", folderUri = "root"))
        db.subfolderDao().insertAll(listOf(
            SubfolderEntity(localComicId = collection, name = "漫画", folderUri = "comic", coverUri = null, pageCount = 1)
        ))
        dao.addTagToSubfolder(SubfolderTagCrossRef("comic", tag))
        dao.addTagToSubfolder(SubfolderTagCrossRef("missing", tag))
        dao.addTagToLocalComic(LocalComicTagCrossRef(collection, tag))
        assertEquals(listOf(LocalComicTagCrossRef(collection, tag)), dao.observeCollectionTagPairs().first())
        db.subfolderDao().replaceForCollection(collection, emptyList())
        dao.removeTagFromLocalComic(LocalComicTagCrossRef(collection, tag))
        assertTrue(dao.observeCollectionTagPairs().first().isEmpty())
    }

    @Test fun movingPreservesTagsAndDeletingTagCascades() = runBlocking {
        val dao = db.tagDao()
        val tag = dao.getOrCreateTag("bug")
        dao.addTagToSubfolder(SubfolderTagCrossRef("old", tag))
        dao.moveSubfolderTags("old", "new")
        assertTrue(dao.observeTagsForSubfolder("old").first().isEmpty())
        assertEquals(tag, dao.observeTagsForSubfolder("new").first().single().id)
        dao.moveSubfolderTags("new", "new")
        assertTrue(dao.hasSubfolderTag("new", tag))
        dao.deleteTagById(tag)
        assertTrue(dao.observeAllSubfolderTagPairs().first().isEmpty())
    }

    @Test fun renameKeepsAssociationsAndRejectsConflicts() = runBlocking {
        val dao = db.tagDao()
        val tag = dao.getOrCreateTag("旧名")
        dao.getOrCreateTag("已有标签")
        dao.addTagToSubfolder(SubfolderTagCrossRef("comic", tag))
        dao.renameTag(tag, " 新名 ")
        assertEquals("新名", dao.observeTagsForSubfolder("comic").first().single().name)
        try {
            dao.renameTag(tag, "已有标签")
            fail("Rename must reject duplicate names")
        } catch (_: IllegalArgumentException) {
            assertEquals("新名", dao.observeTagsForSubfolder("comic").first().single().name)
        }
    }

    @Test fun batchOnlyModifiesSelectedTagsAndIsIdempotent() = runBlocking {
        val dao = db.tagDao()
        val keep = dao.getOrCreateTag("保留")
        val chosen = dao.getOrCreateTag("所选")
        dao.addTagToSubfolder(SubfolderTagCrossRef("a", keep))
        assertEquals(2, dao.applySubfolderTags(listOf("a", "b"), listOf(chosen), true))
        assertEquals(0, dao.applySubfolderTags(listOf("a", "b"), listOf(chosen), true))
        assertEquals(2, dao.applySubfolderTags(listOf("a", "b"), listOf(chosen), false))
        assertEquals(listOf(keep), dao.observeTagsForSubfolder("a").first().map { it.id })
        assertTrue(dao.observeTagsForSubfolder("b").first().isEmpty())
    }

    @Test fun failedBatchRollsBackAllChanges() = runBlocking {
        val dao = db.tagDao()
        val valid = dao.getOrCreateTag("有效")
        try {
            dao.applySubfolderTags(listOf("comic"), listOf(valid, Long.MAX_VALUE), true)
            fail("Invalid tag must fail the whole transaction")
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            assertTrue(dao.observeTagsForSubfolder("comic").first().isEmpty())
        }
    }

    @Test fun existingCoverIsNotHydratedAgainWhenPageCountIsZero() = runBlocking {
        val collection = db.localComicDao().insert(LocalComicEntity(name = "合集", folderUri = "root"))
        db.subfolderDao().insertAll(listOf(SubfolderEntity(localComicId = collection,
            name = "漫画", folderUri = "comic", coverUri = null, pageCount = 0)))
        assertEquals(1, db.subfolderDao().getUnhydrated(collection).size)
        db.subfolderDao().hydrateCovers(mapOf("comic" to "cover"))
        assertTrue(db.subfolderDao().getUnhydrated(collection).isEmpty())
    }

    @Test fun largeBatchDoesNotExceedSqliteBindLimit() = runBlocking {
        val dao = db.tagDao()
        val tag = dao.getOrCreateTag("批量")
        val folders = (1..1_100).map { "comic$it" }
        assertEquals(1_100, dao.applySubfolderTags(folders, listOf(tag), true))
        assertEquals(1_100, dao.applySubfolderTags(folders, listOf(tag), false))
        assertTrue(dao.observeAllSubfolderTagPairs().first().isEmpty())
    }
    private fun moveRepository(): com.example.comiclibrary.data.repository.LocalComicRepositoryImpl {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scanner = com.example.comiclibrary.util.SubfolderScanner(
            com.example.comiclibrary.util.ImageEnumerator(context, com.example.comiclibrary.util.DirectoryReader(context), com.example.comiclibrary.util.ZipComicSource(context)))
        return com.example.comiclibrary.data.repository.LocalComicRepositoryImpl(db.localComicDao(), db.subfolderDao(), db, scanner)
    }

    @Test fun relocationPreservesIdentityTagsAndPageCountAndIsRetryable() = runBlocking {
        val source = db.localComicDao().insert(LocalComicEntity(name = "Source", description = "", folderUri = "source"))
        val target = db.localComicDao().insert(LocalComicEntity(name = "Target", description = "", folderUri = "target"))
        db.subfolderDao().insertAll(listOf(SubfolderEntity(localComicId = source, name = "Book", folderUri = "old", coverUri = null, pageCount = 42)))
        val oldId = db.subfolderDao().findByUri("old")!!.id
        val tag = db.tagDao().getOrCreateTag("test")
        db.tagDao().addTagToSubfolder(SubfolderTagCrossRef("old", tag))
        val repository = moveRepository()
        repeat(2) { repository.relocateSubfolder("old", target, "Book(1)", "new") }
        assertNull(db.subfolderDao().findByUri("old"))
        val moved = db.subfolderDao().findByUri("new")!!
        assertEquals(oldId, moved.id)
        assertEquals(42, moved.pageCount)
        assertEquals(target, moved.localComicId)
        assertEquals("Book(1)", moved.name)
        assertEquals(listOf(tag), db.tagDao().observeTagsForSubfolder("new").first().map { it.id })
        assertTrue(db.tagDao().observeTagsForSubfolder("old").first().isEmpty())
        assertEquals(1, db.subfolderDao().getByLocalComicIdSnapshot(target).size)
    }

    @Test fun invalidDestinationRollsBackComicAndTagRelocation() = runBlocking {
        val source = db.localComicDao().insert(LocalComicEntity(name = "Source", description = "", folderUri = "source"))
        db.subfolderDao().insertAll(listOf(SubfolderEntity(localComicId = source, name = "Book", folderUri = "old", coverUri = null, pageCount = 9)))
        val tag = db.tagDao().getOrCreateTag("test")
        db.tagDao().addTagToSubfolder(SubfolderTagCrossRef("old", tag))
        try { moveRepository().relocateSubfolder("old", Long.MAX_VALUE, "Book", "new"); fail("Missing parent must fail") }
        catch (_: android.database.sqlite.SQLiteConstraintException) { }
        assertNotNull(db.subfolderDao().findByUri("old"))
        assertNull(db.subfolderDao().findByUri("new"))
        assertEquals(1, db.tagDao().observeTagsForSubfolder("old").first().size)
        assertTrue(db.tagDao().observeTagsForSubfolder("new").first().isEmpty())
    }
}
