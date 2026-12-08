package com.example.comiclibrary.util

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class NaturalSortTest {
    @Test fun pagesFollowNumericOrder() {
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg", "100.jpg"),
            listOf("100.jpg", "10.jpg", "2.jpg", "1.jpg").sortedWith(NaturalSort.comparator()))
    }

    @Test fun multipleNumbersInTitlesAreComparedIndependently() {
        assertEquals(listOf("vol2-page2", "vol2-page10", "vol10-page1"),
            listOf("vol10-page1", "vol2-page10", "vol2-page2").sortedWith(NaturalSort.comparator()))
    }

    @Test fun arbitrarilyLongNumbersNeverOverflow() {
        val small = "chapter999999999999999999999999999999"
        val large = "chapter1000000000000000000000000000000"
        assertTrue(NaturalSort.comparator().compare(small, large) < 0)
        assertTrue(NaturalSort.comparator().compare("chapter9", large) < 0)
    }

    @Test fun leadingZerosRemainDeterministic() {
        val values = listOf("page2", "page002", "page02", "page0", "page000")
        assertEquals(listOf("page0", "page000", "page002", "page02", "page2"), values.sortedWith(NaturalSort.comparator()))
    }

    @Test fun chineseTitlesAndEmptyNamesAreSupported() {
        assertEquals(listOf("", "漫画1", "漫画2", "漫画10"),
            listOf("漫画10", "漫画2", "", "漫画1").sortedWith(NaturalSort.comparator()))
    }

    @Test fun comparisonIsSymmetric() {
        val names = listOf("1", "01", "vol9999999999999999999999999", "vol2", "漫画", "", "Volume1", "volume1")
        val comparison = NaturalSort.comparator()
        for (a in names) for (b in names) {
            assertEquals(-comparison.compare(a, b).sign(), comparison.compare(b, a).sign())
        }
    }

    @Test fun parallelScansHaveTheSameOrder() {
        val names = (1..200).map { "漫画$it" }.reversed()
        val expected = names.sortedWith(NaturalSort.comparator())
        val executor = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..12).map { Callable { names.sortedWith(NaturalSort.comparator()) } }
            executor.invokeAll(tasks).forEach { assertEquals(expected, it.get()) }
        } finally { executor.shutdownNow() }
    }

    private fun Int.sign() = compareTo(0)
}
