package com.example.comiclibrary.ui.localcomics

import kotlinx.coroutines.CancellationException

data class MoveBatchResult(val remaining: List<String>, val failures: List<Pair<String, Exception>>)

/** Snapshot the queue; stop between comics, and isolate individual failures. */
suspend fun runMoveBatch(
    targets: List<String>, shouldStop: () -> Boolean,
    move: suspend (String) -> Unit, onProcessed: (String, Boolean, Int) -> Unit
): MoveBatchResult {
    val snapshot = targets.toList()
    val remaining = mutableListOf<String>()
    val failures = mutableListOf<Pair<String, Exception>>()
    for ((index, uri) in snapshot.withIndex()) {
        if (shouldStop()) { remaining.addAll(snapshot.drop(index)); break }
        var success = false
        try { move(uri); success = true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { remaining.add(uri); failures.add(uri to e) }
        onProcessed(uri, success, index + 1)
    }
    return MoveBatchResult(remaining, failures)
}
