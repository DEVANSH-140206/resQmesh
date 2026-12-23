package com.resqmesh.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EmergencyMessageStorageTest {

    private lateinit var context: Context
    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun sampleMessage(
        messageId: String = "test-msg-1",
        latitude: Double? = 37.7749,
        longitude: Double? = -122.4194
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = messageId,
            senderId = "sender-node-101",
            emergencyType = EmergencyType.MEDICAL,
            message = "Need oxygen tank immediately",
            latitude = latitude,
            longitude = longitude,
            timestamp = 1_700_000_000_000L,
            hopCount = 1,
            maxHops = 5,
            expiresAt = 1_700_086_400_000L,
            priority = EmergencyPriority.HIGH
        )
    }

    @Test
    fun test1_saveAndRetrieveEmergencyMessage() = runTest {
        // Requirement 1: Save and retrieve an emergency message
        val message = sampleMessage("msg-save-retrieve")
        repository.saveMessage(message)

        val retrieved = repository.getMessageById("msg-save-retrieve")
        assertNotNull(retrieved)
        assertEquals("msg-save-retrieve", retrieved!!.messageId)
    }

    @Test
    fun test2_allEmergencyPayloadFieldsSurviveConversion() = runTest {
        // Requirement 2: Verify every emergency payload field survives conversion
        val original = EmergencyMessage(
            messageId = "msg-all-fields-check",
            senderId = "origin-device-uuid-99",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Collapsed wall on 2nd floor",
            latitude = 28.6139,
            longitude = 77.2090,
            timestamp = 1_700_100_000_000L,
            hopCount = 2,
            maxHops = 6,
            expiresAt = 1_700_186_400_000L,
            priority = EmergencyPriority.CRITICAL
        )

        repository.saveMessage(original)
        val loaded = repository.getMessageById("msg-all-fields-check")

        assertNotNull(loaded)
        assertEquals("msg-all-fields-check", loaded!!.messageId)
        assertEquals("origin-device-uuid-99", loaded.senderId)
        assertEquals(EmergencyType.TRAPPED_PERSON, loaded.emergencyType)
        assertEquals("Collapsed wall on 2nd floor", loaded.message)
        assertEquals(28.6139, loaded.latitude!!, 0.0001)
        assertEquals(77.2090, loaded.longitude!!, 0.0001)
        assertEquals(1_700_100_000_000L, loaded.timestamp)
        assertEquals(2, loaded.hopCount)
        assertEquals(6, loaded.maxHops)
        assertEquals(1_700_186_400_000L, loaded.expiresAt)
        assertEquals(EmergencyPriority.CRITICAL, loaded.priority)
    }

    @Test
    fun test3_saveMessagesWithAndWithoutCoordinates() = runTest {
        // Requirement 3: Save messages with and without coordinates
        val withCoords = sampleMessage("msg-with-coords", latitude = 19.0760, longitude = 72.8777)
        val withoutCoords = sampleMessage("msg-without-coords", latitude = null, longitude = null)

        repository.saveMessage(withCoords)
        repository.saveMessage(withoutCoords)

        val loadedWith = repository.getMessageById("msg-with-coords")
        val loadedWithout = repository.getMessageById("msg-without-coords")

        assertNotNull(loadedWith)
        assertTrue(loadedWith!!.hasLocation)
        assertEquals(19.0760, loadedWith.latitude!!, 0.0001)
        assertEquals(72.8777, loadedWith.longitude!!, 0.0001)

        assertNotNull(loadedWithout)
        assertTrue(!loadedWithout!!.hasLocation)
        assertNull(loadedWithout.latitude)
        assertNull(loadedWithout.longitude)
    }

    @Test
    fun test4_retrieveMissingIdsSafely() = runTest {
        // Requirement 4: Retrieve missing IDs safely without crashing
        val missing = repository.getMessageById("non-existent-id")
        assertNull(missing)

        val missingRecord = repository.getRecordById("non-existent-id")
        assertNull(missingRecord)

        val blankQuery = repository.getMessageById("")
        assertNull(blankQuery)
    }

    @Test
    fun test5_persistMessagesAcrossDatabaseRecreation() = runTest {
        // Requirement 5: Persist messages across database recreation
        val dbName = "test_recreate.db"
        context.deleteDatabase(dbName)

        // 1. Create first DB instance and insert message
        var persistentDb = Room.databaseBuilder(
            context,
            ResQMeshDatabase::class.java,
            dbName
        ).allowMainThreadQueries().build()

        var persistentRepo = RoomEmergencyMessageRepository(persistentDb.emergencyMessageDao())
        val message = sampleMessage("msg-survives-recreation")
        persistentRepo.saveLocallyCreated(message)
        persistentDb.close()

        // 2. Re-open second DB instance pointing to the same file
        persistentDb = Room.databaseBuilder(
            context,
            ResQMeshDatabase::class.java,
            dbName
        ).allowMainThreadQueries().build()

        persistentRepo = RoomEmergencyMessageRepository(persistentDb.emergencyMessageDao())
        val reloaded = persistentRepo.getMessageById("msg-survives-recreation")

        assertNotNull(reloaded)
        assertEquals("msg-survives-recreation", reloaded!!.messageId)
        assertEquals(message.message, reloaded.message)

        persistentDb.close()
        context.deleteDatabase(dbName)
    }
}
