package com.resqmesh.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.RoutingDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PersistentDeduplicationTest {

    private lateinit var context: Context
    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var timeProvider: TestTimeProvider
    private lateinit var engine: EmergencyMessageEngine

    private val baseTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        timeProvider = TestTimeProvider(currentTime = baseTime)
        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            repository = repository
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun sampleIncoming(id: String, text: String = "Avalanche warning"): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = "ranger-station-1",
            emergencyType = EmergencyType.NATURAL_DISASTER,
            message = text,
            timestamp = baseTime,
            hopCount = 0,
            maxHops = 5,
            expiresAt = baseTime + 7200_000L
        )
    }

    @Test
    fun test12_sameRemoteMessageIdArrivingTwice_isAcceptedOnlyOnce() = runTest {
        // Requirement 12: The same remote message ID arriving twice is accepted only once
        val msg = sampleIncoming("alert-repeat-id")

        val pass1 = engine.processIncomingAndStore(msg)
        assertEquals(RoutingDecision.ACCEPT, pass1.decision)

        val pass2 = engine.processIncomingAndStore(msg)
        assertEquals(RoutingDecision.REJECT_DUPLICATE, pass2.decision)

        // Database must have exactly 1 record
        assertEquals(1, database.emergencyMessageDao().getCount())
        assertEquals(1, repository.getPendingForwards(baseTime).size)
    }

    @Test
    fun test13_duplicateDetectionSurvivesDatabaseRecreation() = runTest {
        // Requirement 13: Duplicate detection survives database recreation
        val dbName = "dedup_survive.db"
        context.deleteDatabase(dbName)

        // 1. Process message in first instance
        var db = Room.databaseBuilder(
            context,
            ResQMeshDatabase::class.java,
            dbName
        ).allowMainThreadQueries().build()

        var repo = RoomEmergencyMessageRepository(db.emergencyMessageDao())
        var testEngine = EmergencyMessageEngine(timeProvider = timeProvider, repository = repo)

        val msg = sampleIncoming("persisted-dup-check")
        val result1 = testEngine.processIncomingAndStore(msg)
        assertEquals(RoutingDecision.ACCEPT, result1.decision)
        db.close()

        // 2. Restart app / reopen database
        db = Room.databaseBuilder(
            context,
            ResQMeshDatabase::class.java,
            dbName
        ).allowMainThreadQueries().build()

        repo = RoomEmergencyMessageRepository(db.emergencyMessageDao())
        testEngine = EmergencyMessageEngine(timeProvider = timeProvider, repository = repo)

        // Arrives again after restart
        val result2 = testEngine.processIncomingAndStore(msg)
        assertEquals(RoutingDecision.REJECT_DUPLICATE, result2.decision)
        assertFalse(result2.isAccepted)

        db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun test14_identicalDescriptionsWithDifferentIds_storedSeparately() = runTest {
        // Requirement 14: Identical descriptions with different IDs are stored separately
        val text = "Gas leak reported near market square"
        val msg1 = sampleIncoming("id-station-alpha", text = text)
        val msg2 = sampleIncoming("id-station-bravo", text = text)

        val res1 = engine.processIncomingAndStore(msg1)
        val res2 = engine.processIncomingAndStore(msg2)

        assertEquals(RoutingDecision.ACCEPT, res1.decision)
        assertEquals(RoutingDecision.ACCEPT, res2.decision)

        assertEquals(2, database.emergencyMessageDao().getCount())
        assertNotNull(repository.getMessageById("id-station-alpha"))
        assertNotNull(repository.getMessageById("id-station-bravo"))
    }

    @Test
    fun test15_concurrentDuplicateArrivals_cannotCreateMultipleRecordsOrQueueEntries() = runTest {
        // Requirement 15: Concurrent duplicate arrivals cannot create multiple records or queue entries
        val message = sampleIncoming("concurrent-duplicate-id")

        // Simulate 10 simultaneous threads/coroutines processing the exact same incoming packet
        val results = (1..10).map {
            async(Dispatchers.IO) {
                engine.processIncomingAndStore(message)
            }
        }.awaitAll()

        val acceptCount = results.count { it.decision == RoutingDecision.ACCEPT }
        val duplicateCount = results.count { it.decision == RoutingDecision.REJECT_DUPLICATE }

        // Exactly one concurrent worker must succeed in storing and accepting
        assertEquals(1, acceptCount)
        assertEquals(9, duplicateCount)

        // Exactly one record exists in database
        assertEquals(1, database.emergencyMessageDao().getCount())
        assertEquals(1, repository.getPendingForwards(baseTime).size)
    }
}
