package com.filevista.app.core.io

/**
 * Thread-safe LRU cache bounded by byte cost rather than entry count.
 * Eviction callbacks are invoked outside the internal lock to avoid re-entrancy deadlocks.
 */
class ByteBudgetLruCache<K, V>(
    private val maxBytes: Int,
    private val sizeOf: (K, V) -> Int,
    private val onEvict: ((K, V) -> Unit)? = null
) {
    init {
        require(maxBytes > 0) { "maxBytes must be > 0, was $maxBytes" }
    }

    private val lock = Any()
    private val entries = LinkedHashMap<K, V>(0, 0.75f, true)
    private var usedBytes: Long = 0L

    fun get(key: K): V? = synchronized(lock) {
        entries[key]
    }

    /**
     * Inserts or replaces [key] -> [value].
     * Returns `false` without mutating or wiping the cache if this single item exceeds [maxBytes].
     */
    fun put(key: K, value: V): Boolean {
        val entryBytes = sizeOf(key, value)
        require(entryBytes >= 0) { "sizeOf must return a non-negative value, was $entryBytes" }
        if (entryBytes > maxBytes) {
            return false
        }

        val evicted = mutableListOf<Pair<K, V>>()
        synchronized(lock) {
            val previous = entries.put(key, value)
            if (previous != null) {
                usedBytes -= sizeOf(key, previous).toLong()
                if (previous !== value) {
                    evicted.add(key to previous)
                }
            }
            usedBytes += entryBytes.toLong()
            trimLocked(maxBytes.toLong(), evicted)
        }
        notifyEvicted(evicted)
        return true
    }

    fun remove(key: K): V? = synchronized(lock) {
        val removed = entries.remove(key) ?: return@synchronized null
        usedBytes -= sizeOf(key, removed).toLong()
        if (usedBytes < 0L) usedBytes = 0L
        removed
    }

    fun clear() {
        val evicted = mutableListOf<Pair<K, V>>()
        synchronized(lock) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                evicted.add(entry.key to entry.value)
                iterator.remove()
            }
            usedBytes = 0L
        }
        notifyEvicted(evicted)
    }

    fun currentBytes(): Int = synchronized(lock) {
        usedBytes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    fun size(): Int = synchronized(lock) {
        entries.size
    }

    fun trimToSize(targetBytes: Int) {
        val target = targetBytes.coerceAtLeast(0).toLong()
        val evicted = mutableListOf<Pair<K, V>>()
        synchronized(lock) {
            trimLocked(target, evicted)
        }
        notifyEvicted(evicted)
    }

    private fun trimLocked(targetBytes: Long, evicted: MutableList<Pair<K, V>>) {
        val iterator = entries.entries.iterator()
        while (usedBytes > targetBytes && iterator.hasNext()) {
            val oldest = iterator.next()
            val oldestSize = sizeOf(oldest.key, oldest.value).toLong()
            iterator.remove()
            usedBytes -= oldestSize
            if (usedBytes < 0L) usedBytes = 0L
            evicted.add(oldest.key to oldest.value)
        }
    }

    private fun notifyEvicted(evicted: List<Pair<K, V>>) {
        val callback = onEvict ?: return
        evicted.forEach { (key, value) -> callback(key, value) }
    }
}

private const val MIN_BITMAP_CACHE_BYTES = 16 * 1024 * 1024
private const val MAX_BITMAP_CACHE_BYTES = 64 * 1024 * 1024

/**
 * Computes a RAM-safe bitmap cache budget as 15% of [memoryClassMb], clamped to [16 MB, 64 MB].
 */
fun recommendedBitmapCacheBytes(memoryClassMb: Int): Int {
    val safeMb = memoryClassMb.coerceAtLeast(0).toLong()
    val fifteenPercentBytes = (safeMb * 1024L * 1024L * 15L) / 100L
    return fifteenPercentBytes
        .coerceIn(MIN_BITMAP_CACHE_BYTES.toLong(), MAX_BITMAP_CACHE_BYTES.toLong())
        .toInt()
}
