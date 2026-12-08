package com.example.comiclibrary.util

import org.junit.Assert.*
import org.junit.Test

class TimedPageCacheTest {
    @Test fun expiryAndInvalidationForceARefresh() {
        var time = 0L
        val cache = TimedPageCache<String>(ttlMillis = 10) { time }
        cache.put("book", listOf("1", "2"))
        assertEquals(listOf("1", "2"), cache.get("book"))
        time = 10
        assertNull(cache.get("book"))
        cache.put("book", listOf("3")); cache.clear()
        assertNull(cache.get("book"))
    }
    @Test fun totalEntryBudgetAndRecentUseControlEviction() {
        val cache = TimedPageCache<String>(maxFolders = 2, maxEntries = 4) { 0L }
        cache.put("a", listOf("1", "2")); cache.put("b", listOf("3"))
        cache.get("a")
        cache.put("c", listOf("4", "5"))
        assertNull(cache.get("b")); assertNotNull(cache.get("a")); assertNotNull(cache.get("c"))
        cache.put("huge", List(5) { "x" })
        assertNull(cache.get("huge")); assertNotNull(cache.get("a"))
    }
    @Test fun sourceListMutationCannotChangeCachedPageOrder() {
        val cache = TimedPageCache<String> { 0L }
        val source = mutableListOf("1", "2")
        cache.put("a", source); source.reverse()
        assertEquals(listOf("1", "2"), cache.get("a"))
    }
    @Test fun anOldScanCannotRepopulateTheCacheAfterInvalidation() {
        val cache = TimedPageCache<String> { 0L }
        val generation = cache.version()
        cache.clear()
        cache.putIfCurrent("book", listOf("old"), generation)
        assertNull(cache.get("book"))
        cache.putIfCurrent("book", listOf("new"), cache.version())
        assertEquals(listOf("new"), cache.get("book"))
    }
}