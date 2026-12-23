package com.resqmesh.app.domain.model

/**
 * Core domain representation of an emergency broadcast message in the ResQMesh network.
 *
 * @property messageId Globally unique identifier for this message (e.g. UUID).
 * @property senderId Unique identifier of the originating device that created the alert.
 * @property emergencyType Classification of the emergency (e.g. SOS, MEDICAL, FIRE).
 * @property message Optional human-readable description or notes from the sender.
 * @property latitude Optional geographic latitude (-90.0 to 90.0).
 * @property longitude Optional geographic longitude (-180.0 to 180.0).
 * @property timestamp Creation timestamp in milliseconds since Unix epoch (UTC).
 * @property hopCount Number of times this message has been forwarded across mesh peers (starts at 0).
 * @property maxHops Maximum number of relays allowed before the message stops propagating.
 * @property expiresAt Milliseconds timestamp after which this message is considered stale.
 * @property priority Emergency priority level governing processing and display prominence.
 */
data class EmergencyMessage(
    val messageId: String,
    val senderId: String,
    val emergencyType: EmergencyType,
    val message: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timestamp: Long,
    val hopCount: Int = 0,
    val maxHops: Int = DEFAULT_MAX_HOPS,
    val expiresAt: Long = timestamp + DEFAULT_TTL_MILLIS,
    val priority: EmergencyPriority = emergencyType.defaultPriority
) {
    val hasLocation: Boolean
        get() = latitude != null && longitude != null

    val coordinates: Coordinates?
        get() = if (hasLocation) Coordinates.createOrNull(latitude, longitude) else null

    companion object {
        const val DEFAULT_MAX_HOPS = 5
        const val ABSOLUTE_MAX_HOPS = 15
        const val DEFAULT_TTL_MILLIS = 24 * 60 * 60 * 1000L // 24 hours
        const val MAX_MESSAGE_LENGTH = 1000
    }
}
