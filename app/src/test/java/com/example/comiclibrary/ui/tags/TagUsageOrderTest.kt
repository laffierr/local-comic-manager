package com.example.comiclibrary.ui.tags

import com.example.comiclibrary.data.local.entity.TagEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class TagUsageOrderTest {
    @Test
    fun frequentTagsComeFirstAndTiesUseNaturalNames() {
        val tags = listOf(TagEntity(1, "tag10"), TagEntity(2, "tag2"), TagEntity(3, "popular"), TagEntity(4, "unused"))
        val sorted = sortTagsByUsage(tags, mapOf(1L to 2, 2L to 2, 3L to 20))

        assertEquals(listOf(3L, 2L, 1L, 4L), sorted.map { it.id })
    }
}
