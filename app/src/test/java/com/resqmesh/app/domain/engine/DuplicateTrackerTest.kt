package com.resqmesh.app.domain.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DuplicateTrackerTest {

    private lateinit var tracker: InMemoryDuplicateTracker

    @Before
    fun setUp() {
        tracker = InMemoryDuplicateTracker(maxCapacity = 10)
    }

    @Test
    fun markProcessed_returnsTrueOnFirstMark_falseOnSubsequent() {
        assertTrue(tracker.markProcessed("msg-1"))
        assertFalse(tracker.markProcessed("msg-1"))
        assertTrue(tracker.isProcessed("msg-1"))
    }

    @Test
    fun isProcessed_returnsFalseForUnseenId() {
        assertFalse(tracker.isProcessed("unseen-id"))
    }

    @Test
    fun ignoresBlankMessageIds() {
        assertFalse(tracker.markProcessed(""))
        assertFalse(tracker.markProcessed("   "))
        assertFalse(tracker.isProcessed(""))
        assertEquals(0, tracker.size())
    }

    @Test
    fun capacityEviction_dropsEldestWhenExceeded() {
        // Tracker capacity is 10
        for (i in 1..10) {
            tracker.markProcessed("msg-$i")
        }
        assertEquals(10, tracker.size())
        assertTrue(tracker.isProcessed("msg-1"))

        // Add 11th item: should evict msg-1
        tracker.markProcessed("msg-11")
        assertEquals(10, tracker.size())
        assertFalse(tracker.isProcessed("msg-1"))
        assertTrue(tracker.isProcessed("msg-11"))
    }

    @Test
    fun clear_removesAllEntries() {
        tracker.markProcessed("msg-1")
        tracker.markProcessed("msg-2")
        assertEquals(2, tracker.size())

        tracker.clear()
        assertEquals(0, tracker.size())
        assertFalse(tracker.isProcessed("msg-1"))
        assertFalse(tracker.isProcessed("msg-2"))
    }
}
