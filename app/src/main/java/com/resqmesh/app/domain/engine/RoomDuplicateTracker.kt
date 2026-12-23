package com.resqmesh.app.domain.engine

import com.resqmesh.app.data.local.dao.EmergencyMessageDao
import kotlinx.coroutines.runBlocking

/**
 * Persistent implementation of [DuplicateTracker] backed directly by [EmergencyMessageDao].
 * Guarantees that duplicate tracking survives application restarts and process death.
 */
class RoomDuplicateTracker(
    private val dao: EmergencyMessageDao
) : DuplicateTracker {

    override fun isProcessed(messageId: String): Boolean {
        if (messageId.isBlank()) return false
        return runBlocking {
            dao.isProcessed(messageId)
        }
    }

    override fun markProcessed(messageId: String): Boolean {
        if (messageId.isBlank()) return false
        return runBlocking {
            !dao.isProcessed(messageId)
        }
    }

    override fun size(): Int {
        return runBlocking {
            dao.getCount()
        }
    }

    override fun clear() {
        runBlocking {
            dao.clearAll()
        }
    }
}
