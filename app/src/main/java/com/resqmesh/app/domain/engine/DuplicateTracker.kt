package com.resqmesh.app.domain.engine

/**
 * Tracks message identifiers to detect duplicates and prevent forwarding loops in the mesh.
 */
interface DuplicateTracker {
    /**
     * Checks if a message ID has already been recorded as processed.
     */
    fun isProcessed(messageId: String): Boolean

    /**
     * Marks a message ID as processed.
     *
     * @return `true` if this message ID was not previously recorded (newly added),
     *         `false` if it was already marked as processed (duplicate).
     */
    fun markProcessed(messageId: String): Boolean

    /**
     * Returns the current number of tracked message IDs.
     */
    fun size(): Int

    /**
     * Clears all recorded message IDs.
     */
    fun clear()
}

/**
 * Thread-safe, memory-bounded in-memory implementation of [DuplicateTracker].
 * Uses an LRU eviction policy when capacity is exceeded to prevent unbounded memory growth.
 *
 * @param maxCapacity Maximum number of message IDs retained before older entries are evicted.
 */
class InMemoryDuplicateTracker(
    private val maxCapacity: Int = DEFAULT_CAPACITY
) : DuplicateTracker {

    private val lock = Any()
    private val processedIds = object : LinkedHashMap<String, Boolean>(maxCapacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
            return size > maxCapacity
        }
    }

    override fun isProcessed(messageId: String): Boolean {
        if (messageId.isBlank()) return false
        synchronized(lock) {
            return processedIds.containsKey(messageId)
        }
    }

    override fun markProcessed(messageId: String): Boolean {
        if (messageId.isBlank()) return false
        synchronized(lock) {
            return if (processedIds.containsKey(messageId)) {
                false
            } else {
                processedIds[messageId] = true
                true
            }
        }
    }

    override fun size(): Int {
        synchronized(lock) {
            return processedIds.size
        }
    }

    override fun clear() {
        synchronized(lock) {
            processedIds.clear()
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 5_000
    }
}
