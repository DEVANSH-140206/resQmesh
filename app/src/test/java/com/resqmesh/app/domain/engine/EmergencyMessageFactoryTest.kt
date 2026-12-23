package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EmergencyMessageFactoryTest {

    private lateinit var timeProvider: TestTimeProvider
    private lateinit var factory: EmergencyMessageFactory

    @Before
    fun setUp() {
        timeProvider = TestTimeProvider(currentTime = 1_700_000_000_000L)
        factory = EmergencyMessageFactory(timeProvider = timeProvider)
    }

    @Test
    fun create_validSOS_hasExpectedAttributes() {
        // Requirement 1: Creating a valid SOS
        val message = factory.create(
            senderId = "node-alpha",
            emergencyType = EmergencyType.SOS,
            message = "Need immediate evacuation at base camp",
            latitude = 27.9881,
            longitude = 86.9250
        )

        assertTrue(message.messageId.isNotBlank())
        assertEquals("node-alpha", message.senderId)
        assertEquals(EmergencyType.SOS, message.emergencyType)
        assertEquals("Need immediate evacuation at base camp", message.message)
        assertEquals(27.9881, message.latitude!!, 0.0001)
        assertEquals(86.9250, message.longitude!!, 0.0001)
        assertEquals(1_700_000_000_000L, message.timestamp)
        assertEquals(0, message.hopCount)
        assertEquals(5, message.maxHops)
        assertEquals(1_700_000_000_000L + (24 * 60 * 60 * 1000L), message.expiresAt)
        assertEquals(EmergencyPriority.CRITICAL, message.priority)
        assertTrue(message.hasLocation)
        assertNotNull(message.coordinates)
    }

    @Test
    fun create_generatesUniqueMessageIds() {
        // Requirement 2: Unique message IDs
        val ids = (1..100).map {
            factory.create(
                senderId = "node-alpha",
                emergencyType = EmergencyType.SOS
            ).messageId
        }.toSet()

        assertEquals(100, ids.size)
    }

    @Test
    fun create_supportsEveryEmergencyCategory() {
        // Requirement 3: Every emergency category
        val categories = EmergencyType.entries

        for (category in categories) {
            val msg = factory.create(
                senderId = "sender-test",
                emergencyType = category,
                message = "Testing category $category"
            )

            assertEquals(category, msg.emergencyType)
            assertEquals(category.defaultPriority, msg.priority)
        }
    }

    @Test
    fun create_handlesOptionalLocation() {
        // Requirement 4: Optional location
        val withLocation = factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.MEDICAL,
            latitude = 12.9716,
            longitude = 77.5946
        )
        assertTrue(withLocation.hasLocation)
        assertEquals(12.9716, withLocation.latitude!!, 0.0001)
        assertEquals(77.5946, withLocation.longitude!!, 0.0001)
        assertNotNull(withLocation.coordinates)

        val withoutLocation = factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.MEDICAL,
            latitude = null,
            longitude = null
        )
        assertNull(withoutLocation.latitude)
        assertNull(withoutLocation.longitude)
        assertNull(withoutLocation.coordinates)
        assertTrue(!withoutLocation.hasLocation)
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsPartialLatitudeOnly() {
        // Requirement 5: Invalid coordinates (partial)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.FIRE,
            latitude = 45.0,
            longitude = null
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsPartialLongitudeOnly() {
        // Requirement 5: Invalid coordinates (partial)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.FIRE,
            latitude = null,
            longitude = 90.0
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsLatitudeExceeding90() {
        // Requirement 5: Invalid coordinates (out of range)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.ACCIDENT,
            latitude = 90.0001,
            longitude = 50.0
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsLatitudeBelowMinus90() {
        // Requirement 5: Invalid coordinates (out of range)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.ACCIDENT,
            latitude = -90.0001,
            longitude = 50.0
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsLongitudeExceeding180() {
        // Requirement 5: Invalid coordinates (out of range)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.ACCIDENT,
            latitude = 10.0,
            longitude = 180.0001
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsLongitudeBelowMinus180() {
        // Requirement 5: Invalid coordinates (out of range)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.ACCIDENT,
            latitude = 10.0,
            longitude = -180.0001
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsZeroMaxHops() {
        // Requirement 6: Invalid hop limits
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            maxHops = 0
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsNegativeMaxHops() {
        // Requirement 6: Invalid hop limits
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            maxHops = -3
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsMaxHopsExceedingCeiling() {
        // Requirement 6: Invalid hop limits (exceeding maximum ceiling of 15)
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            maxHops = 16
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsBlankSenderId() {
        factory.create(
            senderId = "   ",
            emergencyType = EmergencyType.SOS
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun create_rejectsNonPositiveTtl() {
        factory.create(
            senderId = "sender-1",
            emergencyType = EmergencyType.SOS,
            ttlMillis = 0
        )
    }
}
