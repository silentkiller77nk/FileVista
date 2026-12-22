package com.filevista.app.core.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryBudgetCacheTest {

    @Test
    fun putGetRemoveAndClearTrackByteBudgetAndSize() {
        val evicted = mutableListOf<Pair<String, String>>()
        val cache = ByteBudgetLruCache<String, String>(
            maxBytes = 100,
            sizeOf = { _, value -> value.length },
            onEvict = { k, v -> evicted.add(k to v) }
        )

        assertTrue(cache.put("a", "1234567890")) // 10
        assertTrue(cache.put("b", "12345678901234567890")) // 20
        assertEquals(2, cache.size())
        assertEquals(30, cache.currentBytes())
        assertEquals("1234567890", cache.get("a"))

        assertEquals("1234567890", cache.remove("a"))
        assertNull(cache.remove("missing"))
        assertEquals(1, cache.size())
        assertEquals(20, cache.currentBytes())

        cache.clear()
        assertEquals(0, cache.size())
        assertEquals(0, cache.currentBytes())
        assertEquals(listOf("b" to "12345678901234567890"), evicted)
    }

    @Test
    fun accessOrderLruEvictsLeastRecentlyUsedAndInvokesCallback() {
        val evicted = mutableListOf<Pair<String, Int>>()
        val cache = ByteBudgetLruCache<String, Int>(
            maxBytes = 30,
            sizeOf = { _, value -> value },
            onEvict = { k, v -> evicted.add(k to v) }
        )

        assertTrue(cache.put("a", 10))
        assertTrue(cache.put("b", 10))
        assertTrue(cache.put("c", 10))
        assertEquals(30, cache.currentBytes())

        // Reading "a" promotes it to most-recently-used so "b" is evicted next.
        assertEquals(10, cache.get("a"))

        assertTrue(cache.put("d", 10))
        assertNull(cache.get("b"))
        assertEquals(10, cache.get("a"))
        assertEquals(10, cache.get("c"))
        assertEquals(10, cache.get("d"))
        assertEquals(30, cache.currentBytes())
        assertEquals(listOf("b" to 10), evicted)
    }

    @Test
    fun oversizedSingleItemIsRejectedWithoutWipingExistingEntries() {
        val evicted = mutableListOf<Pair<String, Int>>()
        val cache = ByteBudgetLruCache<String, Int>(
            maxBytes = 50,
            sizeOf = { _, value -> value },
            onEvict = { k, v -> evicted.add(k to v) }
        )

        assertTrue(cache.put("keep1", 20))
        assertTrue(cache.put("keep2", 20))

        assertFalse(cache.put("huge", 51))
        assertEquals(2, cache.size())
        assertEquals(40, cache.currentBytes())
        assertEquals(20, cache.get("keep1"))
        assertEquals(20, cache.get("keep2"))
        assertNull(cache.get("huge"))
        assertTrue(evicted.isEmpty())
    }

    @Test
    fun replacingExistingKeyUpdatesByteBudgetAndEvictsOldValue() {
        val evicted = mutableListOf<Pair<String, String>>()
        val cache = ByteBudgetLruCache<String, String>(
            maxBytes = 20,
            sizeOf = { _, value -> value.length },
            onEvict = { k, v -> evicted.add(k to v) }
        )

        assertTrue(cache.put("k", "12345"))
        assertEquals(5, cache.currentBytes())
        assertTrue(cache.put("k", "1234567890"))
        assertEquals(1, cache.size())
        assertEquals(10, cache.currentBytes())
        assertEquals("1234567890", cache.get("k"))
        assertEquals(listOf("k" to "12345"), evicted)
    }

    @Test
    fun trimToSizeReducesUsageAtOrBelowTarget() {
        val evicted = mutableListOf<String>()
        val cache = ByteBudgetLruCache<String, Int>(
            maxBytes = 100,
            sizeOf = { _, value -> value },
            onEvict = { k, _ -> evicted.add(k) }
        )

        cache.put("a", 25)
        cache.put("b", 25)
        cache.put("c", 25)
        cache.put("d", 25)
        assertEquals(100, cache.currentBytes())

        cache.trimToSize(40)
        assertTrue(cache.currentBytes() <= 40)
        assertEquals(25, cache.currentBytes())
        assertEquals(1, cache.size())
        assertEquals(listOf("a", "b", "c"), evicted)
        assertEquals(25, cache.get("d"))

        cache.trimToSize(0)
        assertEquals(0, cache.currentBytes())
        assertEquals(0, cache.size())
    }

    @Test
    fun recommendedBitmapCacheBytesClampsBetween16MbAnd64Mb() {
        val mb = 1024 * 1024
        assertEquals(16 * mb, recommendedBitmapCacheBytes(-10))
        assertEquals(16 * mb, recommendedBitmapCacheBytes(0))
        assertEquals(16 * mb, recommendedBitmapCacheBytes(64))
        assertEquals(16 * mb, recommendedBitmapCacheBytes(100))

        // 15% of 256 MB = 38.4 MB
        val expected256 = ((256L * mb * 15L) / 100L).toInt()
        assertEquals(expected256, recommendedBitmapCacheBytes(256))

        assertEquals(64 * mb, recommendedBitmapCacheBytes(512))
        assertEquals(64 * mb, recommendedBitmapCacheBytes(2048))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveMaxBytes() {
        ByteBudgetLruCache<String, Int>(maxBytes = 0, sizeOf = { _, v -> v })
    }
}
