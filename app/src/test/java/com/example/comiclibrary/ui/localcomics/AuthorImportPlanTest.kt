package com.example.comiclibrary.ui.localcomics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            AuthorRecord("3", "甲"), AuthorRecord("4", "甲"), AuthorRecord("5", "../甲")
        )
        val comics = listOf(
            IndexedComic("2", "first", "未收录至合集"),
            IndexedComic("2", "second", "其他"),
            IndexedComic("4", "already", "甲")
        )
        val plan = planAuthorImport(records, comics)

        assertEquals(
            listOf("同一编号对应多个作者", "有多个同编号文件夹", "未找到漫画", "已在作者合集", "作者名不能用作合集名"),
            plan.map { it.issue }
        )
        plan.forEach { assertNull(it.source) }
    }
}
