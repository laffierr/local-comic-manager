package com.example.comiclibrary.ui.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TagNameSearchTest {
    @Test
    fun exactAndSubstringRankAheadOfSubsequence() {
        assertEquals(0, matchTagName(setOf("黑长"), "黑长"))
        assertEquals(1, matchTagName(setOf("黑长直"), "黑长"))
        assertEquals(2, matchTagName(setOf("黑色长发"), "黑长"))
        assertNull(matchTagName(setOf("黑色长发"), "长黑"))
        assertEquals(1, matchTagName(setOf("黑色长发", "heisechangfa"), "chang"))
    }
}
