package com.example.comiclibrary.ui.localcomics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import com.example.comiclibrary.util.authorDirectoryName
import org.junit.Test

class AuthorImportPlanTest {
    @Test
    fun leadingZeroesArePreservedAndDuplicateRowsMoveOnlyOnce() {
        val records = listOf(AuthorRecord("00123", "作者"), AuthorRecord("00123", "作者"))
        val comics = listOf(IndexedComic("123", "other", "未收录至合集"), IndexedComic("00123", "source", "未收录至合集"))
        val plan = planAuthorImport(records, comics)

        assertEquals(listOf(AuthorImportItem("00123", "作者", "source")), plan)
    }

    @Test
    fun conflictsMissingAndAlreadySortedItemsAreSkipped() {
        val records = listOf(
            AuthorRecord("1", "甲"), AuthorRecord("1", "乙"), AuthorRecord("2", "甲"),
            AuthorRecord("3", "甲"), AuthorRecord("4", "甲"), AuthorRecord("5", "")
        )
        val comics = listOf(
            IndexedComic("2", "first", "未收录至合集"),
            IndexedComic("2", "second", "其他"),
            IndexedComic("4", "already", "甲")
        )
        val plan = planAuthorImport(records, comics)

        assertEquals(
            listOf("同一编号对应多个作者", "多个位置存在同编号漫画，已跳过", "未找到漫画", "已在作者合集", "对应表缺少作者名"),
            plan.map { it.issue }
        )
        plan.forEach { assertNull(it.source) }
    }

    @Test
    fun alreadyFiledCopiesAreSkippedAndManualAssignmentsArePresentedForReview() {
        val records = listOf(AuthorRecord("1", "甲"), AuthorRecord("2", "甲"), AuthorRecord("3", "甲"))
        val comics = listOf(
            IndexedComic("1", "only", "甲"),
            IndexedComic("2", "copy", "甲"),
            IndexedComic("2", "another", "乙"),
            IndexedComic("3", "manual", "乙", manuallyAssigned = true)
        )
        val plan = planAuthorImport(records, comics)

        assertEquals("已在作者合集", plan[0].issue)
        assertNull(plan[0].source)
        assertEquals("目标已有同编号漫画，其他位置也存在副本，已跳过", plan[1].issue)
        assertNull(plan[1].source)
        assertEquals(AuthorImportItem("3", "甲", "manual", manualCollection = "乙"), plan[2])
    }

    @Test
    fun authorNamesWithSlashesHaveStableDistinctFolderNames() {
        val author = "甲/乙"
        val plan = planAuthorImport(listOf(AuthorRecord("1", author)), listOf(IndexedComic("1", "source", "未收录至合集")))
        val folder = authorDirectoryName(author)

        assertEquals(AuthorImportItem("1", author, "source"), plan.single())
        assertFalse(folder.contains('/'))
        assertNotEquals(folder, authorDirectoryName("甲＿乙"))
        assertEquals(folder, authorDirectoryName(author))
        assertEquals("日本語", authorDirectoryName("日本語"))
    }

    @Test
    fun tableRefreshCanOnlyMoveWorksFromUncategorized() {
        val uncategorized = "未收录至合集"
        val records = listOf(AuthorRecord("1", "甲"), AuthorRecord("2", "甲"), AuthorRecord("3", "甲"))
        val comics = listOf(
            IndexedComic("1", "sorted", "乙"),
            IndexedComic("2", "new", uncategorized),
            IndexedComic("3", "manual", uncategorized, manuallyAssigned = true)
        )

        val plan = planAuthorImport(records, comics, sourceCollection = uncategorized)

        assertNull(plan[0].source)
        assertEquals("「未收录至合集」中未找到漫画", plan[0].issue)
        assertEquals(AuthorImportItem("2", "甲", "new"), plan[1])
        assertEquals(AuthorImportItem("3", "甲", "manual", manualCollection = uncategorized), plan[2])
    }

    @Test
    fun deduplicationOnlyTargetsNewCopiesAndKeepsManualChoice() {
        val unfiled = "未收录至合集"
        val records = listOf(AuthorRecord("1", "甲"))
        val copies = listOf(
            IndexedComic("1", "retained", "甲"),
            IndexedComic("1", "another-author", "乙"),
            IndexedComic("1", "copy", unfiled, fileName = "1.zip"),
            IndexedComic("1", "manual-copy", unfiled, manuallyAssigned = true)
        )

        val retained = ExistingAuthorCopy("retained", "1")
        val plan = planAuthorImport(records, copies, unfiled, mapOf(("甲" to "1") to retained))

        assertEquals(listOf(
            AuthorImportItem("1", "甲", "copy", duplicate = DuplicateCopy("1.zip", retained)),
            AuthorImportItem("1", "甲", "manual-copy", manualCollection = unfiled, duplicate = DuplicateCopy("1", retained))
        ), plan)
    }
}
