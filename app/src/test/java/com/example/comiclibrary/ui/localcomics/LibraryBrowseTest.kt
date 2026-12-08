package com.example.comiclibrary.ui.localcomics

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBrowseTest {
    @Test
    fun eachRatingBelongsToExactlyOneBand() {
        (listOf(null) + (1..10)).forEach { rating ->
            assertEquals(1, RatingBand.entries.count { it.matches(rating) })
        }
    }

    @Test
    fun unknownPageCountsAndUnratedComicsSortLastInTheirModes() {
        data class Work(val name: String, val pages: Int, val score: Int?)
        val comics = listOf(Work("A", 80, null), Work("B", 0, 10), Work("C", 20, 7))

        fun order(by: ComicOrder) = comics.sortedWith(
            comicComparator(by, Work::score, Work::pages, Work::name)
        ).map(Work::name)

        assertEquals(listOf("B", "C", "A"), order(ComicOrder.Rating))
        assertEquals(listOf("A", "C", "B"), order(ComicOrder.Pages))
    }
}
