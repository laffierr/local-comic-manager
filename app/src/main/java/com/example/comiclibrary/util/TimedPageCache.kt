package com.example.comiclibrary.util

/** Bounded metadata cache; never stores decoded bitmaps. Clock is injectable for expiry tests. */
class TimedPageCache<T>(
    private val maxFolders: Int = 20, private val maxEntries: Int = 20_000,
    private val ttlMillis: Long = 300_000, private val clock: () -> Long
) {
    private data class Entry<T>(val time: Long, val values: List<T>)
    private val entries = LinkedHashMap<String, Entry<T>>(16, .75f, true)
    private var count = 0
    private var generation = 0L
    @Synchronized fun version(): Long = generation
    @Synchronized fun putIfCurrent(key: String, values: List<T>, expectedVersion: Long) {
        if (generation == expectedVersion) put(key, values)
    }
    @Synchronized fun get(key: String): List<T>? {
        val entry = entries[key] ?: return null
        if (clock() - entry.time >= ttlMillis) { entries.remove(key); count -= entry.values.size; return null }
        return entry.values
    }
    @Synchronized fun put(key: String, values: List<T>) {
        entries.remove(key)?.let { count -= it.values.size }
        if (values.size > maxEntries) return
        entries[key] = Entry(clock(), values.toList()); count += values.size
        while (entries.size > maxFolders || count > maxEntries) {
            val iterator = entries.entries.iterator()
            count -= iterator.next().value.values.size
            iterator.remove()
        }
    }
    @Synchronized fun clear() { entries.clear(); count = 0; generation++ }
}
