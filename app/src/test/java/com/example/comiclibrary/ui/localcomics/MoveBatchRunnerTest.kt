package com.example.comiclibrary.ui.localcomics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MoveBatchRunnerTest {
    @Test fun failuresDoNotAbortBatchAndOnlyFailuresAreRetried() = runBlocking {
        val attempted = mutableListOf<String>()
        val result = runMoveBatch(listOf("a", "b", "c"), { false }, {
            attempted.add(it); if (it == "b") error("Permission denied")
        }, { _, _, _ -> })
        assertEquals(listOf("a", "b", "c"), attempted)
        assertEquals(listOf("b"), result.remaining)
        attempted.clear()
        val retry = runMoveBatch(result.remaining, { false }, { attempted.add(it) }, { _, _, _ -> })
        assertEquals(listOf("b"), attempted)
        assertTrue(retry.remaining.isEmpty())
    }

    @Test fun stopFinishesCurrentComicAndPreservesTheRest() = runBlocking {
        var stop = false
        val processed = mutableListOf<String>()
        val result = runMoveBatch(listOf("a", "b", "c"), { stop }, { stop = true },
            { uri, success, count -> assertTrue(success); assertEquals(1, count); processed.add(uri) })
        assertEquals(listOf("a"), processed)
        assertEquals(listOf("b", "c"), result.remaining)
    }

    @Test fun queueCannotChangeDuringAMove() = runBlocking {
        val source = mutableListOf("a", "b")
        val attempted = mutableListOf<String>()
        runMoveBatch(source, { false }, { attempted.add(it); source.clear() }, { _, _, _ -> })
        assertEquals(listOf("a", "b"), attempted)
    }

    @Test fun coroutineCancellationIsPropagated() = runBlocking {
        try {
            runMoveBatch(listOf("a", "b"), { false }, { throw CancellationException() }, { _, _, _ -> fail() })
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun unsafeCollectionNamesAreRejected() {
        listOf("", " ", ".", "..", "a/b", "a\\b", "a\nb", "x".repeat(121)).forEach { assertFalse(it, validCollectionName(it)) }
        listOf("我的合集", "漫画 (1)", "Series 12").forEach { assertTrue(it, validCollectionName(it)) }
    }
}
