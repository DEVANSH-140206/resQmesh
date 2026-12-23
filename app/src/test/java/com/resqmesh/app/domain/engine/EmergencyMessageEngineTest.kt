package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.RoutingDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EmergencyMessageEngineTest {

    private lateinit var timeProvider: TestTimeProvider
    private lateinit var duplicateTracker: InMemoryDuplicateTracker
    private lateinit var engine: EmergencyMessageEngine

    private val initialTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        timeProvider = TestTimeProvider(currentTime = initialTime)
        duplicateTracker = InMemoryDuplicateTracker()
        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            duplicateTracker = duplicateTracker
        )
    }

    private fun sampleIncomingMessage(
        messageId: String = "msg-remote-1",
        senderId: String = "node-remote",
        emergencyType: EmergencyType = EmergencyType.SOS,
        message: String? = "Hiker injured near ridge",
        latitude: Double? = 46.8523,
        longitude: Double? = -121.7603,
        timestamp: Long = initialTime,
        hopCount: Int = 0,
        maxHops: Int = 5,
        expiresAt: Long = initialTime + EmergencyMessage.DEFAULT_TTL_MILLIS,
        priority: EmergencyPriority = EmergencyPriority.CRITICAL
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = messageId,
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            timestamp = timestamp,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = expiresAt,
            priority = priority
        )
    }

    @Test
    fun requirement1_createValidSOS() {
        // Requirement 1: Creating a valid SOS
        val sos = engine.createMessage(
            senderId = "device-1",
            emergencyType = EmergencyType.SOS,
            message = "Life threatening condition",
            latitude = 34.0522,
            longitude = -118.2437
        )

        assertNotNull(sos.messageId)
        assertTrue(sos.messageId.isNotBlank())
        assertEquals("device-1", sos.senderId)
        assertEquals(EmergencyType.SOS, sos.emergencyType)
        assertEquals(EmergencyPriority.CRITICAL, sos.priority)
        assertEquals("Life threatening condition", sos.message)
        assertEquals(34.0522, sos.latitude!!, 0.0001)
        assertEquals(-118.2437, sos.longitude!!, 0.0001)
        assertEquals(initialTime, sos.timestamp)
        assertEquals(0, sos.hopCount)
        assertEquals(EmergencyMessage.DEFAULT_MAX_HOPS, sos.maxHops)
        assertEquals(initialTime + EmergencyMessage.DEFAULT_TTL_MILLIS, sos.expiresAt)

        // Locally originated message must immediately be marked in duplicate tracker
        assertTrue(engine.isDuplicate(sos.messageId))
    }

    @Test
    fun requirement2_uniqueMessageIds() {
        // Requirement 2: Unique message IDs
        val count = 200
        val createdIds = (1..count).map {
            engine.createMessage(
                senderId = "device-1",
                emergencyType = EmergencyType.MEDICAL
            ).messageId
        }.toSet()

        assertEquals(count, createdIds.size)
    }

    @Test
    fun requirement3_everyEmergencyCategory() {
        // Requirement 3: Every emergency category
        for (category in EmergencyType.entries) {
            val alert = engine.createMessage(
                senderId = "device-1",
                emergencyType = category,
                message = "Testing category $category"
            )

            assertEquals(category, alert.emergencyType)
            assertEquals(category.defaultPriority, alert.priority)
        }
    }

    @Test
    fun requirement4_optionalLocation() {
        // Requirement 4: Optional location (both present and absent)
        val alertWithLocation = engine.createMessage(
            senderId = "device-1",
            emergencyType = EmergencyType.FIRE,
            latitude = 40.7128,
            longitude = -74.0060
        )
        assertTrue(alertWithLocation.hasLocation)
        assertNotNull(alertWithLocation.coordinates)
        assertEquals(40.7128, alertWithLocation.latitude!!, 0.0001)
        assertEquals(-74.0060, alertWithLocation.longitude!!, 0.0001)

        val alertWithoutLocation = engine.createMessage(
            senderId = "device-1",
            emergencyType = EmergencyType.FIRE,
            latitude = null,
            longitude = null
        )
        assertFalse(alertWithoutLocation.hasLocation)
        assertNull(alertWithoutLocation.coordinates)
        assertNull(alertWithoutLocation.latitude)
        assertNull(alertWithoutLocation.longitude)
    }

    @Test(expected = IllegalArgumentException::class)
    fun requirement5_invalidCoordinates_rejectedOnCreation() {
        // Requirement 5: Invalid coordinates
        engine.createMessage(
            senderId = "device-1",
            emergencyType = EmergencyType.ACCIDENT,
            latitude = 95.0,
            longitude = 0.0
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun requirement6_invalidHopLimits_rejectedOnCreation() {
        // Requirement 6: Invalid hop limits
        engine.createMessage(
            senderId = "device-1",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            maxHops = 0
        )
    }

    @Test
    fun requirement7_acceptingValidIncomingMessage() {
        // Requirement 7: Accepting a valid incoming message
        val incoming = sampleIncomingMessage(
            messageId = "alert-abc-123",
            hopCount = 0,
            maxHops = 5
        )

        val result = engine.processIncoming(incoming)

        assertEquals(RoutingDecision.ACCEPT, result.decision)
        assertTrue(result.isAccepted)
        assertEquals(incoming, result.message)
        assertNotNull(result.forwardedMessage)
        assertTrue(engine.isDuplicate("alert-abc-123"))
    }

    @Test
    fun requirement8_rejectingDuplicateMessageIds() {
        // Requirement 8: Rejecting duplicate message IDs
        val incoming = sampleIncomingMessage(messageId = "alert-dup-001")

        val firstPass = engine.processIncoming(incoming)
        assertEquals(RoutingDecision.ACCEPT, firstPass.decision)

        // Resending exact same message ID
        val secondPass = engine.processIncoming(incoming)
        assertEquals(RoutingDecision.REJECT_DUPLICATE, secondPass.decision)
        assertFalse(secondPass.isAccepted)
        assertNull(secondPass.forwardedMessage)
    }

    @Test
    fun requirement9_rejectingExpiredMessages() {
        // Requirement 9: Rejecting expired messages
        val expiryTime = initialTime + 3600_000L // 1 hour from initial
        val incoming = sampleIncomingMessage(
            messageId = "alert-exp-001",
            expiresAt = expiryTime
        )

        // Advance simulated time past expiration
        timeProvider.currentTime = expiryTime + 1000L

        val result = engine.processIncoming(incoming)
        assertEquals(RoutingDecision.REJECT_EXPIRED, result.decision)
        assertFalse(result.isAccepted)
        assertNull(result.forwardedMessage)
    }

    @Test
    fun requirement10_rejectingMessagesExceedingHopLimits() {
        // Requirement 10: Rejecting messages exceeding hop limits
        val incoming = sampleIncomingMessage(
            messageId = "alert-hops-exceeded",
            hopCount = 6,
            maxHops = 5
        )

        val result = engine.processIncoming(incoming)
        assertEquals(RoutingDecision.REJECT_HOP_LIMIT, result.decision)
        assertFalse(result.isAccepted)
        assertNull(result.forwardedMessage)
    }

    @Test
    fun requirement11_correctlyIncrementingHopCountDuringForwarding() {
        // Requirement 11: Correctly incrementing hopCount during forwarding
        val incoming = sampleIncomingMessage(
            messageId = "alert-forward-hop",
            hopCount = 1,
            maxHops = 5
        )

        val result = engine.processIncoming(incoming)
        assertEquals(RoutingDecision.ACCEPT, result.decision)

        val forwarded = result.forwardedMessage
        assertNotNull(forwarded)
        assertEquals(2, forwarded!!.hopCount)
    }

    @Test
    fun requirement12_preservingMessageIdDuringForwarding() {
        // Requirement 12: Preserving messageId during forwarding
        val incoming = sampleIncomingMessage(messageId = "immutable-alert-id-999")

        val result = engine.processIncoming(incoming)
        val forwarded = result.forwardedMessage

        assertNotNull(forwarded)
        assertEquals("immutable-alert-id-999", forwarded!!.messageId)
        assertEquals(incoming.messageId, forwarded.messageId)
    }

    @Test
    fun requirement13_preservingSenderIdAndOriginalTimestamp() {
        // Requirement 13: Preserving senderId and original timestamp
        val originalTimestamp = initialTime - 10_000L
        val expiryTimestamp = initialTime + 86400_000L
        val incoming = sampleIncomingMessage(
            messageId = "alert-sender-ts-check",
            senderId = "original-device-sender-uuid",
            timestamp = originalTimestamp,
            emergencyType = EmergencyType.NATURAL_DISASTER,
            priority = EmergencyPriority.HIGH,
            message = "Flash flood warning in sector 4",
            latitude = -15.7801,
            longitude = -47.9292,
            hopCount = 0,
            maxHops = 4,
            expiresAt = expiryTimestamp
        )

        val result = engine.processIncoming(incoming)
        val forwarded = result.forwardedMessage

        assertNotNull(forwarded)
        assertEquals("original-device-sender-uuid", forwarded!!.senderId)
        assertEquals(originalTimestamp, forwarded.timestamp)
        assertEquals(EmergencyType.NATURAL_DISASTER, forwarded.emergencyType)
        assertEquals(EmergencyPriority.HIGH, forwarded.priority)
        assertEquals("Flash flood warning in sector 4", forwarded.message)
        assertEquals(-15.7801, forwarded.latitude!!, 0.0001)
        assertEquals(-47.9292, forwarded.longitude!!, 0.0001)
        assertEquals(expiryTimestamp, forwarded.expiresAt)
        assertEquals(4, forwarded.maxHops)
        // Only hop count must be changed
        assertEquals(1, forwarded.hopCount)
    }

    @Test
    fun requirement14_preventingRepeatedForwardingLoops() {
        // Requirement 14: Preventing repeated forwarding loops
        // Node creates local alert
        val localSos = engine.createMessage(
            senderId = "node-local",
            emergencyType = EmergencyType.SOS
        )

        // Peer receives and relays it back to originating node
        val echoFromPeer = localSos.copy(hopCount = 1)
        val echoResult = engine.processIncoming(echoFromPeer)

        // Originating node must recognize its own message and reject as duplicate
        assertEquals(RoutingDecision.REJECT_DUPLICATE, echoResult.decision)
        assertFalse(echoResult.isAccepted)
        assertNull(echoResult.forwardedMessage)
    }

    @Test
    fun requirement14_doesNotForwardWhenMaxHopsReached() {
        // When incoming message has completed all allowed hops (hopCount == maxHops),
        // it is accepted for this node's user to see, but must NOT be forwarded further.
        val terminalHopMessage = sampleIncomingMessage(
            messageId = "terminal-hop-msg",
            hopCount = 3,
            maxHops = 3
        )

        val result = engine.processIncoming(terminalHopMessage)
        assertEquals(RoutingDecision.ACCEPT, result.decision)
        assertTrue(result.isAccepted)
        // Crucial: no forwarded message produced because maxHops was reached
        assertNull(result.forwardedMessage)
        assertFalse(result.canForward)
    }

    @Test
    fun requirement15_handlingMalformedInputWithoutCrashing() {
        // Requirement 15: Handling malformed input without crashing
        // Null message
        val nullResult = engine.processIncoming(null)
        assertEquals(RoutingDecision.REJECT_INVALID, nullResult.decision)

        // Blank messageId
        val blankIdResult = engine.processIncoming(sampleIncomingMessage(messageId = ""))
        assertEquals(RoutingDecision.REJECT_INVALID, blankIdResult.decision)

        // Blank senderId
        val blankSenderResult = engine.processIncoming(sampleIncomingMessage(senderId = "   "))
        assertEquals(RoutingDecision.REJECT_INVALID, blankSenderResult.decision)

        // Invalid coordinates (NaN, Partial, Out-of-bounds)
        val invalidCoordResult = engine.processIncoming(
            sampleIncomingMessage(latitude = 95.0, longitude = 10.0)
        )
        assertEquals(RoutingDecision.REJECT_INVALID, invalidCoordResult.decision)

        val partialCoordResult = engine.processIncoming(
            sampleIncomingMessage(latitude = 10.0, longitude = null)
        )
        assertEquals(RoutingDecision.REJECT_INVALID, partialCoordResult.decision)

        // Negative hops
        val negativeHopsResult = engine.processIncoming(
            sampleIncomingMessage(hopCount = -1)
        )
        assertEquals(RoutingDecision.REJECT_INVALID, negativeHopsResult.decision)

        // Negative maxHops
        val negativeMaxHopsResult = engine.processIncoming(
            sampleIncomingMessage(maxHops = -5)
        )
        assertEquals(RoutingDecision.REJECT_INVALID, negativeMaxHopsResult.decision)

        // Negative timestamp
        val negativeTimestampResult = engine.processIncoming(
            sampleIncomingMessage(timestamp = -10L)
        )
        assertEquals(RoutingDecision.REJECT_INVALID, negativeTimestampResult.decision)
    }

    @Test
    fun requirement16_handlingMultipleDifferentMessagesWithIdenticalText() {
        // Requirement 16: Handling multiple different messages with identical text
        // Two distinct victims might both send "Help!" or identical description text
        val messageText = "Need water and first aid immediately"

        val msg1 = sampleIncomingMessage(
            messageId = "alert-victim-1",
            senderId = "victim-phone-A",
            message = messageText
        )

        val msg2 = sampleIncomingMessage(
            messageId = "alert-victim-2",
            senderId = "victim-phone-B",
            message = messageText
        )

        val result1 = engine.processIncoming(msg1)
        val result2 = engine.processIncoming(msg2)

        // Both must be accepted independently because they have distinct messageIds
        assertEquals(RoutingDecision.ACCEPT, result1.decision)
        assertEquals(RoutingDecision.ACCEPT, result2.decision)
        assertTrue(result1.isAccepted)
        assertTrue(result2.isAccepted)
        assertEquals("alert-victim-1", result1.message!!.messageId)
        assertEquals("alert-victim-2", result2.message!!.messageId)
    }

    @Test
    fun engine_cacheClearingAndManualMarking() {
        assertFalse(engine.isDuplicate("manual-id-1"))
        assertTrue(engine.markProcessed("manual-id-1"))
        assertTrue(engine.isDuplicate("manual-id-1"))

        engine.clearProcessedCache()
        assertFalse(engine.isDuplicate("manual-id-1"))
    }

    @Test
    fun emergencyPriority_fromLevelMapping() {
        assertEquals(EmergencyPriority.LOW, EmergencyPriority.fromLevel(1))
        assertEquals(EmergencyPriority.MEDIUM, EmergencyPriority.fromLevel(2))
        assertEquals(EmergencyPriority.HIGH, EmergencyPriority.fromLevel(3))
        assertEquals(EmergencyPriority.CRITICAL, EmergencyPriority.fromLevel(4))
        assertEquals(EmergencyPriority.MEDIUM, EmergencyPriority.fromLevel(999)) // default fallback
    }
}
