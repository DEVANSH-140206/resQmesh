package com.resqmesh.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.entity.MessageRecordEntity
import com.resqmesh.app.domain.engine.RoomDuplicateTracker
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomDuplicateTrackerTest {

    private lateinit var database: ResQMeshDatabase
    private lateinit var tracker: RoomDuplicateTracker

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        ).allowMainThreadQueries().build()
        tracker = RoomDuplicateTracker(database.emergencyMessageDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun isProcessed_reflectsDatabaseState() = runTest {
        assertFalse(tracker.isProcessed("msg-101"))

        val record = MessageRecord(
            message = EmergencyMessage(
                messageId = "msg-101",
                senderId = "node-1",
                emergencyType = EmergencyType.SOS,
                timestamp = 1000L
            ),
            origin = MessageOrigin.CREATED_LOCALLY,
            deliveryStatus = DeliveryStatus.PENDING_SEND,
            isProcessed = true
        )
        database.emergencyMessageDao().insert(MessageRecordEntity.fromDomain(record))

        assertTrue(tracker.isProcessed("msg-101"))
        assertEquals(1, tracker.size())
    }

    @Test
    fun clear_emptiesDatabase() = runTest {
        val record = MessageRecord(
            message = EmergencyMessage(
                messageId = "msg-102",
                senderId = "node-1",
                emergencyType = EmergencyType.SOS,
                timestamp = 1000L
            ),
            origin = MessageOrigin.CREATED_LOCALLY,
            deliveryStatus = DeliveryStatus.PENDING_SEND,
            isProcessed = true
        )
        database.emergencyMessageDao().insert(MessageRecordEntity.fromDomain(record))
        assertEquals(1, tracker.size())

        tracker.clear()
        assertEquals(0, tracker.size())
        assertFalse(tracker.isProcessed("msg-102"))
    }
}
