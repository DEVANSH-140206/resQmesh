package com.resqmesh.app.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.network.FakeNearbyConnectionsAdapter
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyConnectionManager
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.ui.navigation.ResQMeshNavDestination
import com.resqmesh.app.ui.navigation.ResQMeshTab
import com.resqmesh.app.ui.util.DeviceLocationHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Prompt6UiRedesignTest {

    private lateinit var context: Context
    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var engine: EmergencyMessageEngine
    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var relay: MeshMessageRelay

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, ResQMeshDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        engine = EmergencyMessageEngine(repository = repository)
        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(adapter = fakeAdapter)
        transport = NearbyMeshTransport(connectionManager = connectionManager)
        relay = MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = repository,
            gatewayUploadManager = null
        )
        relay.start()
    }

    @After
    fun tearDown() {
        relay.stop()
        database.close()
    }

    @Test
    fun testDeviceLocationHelper_formatCoordinates_formatsCardinalDirectionsCorrectly() {
        val northEast = Coordinates(23.2599, 77.4126)
        val formattedNE = DeviceLocationHelper.formatCoordinates(northEast)
        assertEquals("23.2599° N, 77.4126° E", formattedNE)

        val southWest = Coordinates(-33.8688, -151.2093)
        val formattedSW = DeviceLocationHelper.formatCoordinates(southWest)
        assertEquals("33.8688° S, 151.2093° W", formattedSW)

        val nullFormatted = DeviceLocationHelper.formatCoordinates(null)
        assertEquals("Location Unavailable (No GPS Fix)", nullFormatted)
    }

    @Test
    fun testNavigationDestinationsAndTabs_mappedProperly() {
        val homeDest: ResQMeshNavDestination = ResQMeshNavDestination.Home
        val nearbyDest: ResQMeshNavDestination = ResQMeshNavDestination.Nearby
        val alertsDest: ResQMeshNavDestination = ResQMeshNavDestination.Alerts
        val gatewayDest: ResQMeshNavDestination = ResQMeshNavDestination.Gateway
        val settingsDest: ResQMeshNavDestination = ResQMeshNavDestination.Settings
        val createSosDest: ResQMeshNavDestination = ResQMeshNavDestination.CreateSos
        val alertDetailDest: ResQMeshNavDestination = ResQMeshNavDestination.AlertDetail("test-uuid-1234")

        assertEquals("test-uuid-1234", (alertDetailDest as ResQMeshNavDestination.AlertDetail).messageId)

        assertEquals("SOS Home", ResQMeshTab.HOME.label)
        assertEquals("Nearby", ResQMeshTab.NEARBY.label)
        assertEquals("Journey", ResQMeshTab.JOURNEY.label)
    }

    @Test
    fun testEmergencyType_priorityMappingsMatchSafetyGuidelines() {
        assertEquals(EmergencyPriority.CRITICAL, EmergencyType.SOS.defaultPriority)
        assertEquals(EmergencyPriority.CRITICAL, EmergencyType.TRAPPED_PERSON.defaultPriority)
        assertEquals(EmergencyPriority.CRITICAL, EmergencyType.VIOLENCE_SECURITY.defaultPriority)
        assertEquals(EmergencyPriority.HIGH, EmergencyType.MEDICAL.defaultPriority)
        assertEquals(EmergencyPriority.HIGH, EmergencyType.FIRE.defaultPriority)
        assertEquals(EmergencyPriority.MEDIUM, EmergencyType.ACCIDENT.defaultPriority)
        assertEquals(EmergencyPriority.MEDIUM, EmergencyType.NATURAL_DISASTER.defaultPriority)
        assertEquals(EmergencyPriority.LOW, EmergencyType.OTHER.defaultPriority)
    }

    @Test
    fun testCreateSosFlow_withLocation_persistsAndBroadcasts() = runBlocking {
        val record = relay.createAndBroadcastSOS(
            senderId = "tactical-node-01",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "3 survivors trapped in warehouse basement",
            latitude = 23.2315,
            longitude = 77.3995,
            priority = EmergencyPriority.CRITICAL
        )

        assertNotNull(record)
        assertEquals(EmergencyType.TRAPPED_PERSON, record.message.emergencyType)
        assertEquals(EmergencyPriority.CRITICAL, record.message.priority)
        assertEquals(MessageOrigin.CREATED_LOCALLY, record.origin)
        assertTrue(record.message.hasLocation)
        assertEquals(23.2315, record.message.latitude!!, 0.0001)
        assertEquals(77.3995, record.message.longitude!!, 0.0001)

        // Verify stored in Room database
        val observedRecords = repository.observeRecords().first()
        assertEquals(1, observedRecords.size)
        assertEquals(record.message.messageId, observedRecords[0].message.messageId)
    }

    @Test
    fun testCreateSosFlow_withoutLocation_doesNotBlockBroadcast() = runBlocking {
        // Must successfully broadcast with null coordinates (safety rule: never block alert for missing GPS)
        val record = relay.createAndBroadcastSOS(
            senderId = "offline-node-02",
            emergencyType = EmergencyType.MEDICAL,
            message = "Asthma attack, rescue inhaler depleted",
            latitude = null,
            longitude = null,
            priority = EmergencyPriority.HIGH
        )

        assertNotNull(record)
        assertFalse(record.message.hasLocation)
        assertNull(record.message.latitude)
        assertNull(record.message.longitude)
        assertEquals(MessageOrigin.CREATED_LOCALLY, record.origin)

        val retrieved = repository.getRecordById(record.message.messageId)
        assertNotNull(retrieved)
        assertNull(retrieved!!.message.latitude)
        assertNull(retrieved.message.longitude)
    }
}
